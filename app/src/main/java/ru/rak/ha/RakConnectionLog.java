package ru.rak.ha;

import android.content.Context;
import android.content.pm.PackageManager;
import android.net.ConnectivityManager;
import android.net.NetworkCapabilities;
import android.os.Build;
import android.os.SystemClock;
import org.json.JSONArray;
import org.json.JSONObject;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.UUID;

/** Private bounded journal. Never accept arbitrary messages, URLs, payloads or exception text. */
final class RakConnectionLog {
    private static final int LIMIT = 65536;
    enum Stage { ROUTE, ADDRESS_REQUIRED, URL, LAN_POLICY, LAN_PERMISSION, DNS, TCP, TLS, HTTP, SESSION, SERVER_KEY, SERVER_INFO, AUTH_CHALLENGE, AUTH_PROVE, CAPABILITIES, PAIR_BEGIN, PAIR_PROVE, FALLBACK, TELEMETRY }
    enum Code { START, OK, SKIPPED, FAILED, DENIED, TIMEOUT, HTTP_STATUS, FORBIDDEN, UNAVAILABLE, NETWORK_FALLBACK, RACE_FALLBACK }
    enum ErrorClass { NONE, DNS, TCP, NO_ROUTE, TIMEOUT, TLS, CERTIFICATE, SECURITY, PROTOCOL, IO, INVALID, INTERRUPTED, OTHER }
    private static File file(Context c, boolean old) {
        return new File(c.getNoBackupFilesDir(), old ? "rak-connect.previous.jsonl" : "rak-connect.jsonl");
    }
    private static synchronized void append(Context c, JSONObject entry) {
        if (c == null) return;
        try {
            byte[] line = (entry.toString()+"\n").getBytes(StandardCharsets.UTF_8);
            if (line.length > LIMIT) return;
            File f=file(c,false), old=file(c,true);
            if (f.length()+line.length>LIMIT) {
                if (old.exists() && !old.delete()) return;
                if (!f.renameTo(old)) return;
            }
            try (FileOutputStream out=new FileOutputStream(f,true)) { out.write(line); }
        } catch (Exception ignored) { /* Diagnostics cannot change transport behavior. */ }
    }
    static synchronized void clear(Context c) throws IOException {
        for (boolean old:new boolean[]{false,true}) {
            File f=file(c,old); if(f.exists()&&!f.delete())throw new IOException("Journal clear failed");
        }
    }
    static synchronized byte[] export(Context c) throws Exception {
        JSONArray events=new JSONArray();
        for(boolean old:new boolean[]{true,false}) {
            File f=file(c,old);
            if(!f.isFile()||f.length()>LIMIT)continue;
            try(BufferedReader in=new BufferedReader(new InputStreamReader(new FileInputStream(f),StandardCharsets.UTF_8))){
                String line;while((line=in.readLine())!=null)try{events.put(new JSONObject(line));}catch(org.json.JSONException ignored){}
            }
        }
        return new JSONObject().put("format",1).put("events",events).toString().getBytes(StandardCharsets.UTF_8);
    }
    static ErrorClass classify(Throwable e) {
        if(e==null)return ErrorClass.NONE;
        for(Throwable t=e;t!=null;t=t.getCause()){
            if(t instanceof java.security.cert.CertificateException||t instanceof javax.net.ssl.SSLPeerUnverifiedException)return ErrorClass.CERTIFICATE;
            if(t==t.getCause())break;
        }
        for(Throwable t=e;t!=null;t=t.getCause()){
            if(t instanceof java.net.UnknownHostException)return ErrorClass.DNS;
            if(t instanceof java.net.ConnectException)return ErrorClass.TCP;
            if(t instanceof java.net.NoRouteToHostException)return ErrorClass.NO_ROUTE;
            if(t instanceof java.net.SocketTimeoutException || t instanceof java.util.concurrent.TimeoutException)return ErrorClass.TIMEOUT;
            if(t instanceof javax.net.ssl.SSLException)return ErrorClass.TLS;
            if(t instanceof java.security.GeneralSecurityException||t instanceof SecurityException)return ErrorClass.SECURITY;
            if(t instanceof java.net.ProtocolException)return ErrorClass.PROTOCOL;
            if(t instanceof InterruptedException)return ErrorClass.INTERRUPTED;
            if(t==t.getCause())break;
        }
        if(e instanceof IOException)return ErrorClass.IO;
        if(e instanceof IllegalArgumentException)return ErrorClass.INVALID;
        return ErrorClass.OTHER;
    }
    static String safeClass(Throwable e){
        for(Throwable t=e;t!=null;t=t.getCause()){
            if(t instanceof java.net.UnknownHostException)return "UnknownHostException";
            if(t instanceof java.net.ConnectException)return "ConnectException";
            if(t instanceof java.net.NoRouteToHostException)return "NoRouteToHostException";
            if(t instanceof java.net.SocketTimeoutException)return "SocketTimeoutException";
            if(t instanceof javax.net.ssl.SSLPeerUnverifiedException)return "SSLPeerUnverifiedException";
            if(t instanceof javax.net.ssl.SSLHandshakeException)return "SSLHandshakeException";
            if(t instanceof javax.net.ssl.SSLException)return "SSLException";
            if(t instanceof java.net.ProtocolException)return "ProtocolException";
            if(t instanceof java.io.EOFException)return "EOFException";
            if(t instanceof java.net.SocketException)return "SocketException";
            if(t instanceof java.io.InterruptedIOException)return "InterruptedIOException";
            String simple=t.getClass().getSimpleName();
            if("ConnectionShutdownException".equals(simple)||"StreamResetException".equals(simple))return simple;
            if(t==t.getCause())break;
        }
        switch(classify(e)){
            case DNS:return "UnknownHostException";case TCP:return "ConnectException";case NO_ROUTE:return "NoRouteToHostException";
            case TIMEOUT:return "SocketTimeoutOrTimeoutException";case TLS:return "SSLException";case CERTIFICATE:return "CertificateException";
            case SECURITY:return "SecurityException";case PROTOCOL:return "ProtocolException";case IO:return "IOException";
            case INVALID:return "IllegalArgumentException";case INTERRUPTED:return "InterruptedException";default:return "Other";
        }
    }
    static void write(Context c,OutputStream out)throws Exception{out.write(export(c));}
    static final class Diagnostic extends Exception {
        final Stage stage;final int http;final ErrorClass error;
        Diagnostic(Stage stage,int http,ErrorClass error){super("RAK diagnostic",null,false,false);this.stage=stage;this.http=http;this.error=error;}
        String explanation(){
            if(http>=400)return "HTTPS: HTTP "+http+(http==400?" · некорректный запрос":http==403?" · доступ или сессия запрещены":http==404?" · API v2 недоступен":http==409?" · сессия занята":http==429?" · превышен лимит подключений":ReadRecovery.temporaryHttp(http)?" · сервер недоступен":" · HTTP-отказ");
            String label;
            switch(stage){
                case ADDRESS_REQUIRED:label="Укажите новый HTTPS-адрес Integration 2.0.0 или обновите адрес через QR v2";break;
                case URL:label="Некорректный адрес RAK HA";break;
                case LAN_POLICY:label="Не подтверждён локальный адрес";break;
                case LAN_PERMISSION:return RakLanPermission.WARNING;
                case DNS:label="Не удалось разрешить адрес (DNS)";break;
                case TCP:label="Не удалось подключиться к серверу (TCP)";break;
                case TLS:label="Не подтверждён HTTPS-сертификат (TLS)";break;
                case HTTP:case SESSION:label="Не удалось открыть HTTPS-сессию API v2";break;
                case SERVER_KEY:label="Не подтверждён ключ сервера";break;
                case SERVER_INFO:label="Не подтверждён сервер или несовместимая версия API v2";break;
                case AUTH_CHALLENGE:case AUTH_PROVE:label="Не удалось авторизовать сопряжение";break;
                case CAPABILITIES:label="Не удалось получить разрешения API";break;
                case PAIR_BEGIN:case PAIR_PROVE:label="Не удалось выполнить сопряжение";break;
                default:label="Не удалось подключиться к RAK HA";
            }
            return error==ErrorClass.TIMEOUT?label+" · тайм-аут":error==ErrorClass.CERTIFICATE?label+" · сертификат отклонён":label;
        }
    }
    static Diagnostic diagnostic(Throwable e){for(Throwable t=e;t!=null;t=t.getCause()){for(Throwable x:t.getSuppressed())if(x instanceof Diagnostic)return (Diagnostic)x;if(t==t.getCause())break;}return null;}
    static String explanation(Throwable e,String fallback){Diagnostic d=diagnostic(e);return d==null?fallback:d.explanation();}
    static final class Trace {
        private final Context context;
        private final String attempt=UUID.randomUUID().toString();
        private final boolean external;
        private final long start=SystemClock.elapsedRealtime();
        private long stageStart=start;
        private Stage stage=Stage.ROUTE;
        private boolean secure;
        private int httpStatus;private ErrorClass lastError=ErrorClass.NONE;
        Trace(Context c,boolean external){context=c==null?null:c.getApplicationContext();this.external=external;emit(Stage.ROUTE,Code.START,0,null);}
        boolean localPermissionMissing(){return RakLanPermission.missing(context);}
        synchronized void scheme(boolean value){secure=value;}
        synchronized void begin(Stage value){stage=value;httpStatus=0;lastError=ErrorClass.NONE;stageStart=SystemClock.elapsedRealtime();emit(value,Code.START,0,null);}
        synchronized void ok(){emit(stage,Code.OK,0,null);}
        synchronized void event(Stage value,Code code){emit(value,code,0,null);}
        synchronized void http(int status){httpStatus=status;emit(stage,Code.HTTP_STATUS,status,null);}
        synchronized void fail(Throwable failure){ErrorClass kind=classify(failure);if(kind!=ErrorClass.IO||lastError==ErrorClass.NONE)lastError=kind;Code code=stage==Stage.LAN_PERMISSION?Code.DENIED:failure instanceof RakApiTransport.Refused?(((RakApiTransport.Refused)failure).forbidden?Code.FORBIDDEN:Code.UNAVAILABLE):classify(failure)==ErrorClass.TIMEOUT?Code.TIMEOUT:Code.FAILED;emit(stage,code,0,failure);}
        synchronized Stage stage(){return stage;}
        synchronized void attach(Throwable e){e.addSuppressed(new Diagnostic(stage,httpStatus,lastError));}
        // Only allowlisted counters and booleans. Never log values, names or raw payloads.
        synchronized void telemetry(JSONObject summary){
            try{JSONObject safe=new JSONObject();for(String key:new String[]{"read_available","location_available","catalog_enabled"})safe.put(key,summary.optBoolean(key));for(String prefix:new String[]{"state","location"})for(String suffix:new String[]{"fields","usable","unavailable","unknown","invalid","last_known"}){String key=prefix+"_"+suffix;safe.put(key,Math.max(0,Math.min(96,summary.optInt(key))));}safe.put("catalog_rows",Math.max(0,Math.min(96,summary.optInt("catalog_rows"))));append(context,safe.put("utc",Instant.now().toString()).put("attempt",attempt).put("route",external?"external":"local").put("stage",Stage.TELEMETRY.name()).put("code",Code.OK.name()).put("elapsed_ms",SystemClock.elapsedRealtime()-start));}catch(Exception ignored){}
        }
        private void emit(Stage value,Code code,int status,Throwable failure){
            if(context==null)return;
            try {
                long now=SystemClock.elapsedRealtime();
                JSONObject o=new JSONObject().put("utc",Instant.now().toString()).put("attempt",attempt)
                    .put("route",external?"external":"local").put("stage",value.name()).put("code",code.name())
                    .put("elapsed_ms",now-start).put("stage_ms",Math.max(0,now-stageStart))
                    .put("exception_code",classify(failure).name()).put("android_sdk",Build.VERSION.SDK_INT);
                if(failure!=null)o.put("exception_class",safeClass(failure));
                if(Build.VERSION.RELEASE!=null&&Build.VERSION.RELEASE.matches("[0-9.]{1,16}"))o.put("android_version",Build.VERSION.RELEASE);
                if(value==Stage.URL)o.put("api_url","https://[redacted]"+RakApiWire.PATH);
                if(status>=100&&status<=599)o.put("http_status",status);
                if(value==Stage.ROUTE){
                    try{o.put("app_version",context.getPackageManager().getPackageInfo(context.getPackageName(),0).versionName);}catch(Exception ignored){}
                    try{
                        ConnectivityManager cm=(ConnectivityManager)context.getSystemService(Context.CONNECTIVITY_SERVICE);
                        NetworkCapabilities n=cm==null?null:cm.getNetworkCapabilities(cm.getActiveNetwork());
                        o.put("wifi",n!=null&&n.hasTransport(NetworkCapabilities.TRANSPORT_WIFI))
                         .put("cellular",n!=null&&n.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR))
                         .put("vpn",n!=null&&n.hasTransport(NetworkCapabilities.TRANSPORT_VPN))
                         .put("network_available",n!=null)
                         .put("internet_permission",context.checkSelfPermission(android.Manifest.permission.INTERNET)==PackageManager.PERMISSION_GRANTED)
                         .put("target_sdk",context.getApplicationInfo().targetSdkVersion)
                         .put("local_network_permission",!RakLanPermission.missing(context));
                    }catch(Exception ignored){}
                }
                append(context,o);
            }catch(Exception ignored){}
        }
    }
}
