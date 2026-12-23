package ru.rak.ha;

import android.content.Context;
import org.json.*;
import java.net.*;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.security.KeyPairGenerator;
import java.security.spec.ECGenParameterSpec;
import java.util.UUID;

/** Disposable HTTPS error fixtures and private journal only. No vehicle operations. */
final class RakDiagnosticChecks {
    static void require(boolean ok){if(!ok)throw new AssertionError("Diagnostic assertion");}
    static void run(Context c)throws Exception {
        require(!RakLanPermission.required(29,37)&&!RakLanPermission.required(36,37)
                &&!RakLanPermission.required(37,34)&&RakLanPermission.required(37,37));
        RakConnectionLog.clear(c);
        KeyPairGenerator gen=KeyPairGenerator.getInstance("EC");gen.initialize(new ECGenParameterSpec("secp256r1"));
        String key=RakApiWire.b64(gen.generateKeyPair().getPublic().getEncoded()),id=UUID.randomUUID().toString();
        for(int code:new int[]{400,401,403,429,502,503,504,409,413})http(c,key,id,code);
        require(RakDashboard.blocksAutomaticReconnect(new RakApiTransport.Refused(true)));
        tls(c,key,id,true);
        tls(c,key,id,false);
        int unused;
        try(ServerSocket s=new ServerSocket(0,1,InetAddress.getByName("127.0.0.1"))){unused=s.getLocalPort();}
        try(RakApiTransport ignored=RakApiTransport.open(c,"https://127.0.0.1:"+unused,false,id,key)){throw new AssertionError();}
        catch(RakApiTransport.ConnectFailure e){require(e.kind==RakApiTransport.Failure.NETWORK&&RakConnectionLog.diagnostic(e).stage==RakConnectionLog.Stage.TCP);}
        ByteArrayOutputStream out=new ByteArrayOutputStream();RakConnectionLog.write(c,out);
        String raw=out.toString("UTF-8");
        JSONArray events=new JSONObject(raw).getJSONArray("events");
        for(int status:new int[]{400,401,403,429,502,503,504,409,413}){boolean found=false;for(int n=0;n<events.length();n++)if(events.getJSONObject(n).optInt("http_status")==status)found=true;require(found);}
        require(!raw.contains(id)&&!raw.contains(key)&&!raw.contains("127.0.0.1")&&!raw.contains("synthetic-secret"));
        RakConnectionLog.Trace trace=new RakConnectionLog.Trace(c,false);
        trace.begin(RakConnectionLog.Stage.DNS);
        UnknownHostException dns=new UnknownHostException("synthetic-secret");
        trace.fail(dns);
        IOException wrapped=new IOException("synthetic-secret");
        trace.attach(wrapped);
        RakConnectionLog.Diagnostic d=RakConnectionLog.diagnostic(wrapped);
        require(d!=null&&d.stage==RakConnectionLog.Stage.DNS&&d.error==RakConnectionLog.ErrorClass.DNS);
        require(!new String(RakConnectionLog.export(c),StandardCharsets.UTF_8).contains("synthetic-secret"));
        for(int n=0;n<800;n++)trace.event(RakConnectionLog.Stage.DNS,RakConnectionLog.Code.OK);
        require(new File(c.getNoBackupFilesDir(),"rak-connect.previous.jsonl").isFile());
        require(new File(c.getNoBackupFilesDir(),"rak-connect.jsonl").length()<=65536);
        require(new File(c.getNoBackupFilesDir(),"rak-connect.previous.jsonl").length()<=65536);
        require(new JSONObject(new String(RakConnectionLog.export(c),StandardCharsets.UTF_8)).getJSONArray("events").length()>0);
        RakConnectionLog.clear(c);require(new JSONObject(new String(RakConnectionLog.export(c),StandardCharsets.UTF_8)).getJSONArray("events").length()==0);
        concurrentJournal(c);
    }

    static void permissionDenied(Context c)throws Exception {
        require(RakLanPermission.required(c)&&RakLanPermission.missing(c));
        RakConnectionLog.clear(c);
        KeyPairGenerator gen=KeyPairGenerator.getInstance("EC");gen.initialize(new ECGenParameterSpec("secp256r1"));
        String key=RakApiWire.b64(gen.generateKeyPair().getPublic().getEncoded()),id=UUID.randomUUID().toString();
        try(RakApiTransport ignored=RakApiTransport.openPreferred(c,"https://192.168.10.1:8443","",id,key)){
            throw new AssertionError("LAN must be blocked before TCP");
        }catch(RakApiTransport.ConnectFailure e){
            require(e.kind==RakApiTransport.Failure.NETWORK);
            RakConnectionLog.Diagnostic d=RakConnectionLog.diagnostic(e);
            require(d!=null&&d.stage==RakConnectionLog.Stage.LAN_PERMISSION&&d.explanation().equals(RakLanPermission.WARNING));
        }
        JSONArray events=new JSONObject(new String(RakConnectionLog.export(c),StandardCharsets.UTF_8)).getJSONArray("events");
        boolean denied=false;
        for(int i=0;i<events.length();i++){
            JSONObject row=events.getJSONObject(i);
            String stage=row.getString("stage");
            require(!"TCP".equals(stage)&&!"SESSION".equals(stage)&&!"external".equals(row.getString("route")));
            if("ROUTE".equals(stage))require(!row.getBoolean("local_network_permission")&&row.getInt("target_sdk")==37);
            if("LAN_PERMISSION".equals(stage)&&"DENIED".equals(row.getString("code")))denied=true;
        }
        require(denied);
        // An external attempt is not rejected by the app's local permission guard.
        int unused;
        try(ServerSocket s=new ServerSocket(0,1,InetAddress.getByName("127.0.0.1"))){unused=s.getLocalPort();}
        RakConnectionLog.clear(c);
        try(RakApiTransport ignored=RakApiTransport.openPreferred(c,"https://192.168.10.1:8443","https://127.0.0.1:"+unused,id,key)){
            throw new AssertionError("Unused synthetic endpoint");
        }catch(RakApiTransport.ConnectFailure e){
            RakConnectionLog.Diagnostic d=RakConnectionLog.diagnostic(e);
            require(d!=null&&d.stage!=RakConnectionLog.Stage.LAN_PERMISSION);
        }
        events=new JSONObject(new String(RakConnectionLog.export(c),StandardCharsets.UTF_8)).getJSONArray("events");
        boolean fallback=false,external=false;
        for(int i=0;i<events.length();i++){
            JSONObject row=events.getJSONObject(i);
            if("FALLBACK".equals(row.getString("stage"))&&"NETWORK_FALLBACK".equals(row.getString("code")))fallback=true;
            if("external".equals(row.getString("route"))){external=true;require(!"LAN_PERMISSION".equals(row.getString("stage")));}
        }
        require(fallback&&external);
        RakConnectionLog.clear(c);
    }

