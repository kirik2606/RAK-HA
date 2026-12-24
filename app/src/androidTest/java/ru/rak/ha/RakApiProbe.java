package ru.rak.ha;

import android.app.Activity;
import android.app.Instrumentation;
import android.content.Context;
import android.os.Bundle;
import org.json.JSONArray;
import org.json.JSONObject;
import java.nio.charset.StandardCharsets;
import java.time.Instant;

/** Disposable emulator only. Calls the actual application classes, never a vehicle. */
public final class RakApiProbe extends Instrumentation {
    private Bundle args;
    private String localOrigin, alternateOrigin, unavailableOrigin;
    private static final String EXTERNAL="https://10.0.2.2:18443", HTTP_ERROR="https://10.0.2.2:18444";
    @Override public void onCreate(Bundle arguments) {
        super.onCreate(arguments);
        args = arguments;
        start();
    }

    private static void require(boolean value) {
        if (!value) throw new AssertionError("Synthetic Android assertion");
    }

    // Inspect only the redacted journal; never print event payloads in CI.
    private static JSONArray diagnosticEvents(Context context) throws Exception {
        return new JSONObject(new String(RakConnectionLog.export(context),
                StandardCharsets.UTF_8)).getJSONArray("events");
    }

    private static boolean event(JSONArray events, String route, String stage, String code) throws Exception {
        for (int i = 0; i < events.length(); i++) {
            JSONObject e = events.getJSONObject(i);
            if (route.equals(e.optString("route")) && stage.equals(e.optString("stage"))
                    && code.equals(e.optString("code"))) return true;
        }
        return false;
    }

    private static boolean routeStarted(JSONArray events, String route) throws Exception {
        return event(events, route, "ROUTE", "START");
    }

    private static void authDenied(JSONArray events) throws Exception {
        require(event(events, "local", "AUTH_CHALLENGE", "FORBIDDEN")
                || event(events, "local", "AUTH_PROVE", "FORBIDDEN"));
        // Anonymous route admission is allowed; authorization must never fall back.
        require(!event(events,"external","AUTH_CHALLENGE","START")
                &&!event(events,"external","AUTH_PROVE","START")
                &&!event(events,"external","CAPABILITIES","START"));
    }

    private static void checkedRoute(JSONArray events, String route) throws Exception {
        require(routeStarted(events, route));
        // Both routes use numeric IPv4; local is a real non-loopback interface.
        require(event(events, route, "DNS", "SKIPPED"));
        require(event(events, route, "TCP", "OK"));
        require(event(events, route, "TLS", "OK"));
        require(event(events, route, "SESSION", "OK"));
        if("local".equals(route))require(event(events, route, "SERVER_KEY", "OK"));
        require(event(events, route, "SERVER_INFO", "OK"));
        require(event(events, route, "AUTH_CHALLENGE", "OK"));
        require(event(events, route, "AUTH_PROVE", "OK"));
        require(event(events, route, "CAPABILITIES", "OK"));
    }

    private void local(RakApiIdentity.Profile profile) {
        require(profile != null && localOrigin.equals(profile.local) && profile.external.isEmpty());
    }

    private RakApiIdentity.Invitation invitation() throws Exception {
        RakApiIdentity.Invitation qr = RakApiIdentity.Invitation.parse(
                new String(RakApiWire.decode(args.getString("qr"), 8192), StandardCharsets.UTF_8));
        require(localOrigin.equals(qr.local) && qr.external.isEmpty());
        return qr;
    }

