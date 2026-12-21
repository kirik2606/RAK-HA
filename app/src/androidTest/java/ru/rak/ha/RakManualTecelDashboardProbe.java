package ru.rak.ha;

import android.content.SharedPreferences;
import android.view.View;
import android.view.ViewGroup;
import android.widget.TextView;
import java.time.Instant;
import java.util.ArrayList;
import java.util.UUID;
import org.json.JSONArray;
import org.json.JSONObject;

/** Real rendered HA dashboard with a synthetic snapshot; starts no feed and sends no commands. */
final class RakManualTecelDashboardProbe {
    private static final String GENERATION="4b536804-be27-44e1-b434-424a98fcb76c";
    private static void require(boolean actual,String label){if(!actual)throw new AssertionError(label);}
    private static JSONObject fields(Object value,long at)throws Exception{
        return new JSONObject().put("value",value).put("quality","unverified")
            .put("ha_observed_at",Instant.ofEpochMilli(at).toString()).put("vehicle_measured_at",JSONObject.NULL);
    }
    private static JSONObject copy(JSONObject object)throws Exception{return new JSONObject(object.toString());}
    private static JSONObject caps(boolean canRead)throws Exception{
        return new JSONObject().put("tecel_session_independent",true).put("vehicle_data_available",canRead)
            .put("location_available",false).put("commands_available",false)
            .put("permissions",new JSONArray().put("vehicle.read").put("command.start"));
    }
    private static JSONObject manualCaps(boolean canRead)throws Exception{
        return caps(canRead).put("native_manual_tecel_start",new JSONObject()
            .put("basis","native_manual_tecel_start_v1").put("action","start").put("proof_generation",GENERATION));
    }
    private static void snapshot(MainActivity a,JSONObject caps,JSONObject values)throws Exception{
        RakDashboard feed=a.cloud.rakLive;
        require(feed!=null&&feed.current()&&!feed.running(),"synthetic authenticated route scope, never a network feed");
        a.cloud.rakSnapshot(caps,values,new JSONObject(),false,System.currentTimeMillis(),true);
        require(a.cloud.rakLive==feed&&feed.current()&&!feed.running(),"snapshot must not open a transport");
        a.cloud.render();
    }
    private static void start(MainActivity a,boolean enabled,String label){
        HoldButton button=RakOfflineVisualProbe.engine(a);
        require(button.isEnabled()==enabled,label+" (enabled="+button.isEnabled()+")");
        require((enabled?"Автозапуск":"Двигатель").contentEquals(button.getText()),label+" (unexpected engine action)");
        require(a.cloud.engineCommand()==(enabled?AutostartState.START:AutostartState.NONE),label+" (wrong logical action)");
    }
    private static boolean containsText(View v,String expected){
        if(v instanceof TextView&&((TextView)v).getText().toString().contains(expected))return true;
        if(v instanceof ViewGroup){ViewGroup group=(ViewGroup)v;for(int i=0;i<group.getChildCount();i++)
            if(containsText(group.getChildAt(i),expected))return true;}
        return false;
    }
    static void run(MainActivity a){
        CloudScreen c=a.cloud;
        SharedPreferences p=a.prefs;
        String oldSource=p.getString("online_source",null),oldSelected=p.getString("cloud_device",null);
        String oldVehicle=c.selected,oldRoute=c.routeKey;
        boolean oldHold=p.getBoolean("hold_to_send",true),hadHold=p.contains("hold_to_send");
        String cipher=SecureStorage.Kind.RAK_PAIR.cipher,iv=SecureStorage.Kind.RAK_PAIR.iv;
        require(a.demo()&&a.resumed&&c.active&&c.attached&&c.rakLive==null&&!RakApiProfiles.configured(p)
                &&!p.contains(cipher)&&!p.contains(iv)&&!VehicleProfiles.drafting(p),"disposable demo only");
        // Access.current() validates the same local route binding as production. These
        // placeholders are not encrypted credentials or a pairing and cannot open a session.
        String vehicle="rak-v1:"+UUID.randomUUID();
        String interlockKey="interlocks:"+TecelRetainedStart.privateBinding(VehicleProfiles.active(p),"ha:"+vehicle);
        try{
            require(p.edit().putBoolean(DemoSession.FLAG,false).putString("online_source","ha")
                .putString("cloud_device",vehicle).putString(cipher,"disposable-ui-fixture")
                .putString(iv,"invalid-fixture-iv").putBoolean("hold_to_send",false).commit(),"fixture settings");
            require(!a.demo()&&!OnlineSettings.direct(p),"fixture uses actual HA code, not demo buttons");
            c.selected=vehicle;c.routeKey=c.networkKey();c.rakLive=new RakDashboard(c);
            long now=System.currentTimeMillis(),old=now-180000;
            JSONObject legacy=caps(false);
            snapshot(a,legacy,new JSONObject());
            start(a,false,"old Gateway without telemetry cannot invent Start");

            // The previous Gateway uses fresh RPM to establish physical OFF.
            // Keep the independent engine_running field unobserved before its older blocked sample.
            JSONObject legacyOff=new JSONObject().put("rpm",fields(0,now))
                .put("remote_start_phase",fields("off",now)).put("remote_start_session",fields(false,now))
                .put("remote_start_readiness",fields("ready",now)).put("connection",fields(true,now));
            JSONObject legacyGranted=caps(true).put("commands_available",true)
                .put("manual_command_actions",new JSONArray().put("start"));
            snapshot(a,legacyGranted,legacyOff);
            start(a,true,"old Gateway retains ordinary fresh Start");
            require(c.visibleNativeAutostart()==null,"fresh legacy path is not a new opt-in");

            JSONObject grant=manualCaps(false);
            snapshot(a,grant,new JSONObject());
            start(a,true,"exact negotiated capability enables human Start without vehicle telemetry");
            NativeCachedAutostart shown=c.visibleNativeAutostart();
            require(shown!=null&&shown.manualTecelStart&&c.liveEngineCommand()==AutostartState.NONE
                 &&c.autostartStatus().running==null&&c.autostartStatus().phase==AutostartState.Phase.UNKNOWN,
                 "human action must not fabricate readings or bypass the ordinary/widget projection");
            require(RakOfflineVisualProbe.engine(a).performClick(),"tap opens a confirmation, not a send");
            boolean warned=false;
            for(android.app.Dialog dialog:new ArrayList<>(a.dialogs))if(dialog.isShowing())
                warned|=containsText(dialog.getWindow().getDecorView(),"Не запускайте двигатель в закрытом помещении");
            require(warned&&RakOfflineVisualProbe.clickDialog(a,"Отмена")&&c.rakCommand==null
                    &&c.waitingKey().isEmpty(),"existing warning and explicit cancel, zero dispatch");

            JSONObject sleeping=new JSONObject().put("connection",fields(false,now));
            snapshot(a,manualCaps(true),sleeping);
            start(a,true,"vehicle link down does not revoke the authenticated HA route");
            JSONObject invalid=copy(grant);invalid.getJSONObject("native_manual_tecel_start").put("action","stop");
            snapshot(a,invalid,new JSONObject());
            start(a,false,"unexpected operation does not authorize Start or Stop");
            require(!shown.current(c.visibleNativeAutostart(),System.currentTimeMillis()),"revocation cancels the exact shown offer");

            snapshot(a,manualCaps(true),new JSONObject().put("engine_running",
                fields(true,old).put("quality","stale").put("last_known",true)));
            start(a,false,"reliable last-known physical running vetoes Start without selecting Stop");
            snapshot(a,manualCaps(true),new JSONObject().put("engine_running",
                fields(JSONObject.NULL,now).put("quality","unknown")));
            start(a,false,"unknown projection cannot erase the running veto");

            JSONObject fallback=manualCaps(true).put("native_retained_start",new JSONObject()
                .put("basis","native_retained_start_v1").put("action","start").put("phase","off")
                .put("session",false).put("observed_at",Instant.ofEpochMilli(old-1000).toString())
                .put("proof_generation","a2834c0d-da4b-46c0-a99e-619a8359578b"));
            JSONObject olderStopped=new JSONObject().put("engine_running",fields(false,old-1000));
            require(RakApiVehicle.tecelAdvertisedFixedAction(olderStopped,fallback,System.currentTimeMillis())==AutostartState.START,
                "fixture independently grants the legacy retained fallback");
            snapshot(a,fallback,olderStopped);
            start(a,false,"older physically stopped fallback cannot bypass the more recent running veto");

            snapshot(a,manualCaps(true),new JSONObject().put("engine_running",fields(false,now))
                .put("remote_start_readiness",fields("blocked",now)));
            start(a,false,"explicit readiness denial wins after physical stop");
            snapshot(a,manualCaps(true),new JSONObject());
            start(a,false,"missing snapshot cannot erase explicit readiness denial");
            snapshot(a,manualCaps(true),new JSONObject().put("remote_start_readiness",
                fields("ready",System.currentTimeMillis())));
            start(a,true,"newer explicit ready clears its own veto");
            snapshot(a,manualCaps(true),new JSONObject().put("engine_running",
                fields(true,old).put("quality","stale").put("last_known",true)));
            start(a,true,"older replay cannot restore a veto after newer explicit engine OFF");
            require(!shown.current(c.visibleNativeAutostart(),System.currentTimeMillis()),"same generation after revocation does not revive prior intent");
            require(c.rakCommand==null&&!c.rakLive.running(),"no dispatch and no real feed");
        }catch(Exception e){throw new AssertionError(e);}
        finally{
            for(android.app.Dialog dialog:new ArrayList<>(a.dialogs))if(dialog.isShowing())dialog.dismiss();
            if(c.rakLive!=null){c.rakLive.close();c.rakLive=null;}
            c.haVehicleLink.clear();c.rakCaps=new JSONObject();c.rakAutostartFields=new JSONObject();
            c.rakNativeAutostart=null;c.haStartHint.clear();c.selected=oldVehicle;c.routeKey=oldRoute;
            SharedPreferences.Editor restore=p.edit().putBoolean(DemoSession.FLAG,true).remove(cipher).remove(iv);
            if(oldSource==null)restore.remove("online_source");else restore.putString("online_source",oldSource);
            if(oldSelected==null)restore.remove("cloud_device");else restore.putString("cloud_device",oldSelected);
            if(hadHold)restore.putBoolean("hold_to_send",oldHold);else restore.remove("hold_to_send");
            require(restore.commit(),"restore fixture settings");
            require(TecelStartAttempts.prefs(a).edit().remove(interlockKey).commit(),"remove disposable interlock record");
            DemoSession.load(c);c.render();
        }
    }
}