    static void concurrentJournal(Context c)throws Exception {
        require(!RakApiProfiles.configured(SecureStorage.prefs(c)));
        java.util.concurrent.ExecutorService pool=java.util.concurrent.Executors.newFixedThreadPool(4);
        java.util.List<java.util.concurrent.Future<?>> writers=new java.util.ArrayList<>();
        try{
            for(int i=0;i<4;i++){
                final boolean external=(i%2)==0;
                writers.add(pool.submit(()->{
                    RakConnectionLog.Trace t=new RakConnectionLog.Trace(c,external);
                    for(int n=0;n<20;n++)t.event(RakConnectionLog.Stage.DNS,RakConnectionLog.Code.OK);
                }));
            }
            for(java.util.concurrent.Future<?> writer:writers)writer.get(10,java.util.concurrent.TimeUnit.SECONDS);
        }finally{pool.shutdownNow();}
        JSONArray entries=new JSONObject(new String(RakConnectionLog.export(c),StandardCharsets.UTF_8)).getJSONArray("events");
        java.util.Map<String,Integer> counts=new java.util.HashMap<>();
        java.util.Set<String> allowed=new java.util.HashSet<>(java.util.Arrays.asList(
            "utc","attempt","route","stage","code","elapsed_ms","stage_ms","exception_code",
            "android_sdk","android_version","app_version","wifi","cellular","vpn",
            "network_available","internet_permission","target_sdk","local_network_permission","exception_class","api_url","http_status"));
        require(entries.length()==84);
        for(int i=0;i<entries.length();i++){
            JSONObject row=entries.getJSONObject(i);
            java.util.Iterator<String> keys=row.keys();
            while(keys.hasNext())require(allowed.contains(keys.next()));
            String attempt=UUID.fromString(row.getString("attempt")).toString();
            counts.put(attempt,counts.getOrDefault(attempt,0)+1);
        }
        require(counts.size()==4);
        for(int count:counts.values())require(count==21);
        RakConnectionLog.clear(c);
        require(new JSONObject(new String(RakConnectionLog.export(c),StandardCharsets.UTF_8)).getJSONArray("events").length()==0);
    }

    /** Both HTTPS routes must reject plaintext on a TLS socket. */
    static void tls(Context c,String key,String id,boolean external)throws Exception {
        try(ServerSocket server=new ServerSocket(0,1,InetAddress.getByName("127.0.0.1"))){
            server.setSoTimeout(15000);
            Thread fixture=new Thread(()->{
                try(Socket peer=server.accept()){
                    peer.setSoTimeout(5000);
                    if(peer.getInputStream().read()<0)return;
                    peer.getOutputStream().write("HTTP/1.1 400 Test\r\nContent-Length: 0\r\n\r\n".getBytes(StandardCharsets.US_ASCII));
                    peer.getOutputStream().flush();
                }catch(Exception ignored){}
            },"synthetic-tls-diagnostic");fixture.start();
            try(RakApiTransport ignored=RakApiTransport.open(c,"https://127.0.0.1:"+server.getLocalPort(),external,id,key)){throw new AssertionError();}
            catch(RakApiTransport.ConnectFailure e){
                RakConnectionLog.Diagnostic diag=RakConnectionLog.diagnostic(e);
                require(e.kind==RakApiTransport.Failure.SECURITY_OR_PROTOCOL&&diag!=null&&diag.stage==RakConnectionLog.Stage.TLS);
                require(RakDashboard.blocksAutomaticReconnect(e));
            }finally{fixture.join(16000);}
        }
    }
    static void http(Context c,String key,String id,int status)throws Exception {
        int port=status==503?18444:status==400?18445:status==403?18446:status==429?18447:status==409?18448:status==413?18449:status==502?18450:status==504?18451:18452;
        try(RakApiTransport ignored=RakApiTransport.open(c,"https://10.0.2.2:"+port,true,id,key)){throw new AssertionError();}
        catch(RakApiTransport.ConnectFailure e){
            RakConnectionLog.Diagnostic diag=RakConnectionLog.diagnostic(e);
            require(e.kind==RakApiTransport.Failure.ENDPOINT&&diag!=null&&diag.stage==RakConnectionLog.Stage.SESSION&&diag.http==status);
            require(RakDashboard.blocksAutomaticReconnect(e)==(status!=502&&status!=503&&status!=504));
        }
    }

}