    private static boolean textPresent(android.view.View view,String text){
        if(view instanceof android.widget.TextView&&text.contentEquals(((android.widget.TextView)view).getText()))return true;
        if(view instanceof android.view.ViewGroup){
            android.view.ViewGroup group=(android.view.ViewGroup)view;
            for(int i=0;i<group.getChildCount();i++)if(textPresent(group.getChildAt(i),text))return true;
        }
        return false;
    }
    private void approvalUi(Context context,String code)throws Exception {
        require(code!=null&&code.matches("[0-9]{6}")&&RakApiProfiles.awaitingApproval(SecureStorage.prefs(context)));
        require(SecureStorage.prefs(context).edit().putInt("legal_revision",LegalScreen.REVISION).commit());
        MainActivity a=(MainActivity)startActivitySync(new android.content.Intent(context,MainActivity.class)
                .addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK));
        try{
            runOnMainSync(()->{
                a.cloud.pause();a.cloud.pairing.show();
                RakPairingScreen screen=a.cloud.pairing;screen.code=code;screen.showApprovalDialog();
                require(screen.approvalDialog!=null&&screen.approvalDialog.isShowing());
                android.view.View decor=screen.approvalDialog.getWindow().getDecorView();
                require(textPresent(decor,code)&&textPresent(decor,"Проверить подключение")&&textPresent(decor,"Закрыть"));
                require((screen.approvalDialog.getWindow().getAttributes().flags&android.view.WindowManager.LayoutParams.FLAG_SECURE)!=0);
                screen.approvalDialog.dismiss();
                require(RakApiProfiles.awaitingApproval(SecureStorage.prefs(context)));
            });
            waitForIdleSync();
            runOnMainSync(()->{
                a.cloud.pairing.showApprovalDialog();
                require(a.cloud.pairing.approvalDialog!=null&&a.cloud.pairing.approvalDialog.isShowing());
                a.cloud.pairing.approvalDialog.dismiss();
            });
            require(RakApiProfiles.awaitingApproval(SecureStorage.prefs(context)));
        }finally{runOnMainSync(a::finish);waitForIdleSync();}
    }

    private void diagnosticUi(Context context) throws Exception {
        require(!RakApiProfiles.configured(SecureStorage.prefs(context)));
        require(AppUpdates.prefs(context).edit().putBoolean("auto_check",false)
                .putBoolean("auto_download",false).commit());
        // Diagnostics exercise an existing profile, not the first-car wizard.
        android.content.SharedPreferences prefs=SecureStorage.prefs(context);
        String previousTitle=prefs.getString(VehicleProfiles.TITLE,null);
        require(prefs.edit().putInt("legal_revision",LegalScreen.REVISION).putString(VehicleProfiles.TITLE,"Synthetic diagnostics").commit());
        MainActivity a=(MainActivity)startActivitySync(new android.content.Intent(context,MainActivity.class)
                .addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK));
        java.util.concurrent.CountDownLatch release=new java.util.concurrent.CountDownLatch(1);
        java.util.concurrent.atomic.AtomicBoolean staleCallback=new java.util.concurrent.atomic.AtomicBoolean();
        android.app.Instrumentation.ActivityMonitor monitor=null;
        java.io.File file=new java.io.File(new java.io.File(context.getFilesDir(),"updates"),
                "synthetic-diagnostic-"+java.util.UUID.randomUUID()+".json");
        try {
            require(file.getParentFile().isDirectory()||file.getParentFile().mkdirs());
            require(file.createNewFile());
            runOnMainSync(()->{
                a.cloud.pause();
                a.cloud.pairing.show();
                RakPairingScreen screen=a.cloud.pairing;
                require(a.resumed&&!a.gate.locked&&"cloud_settings".equals(a.page));
                require((a.getWindow().getAttributes().flags & android.view.WindowManager.LayoutParams.FLAG_SECURE)!=0);
                screen.qrInput.setText("invalid-synthetic-qr");
                require(screen.qrPair.performClick());
                require(screen.qrInput.getText().length()==0);
                require(screen.qrStatus.getText().toString().contains("Недействительное"));
                require(screen.qrProgress.getVisibility()==android.view.View.GONE);
                require(!screen.busy.get());
                // Simulate a changed network signature without touching a real network or vehicle.
                a.cloud.resume();
                require(a.cloud.routeMonitorRegistered);
                int oldGeneration=a.cloud.gen;
                a.cloud.routeKey="synthetic-obsolete-network";
                a.cloud.checkRoute();
                require(a.cloud.gen==oldGeneration+1);
                require(!a.cloud.routeKey.equals("synthetic-obsolete-network"));
                oldGeneration=a.cloud.gen;
                a.cloud.blocked=true;
                a.cloud.routeKey="synthetic-obsolete-network";
                a.cloud.checkRoute();
                require(a.cloud.gen==oldGeneration&&a.cloud.blocked);
                a.cloud.blocked=false;
                a.cloud.pause();
                require(!a.cloud.routeMonitorRegistered);
            });
            // Verify the real ACTION_CREATE_DOCUMENT intent and content-URI writer,
            // without opening external storage or invoking a network request.
            RakConnectionLog.Trace trace=new RakConnectionLog.Trace(context,false);
            trace.begin(RakConnectionLog.Stage.DNS);
            trace.fail(new java.net.UnknownHostException("synthetic-private-ui"));
            android.net.Uri uri=androidx.core.content.FileProvider.getUriForFile(context,"ru.rak.ha.updates",file);
            android.content.IntentFilter filter=new android.content.IntentFilter(android.content.Intent.ACTION_CREATE_DOCUMENT);
            filter.addCategory(android.content.Intent.CATEGORY_OPENABLE);
            filter.addDataType("application/json");
            monitor=addMonitor(filter,new android.app.Instrumentation.ActivityResult(
                    Activity.RESULT_OK,new android.content.Intent().setData(uri)),true);
            runOnMainSync(a::exportRakLogs);
            long until=android.os.SystemClock.elapsedRealtime()+10000;
            boolean exported=false;
            while(android.os.SystemClock.elapsedRealtime()<until){
                if(file.length()>0){
                    try{
                        String raw=new String(java.nio.file.Files.readAllBytes(file.toPath()),StandardCharsets.UTF_8);
                        JSONArray events=new JSONObject(raw).getJSONArray("events");
                        exported=event(events,"local","DNS","FAILED")&&!raw.contains("synthetic-private-ui");
                    }catch(org.json.JSONException incomplete){}
                    if(exported)break;
                }
                Thread.sleep(100);
            }
            require(monitor.getHits()==1&&exported);
            removeMonitor(monitor);monitor=null;
            waitForIdleSync();
            // The common QR/address worker must show its loader synchronously and
            // discard completion after the settings screen is left.
            runOnMainSync(()->{
                RakPairingScreen screen=a.cloud.pairing;
                screen.work(screen.qrPair,g->{
                    if(!release.await(10,java.util.concurrent.TimeUnit.SECONDS))throw new IllegalStateException();
                },()->staleCallback.set(true),screen.qrStatus,screen.qrProgress,()->staleCallback.set(true));
                require(screen.busy.get()&&!screen.qrPair.isEnabled());
                require(screen.qrProgress.getVisibility()==android.view.View.VISIBLE);
                int generation=screen.generation;
                a.cloud.pause();
                a.settings();
                require(!screen.current(generation));
            });
            release.countDown();
            until=android.os.SystemClock.elapsedRealtime()+10000;
            while(a.cloud.pairing.busy.get()&&android.os.SystemClock.elapsedRealtime()<until)Thread.sleep(50);
            require(!a.cloud.pairing.busy.get());
            waitForIdleSync();
            runOnMainSync(()->{
                require(!staleCallback.get()&&"settings".equals(a.page));
                CloudScreen c=a.cloud;
                c.active=true;c.blocked=false;c.attempt=0;
                long[] expectedDelay={5000,15000,30000,60000,120000,120000};
                for(int n=1;n<=6;n++){
                    require(CloudScreen.rakRetryDelay(c.attempt)==expectedDelay[n-1]);
                    c.failed("synthetic network");
                    require(c.attempt==n&&c.ui.hasCallbacks(c.retry));
                }
                c.pause();
                require(!c.ui.hasCallbacks(c.retry));
                c.active=true;c.blocked=true;
                c.failed("synthetic security");
                require(!c.ui.hasCallbacks(c.retry));
                c.pause();
            });
            RakConnectionLog.clear(context);
            require(diagnosticEvents(context).length()==0);
        }finally{
            release.countDown();
            if(monitor!=null)removeMonitor(monitor);
            runOnMainSync(a::finish);
            waitForIdleSync();
            if(file.exists())file.delete();
            android.content.SharedPreferences.Editor restore=prefs.edit();if(previousTitle==null)restore.remove(VehicleProfiles.TITLE);else restore.putString(VehicleProfiles.TITLE,previousTitle);require(restore.commit());
        }
    }

    @Override public void onStart() {
        Bundle result = new Bundle();
        try {
            Context context = getTargetContext();
            String mode = args.getString("mode");
            localOrigin=args.getString("local_origin");alternateOrigin=args.getString("alternate_origin");unavailableOrigin=args.getString("unavailable_origin");
            require("1".equals(args.getString("isolated")));
            if ("short_nav".equals(mode)) {
                new RakShortNavProbe(this,context).run(args.getString("fixture"),
                    "1".equals(args.getString("rail")), "1".equals(args.getString("audit_only")),
                    "1".equals(args.getString("resize")));
            } else if ("fold_layout".equals(mode)) {
                new RakFoldLayoutProbe(this,context).run(args.getString("fixture"),
                    "1".equals(args.getString("center")), "1".equals(args.getString("expanded_text")),
                    "1".equals(args.getString("audit_only")), "1".equals(args.getString("resize")));
            } else if ("tecel_after_command".equals(mode)) {
                java.util.concurrent.atomic.AtomicReference<Throwable> error=new java.util.concurrent.atomic.AtomicReference<>();
                runOnMainSync(()->{try{TecelPostCommandProbe.run(context);}catch(Throwable e){error.set(e);}});
                if(error.get()!=null)throw new AssertionError(error.get());
            } else if ("mechanics_evidence".equals(mode)) {
                new RakMechanicsEvidenceProbe(this,context).run(args.getString("topic"));
            } else if ("offline_visual".equals(mode)) {
                new RakOfflineVisualProbe(this,context).run(args.getString("theme_mode","system"));
            } else if ("bind_widget_fixture".equals(mode)) {
                result.putInt("widget_id",RakPresentationProbe.bindWidgetFixture(context));
            } else if ("lan_permission_denied".equals(mode)) {
                RakDiagnosticChecks.permissionDenied(context);
            } else if ("lan_permission_granted".equals(mode)) {
                require(RakLanPermission.required(context)&&!RakLanPermission.missing(context));
            } else if ("approval_ui".equals(mode)) {
                approvalUi(context,args.getString("code"));
            } else if ("diagnostics".equals(mode)) {
                RakDiagnosticChecks.run(context);
                diagnosticUi(context);
            } else if ("telemetry_audit".equals(mode)) {
                DirectCloudChecks.haTelemetryChecks();
            } else if ("zont_gps_bridge".equals(mode)) {
                String encoded=args.getString("fixture","");
                require(!encoded.isEmpty()&&encoded.length()<12000);
                String raw=new String(android.util.Base64.decode(encoded,android.util.Base64.DEFAULT),StandardCharsets.UTF_8);
                ZontGatewayWireChecks.run(raw,VehicleMap::coordinates);
            } else if ("sensor_types".equals(mode)) {
                RakSensorChecks.run();DirectCloudChecks.run();WidgetAccessChecks.run(context);
            } else if ("sensor_contract".equals(mode)) {
                RakSensorChecks.server(context,args.getString("server",""));
            } else if ("rak_car_pair".equals(mode)) {
                RakApiProfiles.forgetActive(context);
                RakApiIdentity.Pending candidate=RakApiIdentity.pair(context,invitation());
                RakApiProfiles.savePending(context,candidate);
                result.putString("code",candidate.code);
                result.putString("client_id",candidate.profile.clientId);
            } else if ("rak_car_extra".equals(mode)) {
                try(RakApiSession session=RakApiSession.connect(context,RakApiProfiles.active(context))){
                    JSONObject caps=session.capabilities();
                    require(RakApiVehicle.additionalCatalog(caps,"autolaunch_extend",false));
                    require(!RakApiVehicle.additionalCatalog(caps,"autolaunch_extend",true));
                    require(RakApiVehicle.additionalCatalog(caps,"trunk_open",true));
                    require(!RakApiVehicle.additionalCatalog(caps,"search_off",false));
                    require(!session.commandCheck("autolaunch_extend").getBoolean("available"));
                    require(session.commandCheck("trunk_open").getBoolean("available"));
                    RakApiSession.Offer offer=session.prepareConfirmedCommand("trunk_open",true);
                    JSONObject sent=session.executeConfirmedCommand(offer,true);
                    require("sent".equals(sent.getString("status")));
                    require("sent".equals(session.commandStatus("trunk_open",sent.getString("attempt_id")).getString("status")));
                    boolean refused=false;
                    try{session.executeConfirmedCommand(offer,true);}catch(IllegalStateException expected){refused=true;}
                    require(refused);
                    session.finish();
                }
            } else if ("bind_widget_wake_fixture".equals(mode)) {
                require(LegalScreen.accepted(context)&&RakApiProfiles.configured(SecureStorage.prefs(context)));
                android.appwidget.AppWidgetHost host=new android.appwidget.AppWidgetHost(context,0x52414B);
                android.appwidget.AppWidgetManager manager=android.appwidget.AppWidgetManager.getInstance(context);
                int widget=host.allocateAppWidgetId();
                if(!manager.bindAppWidgetIdIfAllowed(widget,new android.content.ComponentName(context,VehicleWidgets.Large.class))){host.deleteAppWidgetId(widget);throw new AssertionError("bind wake fixture");}
                require(WidgetBinding.owns(context,widget));
                Thread.sleep(1000);long bindUntil=android.os.SystemClock.elapsedRealtime()+15000;
                while((WidgetRead.running.get()||WidgetRead.queued(context))&&android.os.SystemClock.elapsedRealtime()<bindUntil)Thread.sleep(100);
                require(!WidgetRead.running.get()&&!WidgetRead.queued(context));result.putInt("widget_id",widget);
            } else if ("widget_wake_cycle".equals(mode)) {
                int id=Integer.parseInt(args.getString("widget_id","0"));require(WidgetBinding.owns(context,id));
                android.content.SharedPreferences prefs=SecureStorage.prefs(context);require(WidgetBinding.permitted(prefs,id));
                String device=RakApiVehicle.device(RakApiProfiles.active(context));require(device.equals(prefs.getString("cloud_device","")));
                android.content.SharedPreferences cache=context.getSharedPreferences(VehicleWidgets.CACHE,0);
                long until=android.os.SystemClock.elapsedRealtime()+15000;
                while((WidgetRead.running.get()||WidgetRead.queued(context))&&android.os.SystemClock.elapsedRealtime()<until)Thread.sleep(100);
                require(!WidgetRead.running.get()&&!WidgetRead.queued(context));
                try(WidgetTransport read=new WidgetTransport(context,device)){require(WidgetTransport.wakeCapable(read.get(10000).capabilities));}
                android.content.Intent update=new android.content.Intent(context,VehicleWidgets.Large.class).setAction(android.appwidget.AppWidgetManager.ACTION_APPWIDGET_UPDATE).putExtra(android.appwidget.AppWidgetManager.EXTRA_APPWIDGET_IDS,new int[]{id,id});
                context.sendBroadcast(update);until=android.os.SystemClock.elapsedRealtime()+15000;
                while((!cache.getBoolean("vehicle_refresh_resets_idle",false)||!device.equals(cache.getString("device",""))||WidgetRead.running.get()||WidgetRead.queued(context))&&android.os.SystemClock.elapsedRealtime()<until)Thread.sleep(100);
                require(cache.getBoolean("vehicle_refresh_resets_idle",false)&&device.equals(cache.getString("device",""))&&!WidgetRead.running.get()&&!WidgetRead.queued(context));
                // No second user action: a delayed vehicle packet must be read by the passive follow-up.
                until=android.os.SystemClock.elapsedRealtime()+18000;
                while(!"on".equals(cache.getString("connection",""))&&android.os.SystemClock.elapsedRealtime()<until)Thread.sleep(100);
                require("on".equals(cache.getString("connection","")));
                context.sendBroadcast(update);Thread.sleep(1000);until=android.os.SystemClock.elapsedRealtime()+12000;
                while((WidgetRead.running.get()||WidgetRead.queued(context))&&android.os.SystemClock.elapsedRealtime()<until)Thread.sleep(100);
                require(!WidgetRead.running.get()&&!WidgetRead.queued(context));
                android.app.PendingIntent refresh=VehicleWidgets.read(context,id,0);refresh.send();
                until=android.os.SystemClock.elapsedRealtime()+2000;
                while(!WidgetRead.running.get()&&!WidgetRead.queued(context)&&android.os.SystemClock.elapsedRealtime()<until)Thread.sleep(25);
                require(WidgetRead.running.get()||WidgetRead.queued(context));refresh.send();
                Thread.sleep(4000);
            } else if ("delete_widget_wake_fixture".equals(mode)) {
                int id=Integer.parseInt(args.getString("widget_id","0"));require(WidgetBinding.owns(context,id));
                new android.appwidget.AppWidgetHost(context,0x52414B).deleteAppWidgetId(id);
            } else if ("native_phase_state".equals(mode)) {
                new RakCarReadProbe(this,context).nativePhase(args.getString("provider",""),args.getString("phase_stage",""),result);
            } else if ("rak_car_fresh".equals(mode)||"rak_car_stale".equals(mode)) {
                new RakCarReadProbe(this,context).run("rak_car_stale".equals(mode),args.getString("server",""));
            } else if ("reject_old_qr".equals(mode)) {
                boolean rejected=false;try{invitation();}catch(IllegalArgumentException expected){rejected=true;}
                require(rejected&&!RakApiProfiles.configured(SecureStorage.prefs(context)));
            } else if ("wrong_pin".equals(mode) || "wrong_server".equals(mode)) {
                RakConnectionLog.clear(context);
                boolean rejected = false;
                try { RakApiIdentity.pair(context, invitation()); }
                catch (RakApiTransport.ConnectFailure failure) {
                    rejected = failure.kind == RakApiTransport.Failure.SECURITY_OR_PROTOCOL;
                }
                require(rejected && !RakApiProfiles.awaitingApproval(SecureStorage.prefs(context))
                        && !RakApiProfiles.configured(SecureStorage.prefs(context)));
                JSONArray events = diagnosticEvents(context);
                require(event(events, "local", "wrong_pin".equals(mode) ? "SERVER_KEY" : "SERVER_INFO", "FAILED"));
                require(!event(events, "local", "PAIR_BEGIN", "START"));
                require(!routeStarted(events, "external"));
            } else if ("pair".equals(mode)) {
                RakConnectionLog.clear(context);
                android.content.SharedPreferences.Editor edit = SecureStorage.prefs(context).edit();
                SecureStorage.write(context, edit, SecureStorage.Kind.HA,
                        "synthetic-legacy-placeholder".getBytes(StandardCharsets.UTF_8));
                require(edit.commit());
                RakApiIdentity.Pending candidate = RakApiIdentity.pair(context, invitation());
                RakApiProfiles.savePending(context, candidate);
                require(SecureStorage.present(SecureStorage.prefs(context), SecureStorage.Kind.HA));
                require(!RakApiProfiles.configured(SecureStorage.prefs(context)));
                JSONArray events = diagnosticEvents(context);
                require(event(events, "local", "SERVER_INFO", "OK"));
                require(event(events, "local", "PAIR_BEGIN", "OK"));
                require(event(events, "local", "PAIR_PROVE", "OK"));
                result.putString("code", candidate.code);
                result.putString("client_id", candidate.profile.clientId);
            } else if ("before_approval".equals(mode)) {
                RakConnectionLog.clear(context);
                RakApiIdentity.Profile candidate = RakApiProfiles.pending(context);
                local(candidate);
                boolean rejected = false;
                try (RakApiSession ignored = RakApiSession.connect(context, candidate)) { }
                catch (RakApiTransport.Refused failure) { rejected = failure.forbidden; }
                require(rejected && RakApiProfiles.awaitingApproval(SecureStorage.prefs(context)));
                JSONArray events=diagnosticEvents(context);
                authDenied(events);
                require(!routeStarted(events,"external")); // Only one address configured.
            } else if ("read".equals(mode)) {
                RakApiIdentity.Profile candidate = RakApiProfiles.pending(context);
                local(candidate);
                try (RakApiSession session = RakApiSession.connect(context, candidate)) {
                    RakApiProfiles.promote(context, candidate, session);
                    require(!RakApiProfiles.awaitingApproval(SecureStorage.prefs(context)));
                    require(!SecureStorage.present(SecureStorage.prefs(context), SecureStorage.Kind.HA));
                    require(candidate.same(RakApiProfiles.active(context)));
                    require(SecureStorage.prefs(context).edit().putInt("legal_revision",LegalScreen.REVISION).commit());
                    require(RakApiVehicle.device(candidate).equals(SecureStorage.prefs(context).getString("cloud_device","")));
                    JSONObject speed = session.state().getJSONObject("fields").getJSONObject("speed");
                    require(speed.getDouble("value") == Double.parseDouble(args.getString("speed")));
                    require("unverified".equals(speed.getString("quality")) && speed.isNull("vehicle_measured_at"));
                    require(Double.parseDouble(RakApiVehicle.value("speed",speed))==Double.parseDouble(args.getString("speed")));
                    require("speed".equals(RakApiVehicle.field(RakApiVehicle.id("speed"))));
                    require("unknown".equals(RakApiVehicle.value("speed",new JSONObject().put("quality","invalid").put("value",10))));
                    require(session.location().getJSONObject("fields").has("latitude"));
                    require(session.subscribe("state").getJSONObject("fields").has("speed"));
                    session.events();
                    session.unsubscribe();
                    Instant end = Instant.now();
                    require(session.history("speed", end.minusSeconds(300), end).has("points"));
                }
                try (RakApiSession second = RakApiSession.connect(context, RakApiProfiles.active(context))) {
                    require(second.state().getJSONObject("fields").has("speed"));
                }
                WidgetTransport widgets=new WidgetTransport(context,RakApiVehicle.device(candidate));
                WidgetTransport.Snapshot widget=widgets.get(10000);
                require(Double.parseDouble(RakApiVehicle.value("speed",widget.fields.getJSONObject("speed")))==Double.parseDouble(args.getString("speed")));
                require(RakApiVehicle.permittedCommand(widget.capabilities,"start")&&!RakApiVehicle.permittedCommand(widget.capabilities,"guard_off"));
                com.google.zxing.common.BitMatrix matrix=new com.google.zxing.qrcode.QRCodeWriter().encode("synthetic-local-qr",com.google.zxing.BarcodeFormat.QR_CODE,240,240);
                byte[] pixels=new byte[240*240];
                for(int y=0;y<240;y++)for(int x=0;x<240;x++)pixels[y*240+x]=(byte)(matrix.get(x,y)?0:255);
                require("synthetic-local-qr".equals(RakQrScanner.decode(pixels,240,240)));
                String dense="synthetic-"+new String(new char[700]).replace('\0','x');
                com.google.zxing.common.BitMatrix large=new com.google.zxing.qrcode.QRCodeWriter().encode(dense,com.google.zxing.BarcodeFormat.QR_CODE,640,640);
                byte[] landscape=new byte[960*720];java.util.Arrays.fill(landscape,(byte)255);
                for(int y=0;y<640;y++)for(int x=0;x<640;x++)landscape[(y+40)*960+x+160]=(byte)(large.get(x,y)?0:255);
                require(dense.equals(RakQrScanner.decode(landscape,960,720)));
                for(int n=0;n<landscape.length;n++)landscape[n]=(byte)(255-(landscape[n]&255));
                require(dense.equals(RakQrScanner.decode(landscape,960,720)));
                require(java.util.Arrays.equals(RakQrScanner.fit(400,700,1080,1920),new int[]{394,700}));
                require(java.util.Arrays.equals(RakQrScanner.fit(700,400,1920,1080),new int[]{700,394}));
            } else if ("migrate_profile".equals(mode)) {
                RakApiIdentity.Profile old=RakApiProfiles.active(context);
                local(old);
                // Emulate the encrypted representation written by 4.7.4, not a new identity.
                JSONObject stored=old.json();stored.remove("profile_version");
                stored.put("local_url","http://127.0.0.1:8123");
                android.content.SharedPreferences.Editor ed=SecureStorage.prefs(context).edit();
                SecureStorage.write(context,ed,SecureStorage.Kind.RAK_PAIR,stored.toString().getBytes(StandardCharsets.UTF_8));
                require(ed.commit());
                RakApiIdentity.Profile migrated=RakApiProfiles.active(context);
                require(migrated.local.isEmpty()&&old.alias.equals(migrated.alias)&&old.clientId.equals(migrated.clientId));
                require(RakApiProfiles.updateFromInvitation(context,invitation(),()->true));
                require(old.same(RakApiProfiles.active(context)));
                try(RakApiSession session=RakApiSession.connect(context,old)){
                    require(session.state().getJSONObject("fields").has("speed"));
                }
            } else if ("routes_prepare".equals(mode)) {
                RakApiIdentity.Profile original=RakApiProfiles.active(context);
                local(original);
                String external=EXTERNAL;
                RakConnectionLog.clear(context);
                RakApiIdentity.Profile both=RakApiProfiles.editAddresses(context,localOrigin,external);
                require(both.same(RakApiProfiles.active(context))&&original.alias.equals(both.alias));
                JSONArray events = diagnosticEvents(context);
                checkedRoute(events, "local");
                checkedRoute(events, "external");
                // Even unchanged addresses must be checked, not silently accepted.
                RakConnectionLog.clear(context);
                require(both.same(RakApiProfiles.editAddresses(context, localOrigin, external)));
                events = diagnosticEvents(context);
                checkedRoute(events, "local");
                checkedRoute(events, "external");
                require(both.same(RakApiProfiles.active(context)));
                RakConnectionLog.clear(context);
                try(RakApiSession session=RakApiSession.connect(context,both)){
                    require(!session.external()&&session.state().getJSONObject("fields").has("speed"));
                }
                events=diagnosticEvents(context);
                require(routeStarted(events,"local")&&routeStarted(events,"external"));
                require(event(events,"local","AUTH_PROVE","OK")&&!event(events,"external","AUTH_CHALLENGE","START"));
                // A failed external address must not commit; the local route is still checked.
                RakConnectionLog.clear(context);
                boolean refused=false;
                try{RakApiProfiles.editAddresses(context,localOrigin,HTTP_ERROR);}
                catch(RakApiProfiles.AddressFailure failure){refused=failure.result.contains("HTTP 503")&&failure.result.contains("Локальный: проверен");}
                require(refused&&both.same(RakApiProfiles.active(context)));
                events=diagnosticEvents(context);
                require(event(events,"external","SESSION","HTTP_STATUS"));
                checkedRoute(events,"local");
                require(!event(events,"local","FALLBACK","NETWORK_FALLBACK"));
                RakConnectionLog.clear(context);
                refused=false;
                try{RakApiProfiles.checkAddress(context,both,HTTP_ERROR,true);}
                catch(RakApiTransport.ConnectFailure failure){
                    RakConnectionLog.Diagnostic diag=RakConnectionLog.diagnostic(failure);
                    refused=failure.kind==RakApiTransport.Failure.ENDPOINT&&diag!=null&&diag.http==503;
                }
                require(refused&&!routeStarted(diagnosticEvents(context),"local"));
                RakConnectionLog.clear(context);
                RakApiProfiles.checkAddress(context,both,external,true);
                checkedRoute(diagnosticEvents(context),"external");
                require(!routeStarted(diagnosticEvents(context),"local")&&both.same(RakApiProfiles.active(context)));
                // A valid external CA certificate is not a valid locally pinned server key.
                RakConnectionLog.clear(context);
                refused=false;
                try(RakApiSession ignored=RakApiSession.connect(context,both.withAddresses(HTTP_ERROR,external))){}
                catch(RakApiTransport.ConnectFailure failure){refused=failure.kind==RakApiTransport.Failure.SECURITY_OR_PROTOCOL;}
                require(refused&&event(diagnosticEvents(context),"local","FALLBACK","DENIED")&&!event(diagnosticEvents(context),"external","AUTH_CHALLENGE","START"));
                // Save a real alternative port, prove the same server and restore original address.
                RakApiIdentity.Profile alternate=RakApiProfiles.editAddresses(context,alternateOrigin,external);
                require(alternateOrigin.equals(alternate.local)&&both.alias.equals(alternate.alias)&&both.clientId.equals(alternate.clientId));
                require(both.same(RakApiProfiles.editAddresses(context,localOrigin,external)));
                String changedIp=args.getString("changed_ip_origin");
                RakApiIdentity.Profile moved=RakApiProfiles.editAddresses(context,changedIp,external);
                require(changedIp.equals(moved.local)&&both.alias.equals(moved.alias)&&both.clientId.equals(moved.clientId));
                require(both.same(RakApiProfiles.editAddresses(context,localOrigin,external)));
                // Sign a different transcript with the real Keystore key. A valid DER signature
                // for the wrong connection nonce must never authorize this channel.
                try(RakApiTransport channel=RakApiTransport.open(localOrigin,false,both.serverId,both.spki)){
                    JSONObject challenge=channel.request("auth.challenge",new JSONObject().put("client_id",both.clientId));
                    String connection=RakApiWire.nonce(challenge.getString("connection_id"));
                    byte[] wrong=new byte[32];new java.security.SecureRandom().nextBytes(wrong);
                    String signature=RakApiIdentity.sign(context,both.alias,RakApiWire.transcript(RakApiWire.AUTH_TRANSCRIPT,
                            both.serverId,both.clientId,connection,RakApiWire.b64(wrong)));
                    refused=false;
                    try{channel.request("auth.prove",new JSONObject().put("signature",signature));}
                    catch(RakApiTransport.Refused failure){refused=failure.forbidden;}
                    require(refused);
                }
            } else if ("routes_external".equals(mode)) {
                RakConnectionLog.clear(context);
                RakApiIdentity.Profile both=RakApiProfiles.active(context);
                require(localOrigin.equals(both.local)&&EXTERNAL.equals(both.external));
                try(RakApiSession session=RakApiSession.connect(context,both.withAddresses(unavailableOrigin,both.external))){
                    require(session.external()&&session.state().getJSONObject("fields").has("speed"));
                    require(session.subscribe("state").getJSONObject("fields").has("speed"));
                }
                require(both.same(RakApiProfiles.active(context)));
                JSONArray events=diagnosticEvents(context);
                require(event(events,"local","FALLBACK","NETWORK_FALLBACK")||event(events,"local","FALLBACK","RACE_FALLBACK"));
                require(event(events,"external","AUTH_PROVE","OK")&&!event(events,"local","AUTH_CHALLENGE","START"));
            } else if ("routes_restore".equals(mode)) {
                RakApiIdentity.Profile both=RakApiProfiles.active(context);
                RakConnectionLog.clear(context);
                try(RakApiSession session=RakApiSession.connect(context,both)){
                    require(!session.external()&&session.state().getJSONObject("fields").has("speed"));
                }
                require(event(diagnosticEvents(context),"local","AUTH_PROVE","OK")&&!event(diagnosticEvents(context),"external","AUTH_CHALLENGE","START"));
                local(RakApiProfiles.editAddresses(context,localOrigin,""));
            } else if ("presentation".equals(mode) || "restricted_presentation".equals(mode)) {
                new RakPresentationProbe(this,context).run("restricted_presentation".equals(mode),Integer.parseInt(args.getString("widget_id","0")));
            } else if ("command".equals(mode)) {
                RakApiIdentity.Profile profile = RakApiProfiles.active(context);
                local(profile);
                try (RakApiSession session = RakApiSession.connect(context, profile)) {
                    require(session.commandCheck("start").getBoolean("available"));
                    boolean refused = false;
                    try { session.prepareConfirmedCommand("start", false); }
                    catch (IllegalArgumentException expected) { refused = true; }
                    require(refused);
                    RakApiSession.Offer offer = session.prepareConfirmedCommand("start", true);
                    JSONObject sent = session.executeConfirmedCommand(offer, true);
                    require("sent".equals(sent.getString("status")));
                    require("sent".equals(session.commandStatus("start", sent.getString("attempt_id")).getString("status")));
                    refused = false;
                    try { session.executeConfirmedCommand(offer, true); }
                    catch (IllegalStateException expected) { refused = true; }
                    require(refused);
                    try (RakApiSession second = RakApiSession.connect(context, profile)) {
                        refused = false;
                        try { second.executeConfirmedCommand(offer, true); }
                        catch (IllegalStateException expected) { refused = true; }
                        require(refused);
                    }
                }
            } else if ("uncertain_command".equals(mode)) {
                RakApiIdentity.Profile profile=RakApiProfiles.active(context);
                local(profile);
                try(RakApiSession session=RakApiSession.connect(context,profile.withAddresses("",EXTERNAL))){
                    require(session.external());
                    RakApiSession.Offer offer=session.prepareConfirmedCommand("start",true);
                    boolean uncertain=false;
                    try{session.executeConfirmedCommand(offer,true);}
                    catch(RakApiTransport.ConnectFailure failure){uncertain=failure.kind==RakApiTransport.Failure.ENDPOINT;}
                    require(uncertain);
                    boolean refused=false;
                    try{session.executeConfirmedCommand(offer,true);}catch(IllegalStateException expected){refused=true;}
                    require(refused);
                }
            } else if ("dynamic_restricted".equals(mode)) {
                RakDynamicScenarioChecks.restricted(context);
            } else if ("dynamic_wire".equals(mode)) {
                RakDynamicScenarioChecks.wire(context);
            } else if ("dynamic_ui".equals(mode)) {
                RakDynamicScenarioChecks.ui(this,context);
            } else if ("schema_mode".equals(mode)) {
                try(RakApiSession s=RakApiSession.connect(context,RakApiProfiles.active(context))){
                    require(RakScenarioSchema.mode(s.capabilities())==RakScenarioSchema.DYNAMIC);
                }
            } else if ("scenarios".equals(mode)) {
                RakApiIdentity.Profile profile = RakApiProfiles.active(context);
                local(profile);
                try (RakApiSession session = RakApiSession.connect(context, profile)) {
                    require(session.capabilities().getBoolean("scenario_management_available"));
                    RakScenarioSchema schema=session.scenarioSchema();
                    require(session.scenarios().getJSONArray("scenarios").length() == 0);
                    // No autonomous grant is issued by the harness. Even an enabled test rule cannot send.
                    JSONObject spec = new JSONObject().put("name", "Synthetic Android scenario")
                            .put("trigger", new JSONObject().put("type", "time").put("at", "12:34")
                                    .put("weekdays", new JSONArray().put(0)))
                            .put("conditions", JSONObject.NULL).put("action", "start");
                    JSONObject invalid = new JSONObject(spec.toString()).put("conditions", new JSONObject()
                            .put("field", "unknown_synthetic_field").put("operator", "eq").put("value", 0));
                    boolean rejected = false;
                    try { session.createDynamic(invalid, schema, true); }
                    catch (IllegalArgumentException expected) { rejected = true; }
                    require(rejected && session.scenarios().getJSONArray("scenarios").length() == 0);
                    JSONObject created = session.createDynamic(spec, schema, true);
                    String id = created.getString("scenario_id");
                    require(!created.getBoolean("enabled"));
                    require(session.scenarioDynamic(id).getBoolean("supported"));
                    JSONObject copied = session.copyDynamic(id, "Synthetic copy", schema, true);
                    String copy = copied.getString("scenario_id");
                    require(!copy.equals(id) && !copied.getBoolean("enabled"));
                    session.deleteScenario(copy, true);
                    require(session.enableDynamic(id, true).getBoolean("enabled"));
                    require(!session.disableScenario(id, true).getBoolean("enabled"));
                    session.deleteScenario(id, true);
                    require(session.scenarios().getJSONArray("scenarios").length() == 0);
                    session.scenarioResults("");
                }
            } else if ("native_stop_seed".equals(mode)) {
                RakApiIdentity.Profile profile=RakApiProfiles.active(context);
                local(profile);
                try(RakApiSession session=RakApiSession.connect(context,profile)){
                    JSONObject spec=new JSONObject().put("name","Synthetic stop rule")
                        .put("trigger",new JSONObject().put("type","time").put("at","12:34").put("weekdays",new JSONArray().put(0)))
                        .put("conditions",new JSONObject().put("group","or").put("children",new JSONArray()
                            .put(new JSONObject().put("field","ignition").put("operator","eq").put("value",false))
                            .put(new JSONObject().put("field","connection").put("operator","eq").put("value",true))))
                        .put("action","stop");
                    JSONObject created=session.createDynamic(spec,session.scenarioSchema(),true);
                    require(!created.getBoolean("enabled"));
                    String id=created.getString("scenario_id");
                    require(session.scenarioDynamic(id).getBoolean("supported"));
                    result.putString("scenario_id",id);
                }
            } else if ("native_stop_edited".equals(mode)) {
                RakApiIdentity.Profile profile=RakApiProfiles.active(context);
                local(profile);
                try(RakApiSession session=RakApiSession.connect(context,profile)){
                    String id=RakApiWire.uuid(args.getString("scenario_id"));
                    JSONObject observed=session.scenarioDynamic(id);
                    require(observed.getBoolean("supported")&&!observed.getBoolean("enabled"));
                    JSONObject spec=observed.getJSONObject("spec");
                    require("Synthetic HA edit".equals(spec.getString("name")));
                    require("stop".equals(spec.getString("action"))&&"13:45".equals(spec.getJSONObject("trigger").getString("at")));
                    require("or".equals(spec.getJSONObject("conditions").getString("group")));
                    session.deleteScenario(id,true);
                    require(session.scenarios().getJSONArray("scenarios").length()==0);
                }
            } else if ("revoked".equals(mode)) {
                RakConnectionLog.clear(context);
                RakApiIdentity.Profile profile = RakApiProfiles.active(context);
                local(profile);
                boolean refused = false;
                try (RakApiSession ignored = RakApiSession.connect(context,
                        profile.withAddresses(localOrigin,EXTERNAL))) { }
                catch (RakApiTransport.Refused failure) { refused = failure.forbidden; }
                require(refused);
                JSONArray events=diagnosticEvents(context);
                require(routeStarted(events,"local")&&routeStarted(events,"external"));
                authDenied(events);
                require(profile.same(RakApiProfiles.active(context)));
            } else throw new IllegalArgumentException("Invalid isolated mode");
            result.putString("probe", "PASS");
            finish(Activity.RESULT_OK, result);
        } catch (Throwable failure) {
            // No arguments, invitations, URLs, credentials or response payloads in output.
            String failureCode = failure.getClass().getSimpleName();
            // Report only a synthetic assertion's source line, never its message or arguments.
            if (failure instanceof AssertionError) {
                for (StackTraceElement frame : failure.getStackTrace()) {
                    if (RakApiProbe.class.getName().equals(frame.getClassName())
                            && !"require".equals(frame.getMethodName())) {
                        failureCode += "_L" + frame.getLineNumber();
                        break;
                    }
                }
            }
            if(failure instanceof AssertionError)for(StackTraceElement frame:failure.getStackTrace()){
                if((DirectCloudChecks.class.getName().equals(frame.getClassName())
                        ||RakSensorChecks.class.getName().equals(frame.getClassName())
                        ||ProviderTransportChecks.class.getName().equals(frame.getClassName()))
                        &&!"require".equals(frame.getMethodName())){
                    failureCode+="_"+frame.getClassName().substring(frame.getClassName().lastIndexOf('.')+1)+"_L"+frame.getLineNumber();
                    break;
                }
            }
            // Include only method source lines from our own synthetic probe, including nested UI assertions.
            if(failure instanceof AssertionError){Throwable nested=failure;for(int depth=0;nested!=null&&depth<4;depth++,nested=nested.getCause()){for(StackTraceElement frame:nested.getStackTrace()){if((RakOfflineVisualProbe.class.getName().equals(frame.getClassName())||RakPresentationProbe.class.getName().equals(frame.getClassName()))&&!"require".equals(frame.getMethodName())&&!"ui".equals(frame.getMethodName())){failureCode+="_"+(frame.getClassName().endsWith("RakOfflineVisualProbe")?"OFFLINE":"PRESENTATION")+"_L"+frame.getLineNumber();break;}}}}
            if(failure instanceof AssertionError){
                Throwable nested=failure;
                for(int depth=0;nested!=null&&depth<4;depth++,nested=nested.getCause()){
                    for(StackTraceElement frame:nested.getStackTrace()){
                        if(RakCarReadProbe.class.getName().equals(frame.getClassName())
                                && !"require".equals(frame.getMethodName()) && !"ui".equals(frame.getMethodName())){
                            failureCode+="_CAR_L"+frame.getLineNumber();
                            break;
                        }
                    }
                }
            }
            if(failure instanceof AssertionError){
                Throwable nested=failure;
                manualUi: for(int depth=0;nested!=null&&depth<4;depth++,nested=nested.getCause()){
                    for(StackTraceElement frame:nested.getStackTrace()){
                        if(RakManualTecelDashboardProbe.class.getName().equals(frame.getClassName())
                                && !"require".equals(frame.getMethodName()) && !"start".equals(frame.getMethodName())){
                            failureCode+="_MANUAL_UI_L"+frame.getLineNumber();
                            break manualUi;
                        }
                    }
                }
            }
            RakConnectionLog.Diagnostic diagnostic=RakConnectionLog.diagnostic(failure);
            if(diagnostic!=null)failureCode+="_"+diagnostic.stage.name()+"_"+diagnostic.error.name()+"_HTTP"+diagnostic.http;
            if(failure instanceof RakApiProfiles.AddressFailure){
                try{
                    JSONArray events=diagnosticEvents(getTargetContext());
                    StringBuilder safe=new StringBuilder();
                    for(int i=0;i<events.length();i++){
                        JSONObject e=events.getJSONObject(i);
                        if(!"FAILED".equals(e.optString("code"))&&!"FORBIDDEN".equals(e.optString("code"))&&e.optInt("http_status")<400)continue;
                        String route=e.getString("route");
                        if(!"local".equals(route)&&!"external".equals(route))continue;
                        safe.append(route).append("_").append(RakConnectionLog.Stage.valueOf(e.getString("stage")).name()).append("_").append(RakConnectionLog.ErrorClass.valueOf(e.getString("exception_code")).name()).append("_").append(e.optString("exception_class","Unknown")).append("_HTTP").append(e.optInt("http_status")).append("_MS").append(e.optLong("stage_ms")).append(";");
                    }
                    if(safe.length()>0)failureCode+="_"+safe;
                }catch(Exception ignored){}
            }
            result.putString("probe", failureCode);
            finish(Activity.RESULT_CANCELED, result);
        }
    }
}
