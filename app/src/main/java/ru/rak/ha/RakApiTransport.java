package ru.rak.ha;

import android.content.Context;
import android.os.Looper;
import static ru.rak.ha.RakConnectionLog.Stage.*;
import static ru.rak.ha.RakConnectionLog.Code.*;
import java.io.IOException;
import java.net.*;
import java.nio.ByteBuffer;
import java.nio.charset.CodingErrorAction;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.cert.CertificateException;
import java.security.cert.X509Certificate;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicBoolean;
import javax.net.ssl.*;
import okhttp3.*;
import org.json.JSONObject;

/** Parallel pre-auth route admission; sequential HTTPS requests on the selected session. No command replay. */
final class RakApiTransport implements AutoCloseable {
    enum Failure { NETWORK, SECURITY_OR_PROTOCOL, ENDPOINT, CLOSED }
    static final class ConnectFailure extends IOException {
        final Failure kind;
        ConnectFailure(Failure kind) { super("RAK HA connection: "+kind.name()); this.kind=kind; }
    }
    static final class Refused extends IOException {
        final boolean forbidden;
        Refused(boolean forbidden){super(forbidden?"RAK HA forbidden":"RAK HA unavailable");this.forbidden=forbidden;}
    }
    static final long LOCAL_PRIORITY_MS=200;
    private static final MediaType JSON=MediaType.get("application/json; charset=utf-8");
    private static final ThreadPoolExecutor CLEANUP=new ThreadPoolExecutor(1,1,15,TimeUnit.SECONDS,
            new ArrayBlockingQueue<>(8),r->{Thread t=new Thread(r,"rak-session-close");t.setDaemon(true);return t;},new ThreadPoolExecutor.AbortPolicy());
    static { CLEANUP.allowCoreThreadTimeOut(true); }
    private final OkHttpClient client;
    private final String origin;
    final boolean external;
    final RakConnectionLog.Trace trace;
    private final Object lifecycle=new Object();
    private volatile String token;
    private volatile boolean closed,verified,tcpConnected,tlsStarted,localRejected;
    private volatile Call activeCall;
    private volatile int requestId;
    private long started;

    private RakApiTransport(String address,boolean external,String serverId,String spki,RakConnectionLog.Trace trace)throws Exception{
        this.external=external;this.trace=trace;
        trace.scheme(true);trace.begin(URL);
        origin=RakApiWire.origin(address,external);
        RakApiWire.uuid(serverId);
        byte[] pin=RakApiWire.spki(spki);
        HttpUrl url=HttpUrl.get(origin);
        trace.ok();
        boolean numeric=url.host().matches("[0-9.]+")||url.host().contains(":");
        trace.begin(LAN_POLICY);
        if(!external&&numeric&&!RakApiWire.localAddress(InetAddress.getByName(url.host()))){
            trace.event(LAN_POLICY,DENIED);throw new ConnectFailure(Failure.SECURITY_OR_PROTOCOL);
        }
        trace.event(LAN_POLICY,external?SKIPPED:OK);
        if(numeric)trace.event(DNS,SKIPPED);
        OkHttpClient.Builder builder=new OkHttpClient.Builder()
            .proxy(Proxy.NO_PROXY).cookieJar(CookieJar.NO_COOKIES)
            .authenticator(okhttp3.Authenticator.NONE).proxyAuthenticator(okhttp3.Authenticator.NONE)
            .followRedirects(false).followSslRedirects(false).retryOnConnectionFailure(false)
            .connectTimeout(3,TimeUnit.SECONDS).readTimeout(35,TimeUnit.SECONDS)
            .writeTimeout(10,TimeUnit.SECONDS).callTimeout(45,TimeUnit.SECONDS)
            .connectionPool(new ConnectionPool(1,30,TimeUnit.SECONDS))
            // A POST may cross the network interceptor at most once, even on HTTP-level follow-ups.
            .addNetworkInterceptor(chain->{
                AtomicBoolean once=chain.request().tag(AtomicBoolean.class);
                if(once==null||!once.compareAndSet(false,true))throw new ProtocolException("HTTP follow-up refused");
                RakConnectionLog.Stage phase=chain.request().tag(RakConnectionLog.Stage.class);
                if(phase!=null)trace.begin(phase);
                return chain.proceed(chain.request());
            })
            .dns(host->{
                List<InetAddress> addresses=Dns.SYSTEM.lookup(host);
                if(!external)for(InetAddress ip:addresses)if(!RakApiWire.localAddress(ip)){
                    synchronized(lifecycle){localRejected=true;}trace.event(LAN_POLICY,DENIED);throw new UnknownHostException("Not a local address");
                }
                return addresses;
            })
            .eventListener(new okhttp3.EventListener(){
                @Override public void dnsStart(Call call,String domain){if(!numeric)trace.begin(DNS);}
                @Override public void dnsEnd(Call call,String domain,List<InetAddress> addresses){if(!numeric)trace.event(DNS,OK);}
                @Override public void connectStart(Call call,InetSocketAddress address,Proxy proxy){trace.begin(TCP);}
                @Override public void secureConnectStart(Call call){synchronized(lifecycle){if(closed){call.cancel();return;}tcpConnected=true;tlsStarted=true;}trace.event(TCP,OK);trace.begin(TLS);}
                @Override public void secureConnectEnd(Call call,Handshake handshake){trace.event(TLS,OK);}
                @Override public void connectEnd(Call call,InetSocketAddress address,Proxy proxy,Protocol protocol){synchronized(lifecycle){if(closed){call.cancel();return;}tcpConnected=true;}trace.event(TCP,OK);}
            });
        if(!external){
            X509TrustManager trust=new PinTrust(pin,trace);
            SSLContext tls=SSLContext.getInstance("TLSv1.3");
            tls.init(null,new TrustManager[]{trust},null);
            builder.sslSocketFactory(tls.getSocketFactory(),trust)
                .connectionSpecs(Collections.singletonList(new ConnectionSpec.Builder(ConnectionSpec.MODERN_TLS).tlsVersions(TlsVersion.TLS_1_3).build()));
            // The default OkHttp hostname verifier additionally checks the actual IP SAN.
        }else builder.connectionSpecs(Collections.singletonList(ConnectionSpec.MODERN_TLS));
        client=builder.build();
    }
    static RakApiTransport open(String origin,boolean external,String serverId,String spki)throws Exception{
        return open(null,origin,external,serverId,spki);
    }
    static RakApiTransport open(Context context,String origin,boolean external,String serverId,String spki)throws Exception{
        return open(origin,external,serverId,spki,new RakConnectionLog.Trace(context,external));
    }
    private static RakApiTransport open(String origin,boolean external,String serverId,String spki,RakConnectionLog.Trace trace)throws Exception{
        return open(origin,external,serverId,spki,trace,null);
    }
    private static RakApiTransport open(String origin,boolean external,String serverId,String spki,RakConnectionLog.Trace trace,RouteAttempt attempt)throws Exception{
        RakApiTransport t=null;
        try{
            t=new RakApiTransport(origin,external,serverId,spki,trace);
            if(attempt!=null)attempt.register(t);
            if(!external&&trace.localPermissionMissing()){
                trace.begin(LAN_PERMISSION);throw new ConnectFailure(Failure.NETWORK);
            }
            t.started=System.nanoTime();trace.begin(SESSION);
            JSONObject created=t.post("session",new JSONObject(),null,201,false);
            if(!(created.opt("api_version") instanceof Integer)||created.getInt("api_version")!=2||
               !(created.opt("expires_in") instanceof Integer)||created.getInt("expires_in")!=60||created.length()!=3)
                throw new ProtocolException("Invalid session response");
            String createdToken=RakApiWire.nonce(RakApiIdentity.string(created,"session"));
            synchronized(t.lifecycle){
                if(t.closed)throw new ConnectFailure(Failure.CLOSED);
                t.token=createdToken;
            }
            trace.event(SESSION,OK);trace.begin(SERVER_INFO);
            JSONObject info=t.exchange("server.info",null);
            if(!(info.opt("api_version") instanceof Integer)||info.getInt("api_version")!=2||
                !serverId.equals(info.opt("server_id")))throw new ProtocolException("Unexpected API or server identity");
            synchronized(t.lifecycle){if(t.closed)throw new ConnectFailure(Failure.CLOSED);t.verified=true;}
            trace.ok();return t;
        }catch(Exception e){
            Failure kind=e instanceof ConnectFailure?((ConnectFailure)e).kind:
                    t!=null&&!t.tcpConnected&&!t.tlsStarted&&!t.localRejected&&t.token==null&&preconnectNetwork(e)
                    ?Failure.NETWORK:Failure.SECURITY_OR_PROTOCOL;
            if(!external&&kind==Failure.NETWORK&&trace.localPermissionMissing()&&trace.stage()!=LAN_PERMISSION)
                trace.begin(LAN_PERMISSION);
            trace.fail(e);
            ConnectFailure safe=new ConnectFailure(kind);trace.attach(safe);if(t!=null)t.close(attempt!=null);throw safe;
        }
    }
    static RakApiTransport openPreferred(String local,String external,String serverId,String spki)throws Exception{
        return openPreferred(null,local,external,serverId,spki);
    }
    static RakApiTransport openPreferred(Context context,String local,String external,String serverId,String spki)throws Exception{
        if(local!=null&&!local.isEmpty()){
            RakConnectionLog.Trace trace=new RakConnectionLog.Trace(context,false);
            try{return open(local,false,serverId,spki,trace);}
            catch(ConnectFailure failure){
                if(failure.kind!=Failure.NETWORK||external==null||external.isEmpty()){
                    trace.event(FALLBACK,DENIED);throw failure;
                }
                trace.event(FALLBACK,NETWORK_FALLBACK);
            }
        }
        if(external==null||external.isEmpty()){
            RakConnectionLog.Trace trace=new RakConnectionLog.Trace(context,false);
            trace.begin(ADDRESS_REQUIRED);
            ConnectFailure failure=new ConnectFailure(Failure.SECURITY_OR_PROTOCOL);
            trace.fail(failure);trace.attach(failure);throw failure;
        }
        return open(context,external,true,serverId,spki);
    }
    // Only established pairings race. QR admission and explicit address edits retain their
    // stricter single-route validation. Both candidates are anonymous until one is selected.
    private static final class RouteAttempt implements Callable<RouteResult> {
        final String origin,serverId,spki;final boolean external;final RakConnectionLog.Trace trace;
        private RakApiTransport transport;private boolean abandoned,finished;
        RouteAttempt(Context context,String origin,boolean external,String serverId,String spki){
            this.origin=origin;this.external=external;this.serverId=serverId;this.spki=spki;
            trace=new RakConnectionLog.Trace(context,external);
        }
        synchronized void register(RakApiTransport t)throws ConnectFailure{
            if(abandoned){t.close(true);throw new ConnectFailure(Failure.CLOSED);}
            transport=t;
        }
        @Override public RouteResult call(){
            RakApiTransport channel=null;Exception failure=null;
            try{channel=open(origin,external,serverId,spki,trace,this);}
            catch(Exception e){failure=e;}
            synchronized(this){
                finished=true;
                if(abandoned&&channel!=null){channel.close(true);channel=null;failure=new ConnectFailure(Failure.CLOSED);}
                return new RouteResult(this,channel,failure);
            }
        }
        // Do not race past an in-progress TLS/server identity check or a known failure.
        // Lock with the socket event callbacks so a late TCP connection cannot claim this route.
        synchronized boolean abandonBeforeConnection(){
            if(finished||abandoned)return false;
            if(transport==null)return false; // Allow local address policy validation to finish first.
            synchronized(transport.lifecycle){
                if(transport.closed||transport.tcpConnected||transport.tlsStarted||transport.localRejected||
                        transport.token!=null||transport.verified)return false;
                abandoned=true;transport.close(true);return true;
            }
        }
        synchronized void abandonUnless(RakApiTransport winner){
            if(winner!=null&&transport==winner)return;
            abandoned=true;if(transport!=null)transport.close(true);
        }
    }
    private static final class RouteResult {
        final RouteAttempt attempt;final RakApiTransport channel;final Exception failure;
        RouteResult(RouteAttempt attempt,RakApiTransport channel,Exception failure){
            this.attempt=attempt;this.channel=channel;this.failure=failure;
        }
        boolean networkFailure(){return failure instanceof ConnectFailure&&((ConnectFailure)failure).kind==Failure.NETWORK;}
        RakApiTransport requireChannel()throws Exception{
            if(channel!=null)return channel;
            throw failure!=null?failure:new ConnectFailure(Failure.CLOSED);
        }
    }
    static RakApiTransport openRaced(Context context,String local,String external,String serverId,String spki)throws Exception{
        return openRaced(context,local,external,serverId,spki,null);
    }
    static RakApiTransport openRaced(Context context,String local,String external,String serverId,String spki,VehicleReadScope.Read read)throws Exception{
        if(local==null||local.isEmpty()||external==null||external.isEmpty()){
            boolean lan=local!=null&&!local.isEmpty(),wan=external!=null&&!external.isEmpty();
            if(read==null||(!lan&&!wan))return openPreferred(context,local,external,serverId,spki);
            RouteAttempt one=new RouteAttempt(context,lan?local:external,!lan,serverId,spki);
            if(!read.attach(()->one.abandonUnless(null)))throw new ConnectFailure(Failure.CLOSED);
            return one.call().requireChannel();
        }
        RouteAttempt lan=new RouteAttempt(context,local,false,serverId,spki);
        RouteAttempt wan=new RouteAttempt(context,external,true,serverId,spki);
        if(read!=null&&!read.attach(()->{lan.abandonUnless(null);wan.abandonUnless(null);}))throw new ConnectFailure(Failure.CLOSED);
        ExecutorService workers=Executors.newFixedThreadPool(2,r->{Thread t=new Thread(r,"rak-route-probe");t.setDaemon(true);return t;});
        CompletionService<RouteResult> results=new ExecutorCompletionService<>(workers);
        RakApiTransport winner=null;
        try{
            results.submit(lan);results.submit(wan);
            RouteResult first=results.take().get();
            if(first.attempt==lan){
                if(first.channel!=null){winner=first.channel;return winner;}
                if(!first.networkFailure()){lan.trace.event(FALLBACK,DENIED);return first.requireChannel();}
                lan.trace.event(FALLBACK,NETWORK_FALLBACK);
                winner=results.take().get().requireChannel();return winner;
            }
            // An external failure cannot prevent an otherwise valid local session.
            if(first.channel==null){
                RouteResult localResult=results.take().get();
                if(localResult.channel!=null){winner=localResult.channel;return winner;}
                if(!localResult.networkFailure()){lan.trace.event(FALLBACK,DENIED);return localResult.requireChannel();}
                lan.trace.event(FALLBACK,NETWORK_FALLBACK);return first.requireChannel();
            }
            // The WAN has passed HTTPS and server.info. Give a still-connecting LAN a short
            // preference window, but never treat certificate/API/identity refusal as offline.
            Future<RouteResult> preferred=results.poll(LOCAL_PRIORITY_MS,TimeUnit.MILLISECONDS);
            if(preferred==null&&lan.abandonBeforeConnection()){
                lan.trace.event(FALLBACK,RACE_FALLBACK);winner=first.channel;return winner;
            }
            RouteResult localResult=(preferred==null?results.take():preferred).get();
            if(localResult.channel!=null){winner=localResult.channel;return winner;}
            if(!localResult.networkFailure()){lan.trace.event(FALLBACK,DENIED);return localResult.requireChannel();}
            lan.trace.event(FALLBACK,NETWORK_FALLBACK);winner=first.channel;return winner;
        }catch(InterruptedException e){Thread.currentThread().interrupt();throw new ConnectFailure(Failure.CLOSED);}
        finally{
            lan.abandonUnless(winner);wan.abandonUnless(winner);
            workers.shutdownNow();
        }
    }
    private static boolean preconnectNetwork(Throwable cause){
        boolean network=false;
        for(Throwable item=cause;item!=null;item=item.getCause()){
            if(item instanceof SSLException||item instanceof ProtocolException||item instanceof CertificateException)return false;
            if(item instanceof UnknownHostException||item instanceof ConnectException||
                item instanceof NoRouteToHostException||item instanceof SocketTimeoutException)network=true;
            // A generic SocketException is not proof of network unavailability.
            // Only explicit route/connect errno may justify switching HTTPS origins.
            if(item instanceof android.system.ErrnoException){
                int errno=((android.system.ErrnoException)item).errno;
                if(errno==android.system.OsConstants.ENETUNREACH||errno==android.system.OsConstants.EHOSTUNREACH||
                   errno==android.system.OsConstants.ENETDOWN||errno==android.system.OsConstants.ECONNREFUSED||
                   errno==android.system.OsConstants.ETIMEDOUT)network=true;
            }
            if(item==item.getCause())break;
        }
        return network;
    }
    private JSONObject post(String op,JSONObject body,String session,int status,boolean cleanup)throws Exception{
        byte[] bytes=body.toString().getBytes(StandardCharsets.UTF_8);
        if(bytes.length<1||bytes.length>RakApiWire.MAX_REQUEST)throw new IllegalArgumentException("Request size");
        Request.Builder request=new Request.Builder().url(RakApiWire.endpoint(origin,external,op))
            .post(new RequestBody(){
                @Override public MediaType contentType(){return JSON;}
                @Override public long contentLength(){return bytes.length;}
                @Override public boolean isOneShot(){return true;}
                @Override public void writeTo(okio.BufferedSink sink)throws IOException{sink.write(bytes);}
            }).header("Accept","application/json")
            .header("Cache-Control","no-store").tag(AtomicBoolean.class,new AtomicBoolean());
        if(session!=null)request.header("X-RAK-Session",session);
        if(!cleanup)request.tag(RakConnectionLog.Stage.class,trace.stage());
        Call call=client.newCall(request.build());
        if(!cleanup)synchronized(lifecycle){
            if(closed)throw new ConnectFailure(Failure.CLOSED);
            activeCall=call;
        }
        else call.timeout().timeout(3,TimeUnit.SECONDS);
        RakConnectionLog.Stage stage=trace.stage();
        try(Response response=call.execute()){
            if(!cleanup){trace.begin(stage);trace.http(response.code());}
            if(response.code()!=status){
                if(response.code()==403&&session!=null)throw new Refused(true);
                throw new ConnectFailure(Failure.ENDPOINT);
            }
            ResponseBody payload=response.body();
            if(payload==null||payload.contentType()==null||!"application".equals(payload.contentType().type())||
               !"json".equals(payload.contentType().subtype()))throw new ProtocolException("Invalid response media type");
            if(payload.contentLength()>RakApiWire.MAX_RESPONSE)throw new ProtocolException("Response size");
            okio.BufferedSource source=payload.source();
            if(source.request((long)RakApiWire.MAX_RESPONSE+1))throw new ProtocolException("Response size");
            byte[] raw=source.readByteArray();RakApiWire.responseSize(raw.length);
            String json=StandardCharsets.UTF_8.newDecoder().onMalformedInput(CodingErrorAction.REPORT)
                .onUnmappableCharacter(CodingErrorAction.REPORT).decode(ByteBuffer.wrap(raw)).toString();
            org.json.JSONTokener parser=new org.json.JSONTokener(json);
            Object result=parser.nextValue();
            if(!(result instanceof JSONObject)||parser.nextClean()!=0)throw new ProtocolException("Invalid JSON response");
            return (JSONObject)result;
        }finally{
            if(!cleanup)synchronized(lifecycle){if(activeCall==call)activeCall=null;}
        }
    }
    synchronized JSONObject request(String operation,JSONObject fields)throws Exception{
        if(!verified)throw new ConnectFailure(Failure.SECURITY_OR_PROTOCOL);
        return exchange(operation,fields);
    }
    private JSONObject exchange(String op,JSONObject fields)throws Exception{
        if(closed||requestId>=RakApiWire.MAX_REQUESTS-1||
            System.nanoTime()-started>=TimeUnit.SECONDS.toNanos(850))throw new ConnectFailure(Failure.CLOSED);
        JSONObject request=new JSONObject();
        if(fields!=null)for(Iterator<String> it=fields.keys();it.hasNext();){
            String key=it.next();
            if("id".equals(key)||"op".equals(key))throw new IllegalArgumentException("Reserved request field");
            request.put(key,fields.get(key));
        }
        int id=++requestId;
        request.put("id",id).put("op",op);
        try{
            JSONObject response=post(op,request,token,200,false);
            if(!(response.opt("id") instanceof Integer)||response.getInt("id")!=id||
               !(response.opt("ok") instanceof Boolean)||response.length()!=3)throw new ProtocolException("Invalid response envelope");
            if(response.getBoolean("ok")){
                if(!(response.opt("result") instanceof JSONObject))throw new ProtocolException("Invalid response result");
                JSONObject result=response.getJSONObject("result");
                if("session.close".equals(op))token=null;
                return result;
            }
            Object error=response.opt("error");
            if(!"forbidden".equals(error)&&!"unavailable".equals(error))throw new ProtocolException("Invalid response error");
            throw new Refused("forbidden".equals(error));
        }catch(Refused e){trace.fail(e);trace.attach(e);throw e;}
        catch(Exception e){
            trace.fail(e);trace.attach(e);
            if(e instanceof ConnectFailure){close();throw e;}
            if(e instanceof SSLException||e instanceof ProtocolException||e instanceof org.json.JSONException){
                ConnectFailure safe=new ConnectFailure(Failure.SECURITY_OR_PROTOCOL);trace.attach(safe);close();throw safe;
            }
            IOException safe=new IOException("RAK HA request interrupted; outcome may be unknown");trace.attach(safe);close();throw safe;
        }
    }
    @Override public void close(){close(false);}
    // Read-only widget teardown releases the interaction slot immediately; use
    // the existing bounded best-effort session cleanup, never retry a command.
    void closeReadOnly(){close(true);}
    private void close(boolean async){
        final String session;final int id;final Call pending;
        synchronized(lifecycle){
            if(closed)return;
            closed=true;session=token;token=null;id=requestId+1;pending=activeCall;
            if(pending!=null)pending.cancel();
        }
        Runnable dispose=()->{
            try{
                if(session!=null&&id<=RakApiWire.MAX_REQUESTS)
                    post("session.close",new JSONObject().put("id",id).put("op","session.close"),session,200,true);
            }catch(Exception ignored){/* no retry, session expires on server */}
            finally{client.dispatcher().cancelAll();client.connectionPool().evictAll();client.dispatcher().executorService().shutdownNow();}
        };
        if(!async&&Looper.myLooper()!=Looper.getMainLooper()&&pending==null)dispose.run();
        else try{CLEANUP.execute(dispose);}catch(RejectedExecutionException ignored){client.dispatcher().cancelAll();client.connectionPool().evictAll();}
    }
    private static final class PinTrust implements X509TrustManager {
        final byte[] pin;final RakConnectionLog.Trace trace;
        PinTrust(byte[] pin,RakConnectionLog.Trace trace){this.pin=pin.clone();this.trace=trace;}
        @Override public X509Certificate[] getAcceptedIssuers(){return new X509Certificate[0];}
        @Override public void checkClientTrusted(X509Certificate[] chain,String authType)throws CertificateException{throw new CertificateException("Client certificate refused");}
        @Override public void checkServerTrusted(X509Certificate[] chain,String authType)throws CertificateException{
            trace.begin(SERVER_KEY);
            try{
                if(chain==null||chain.length!=1)throw new CertificateException("Invalid chain");
                X509Certificate cert=chain[0];
                if(!MessageDigest.isEqual(cert.getPublicKey().getEncoded(),pin)||
                   !cert.getIssuerX500Principal().equals(cert.getSubjectX500Principal())||cert.getBasicConstraints()!=-1)
                    throw new CertificateException("Invalid identity");
                cert.checkValidity();cert.verify(cert.getPublicKey());trace.ok();
            }catch(CertificateException e){throw e;}
            catch(Exception e){throw new CertificateException("Invalid identity");}
        }
    }
}
