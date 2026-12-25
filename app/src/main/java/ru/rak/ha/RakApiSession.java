package ru.rak.ha;

import android.content.Context;
import org.json.JSONObject;
import java.io.IOException;
import java.security.GeneralSecurityException;
import java.time.Instant;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashSet;
import java.util.Set;
import java.util.concurrent.TimeUnit;

/** Authenticated HTTPS session. A new connection always proves the existing device key. */
final class RakApiSession implements AutoCloseable {
    private static final Set<String> ACTIONS = Collections.unmodifiableSet(new HashSet<>(Arrays.asList(
            "guard_on", "guard_off", "start", "stop")));


    private final RakApiTransport transport;
    private final RakApiIdentity.Profile profile;
    private final boolean readOnlyCleanup;
    private Offer currentOffer;
    private volatile boolean closed;

    private RakApiSession(RakApiTransport transport, RakApiIdentity.Profile profile,boolean readOnlyCleanup) {
        this.transport = transport;
        this.profile = profile;
        this.readOnlyCleanup = readOnlyCleanup;
    }

    static RakApiSession connect(Context context, RakApiIdentity.Profile profile) throws Exception {
        return connect(context,profile,null);
    }

    static RakApiSession connect(Context context,RakApiIdentity.Profile profile,VehicleReadScope.Read read)throws Exception {
        return connect(context,profile,read,false);
    }
    static RakApiSession connectReadOnly(Context context,RakApiIdentity.Profile profile,VehicleReadScope.Read read)throws Exception {
        return connect(context,profile,read,true);
    }
    private static RakApiSession connect(Context context,RakApiIdentity.Profile profile,VehicleReadScope.Read read,boolean readOnlyCleanup)throws Exception {
        RakApiTransport channel = RakApiTransport.openRaced(context,profile.local, profile.external, profile.serverId, profile.spki,read);
        if(read!=null&&!read.attach(readOnlyCleanup?channel::closeReadOnly:channel::close))throw new java.io.IOException("Vehicle read cancelled");
        return authenticate(context, profile, channel,readOnlyCleanup);
    }

    static RakApiSession connectAt(Context context, RakApiIdentity.Profile profile, String origin, boolean external) throws Exception {
        return authenticate(context, profile, RakApiTransport.open(context,origin, external, profile.serverId, profile.spki),false);
    }

    private static RakApiSession authenticate(Context context, RakApiIdentity.Profile profile, RakApiTransport channel,boolean readOnlyCleanup) throws Exception {
        try {
            channel.trace.begin(RakConnectionLog.Stage.AUTH_CHALLENGE);
            JSONObject challenge = channel.request("auth.challenge", new JSONObject().put("client_id", profile.clientId));
            if (!profile.serverId.equals(challenge.opt("server_id")) || !profile.clientId.equals(challenge.opt("client_id")))
                throw new GeneralSecurityException("Authentication identity mismatch");
            String connection = RakApiWire.nonce(RakApiIdentity.string(challenge, "connection_id"));
            String nonce = RakApiWire.nonce(RakApiIdentity.string(challenge, "nonce"));
            channel.trace.ok();channel.trace.begin(RakConnectionLog.Stage.AUTH_PROVE);
            String proof = RakApiIdentity.sign(context, profile.alias, RakApiWire.transcript(RakApiWire.AUTH_TRANSCRIPT,
                    profile.serverId, profile.clientId, connection, nonce));
            JSONObject result = channel.request("auth.prove", new JSONObject().put("signature", proof));
            if (!Boolean.TRUE.equals(result.opt("authenticated"))||!(result.opt("expires_in") instanceof Integer)||result.getInt("expires_in")!=900) throw new GeneralSecurityException("Authentication refused");
            channel.trace.ok();return new RakApiSession(channel, profile,readOnlyCleanup);
        } catch (Exception failure) {
            channel.trace.fail(failure);channel.trace.attach(failure);if(readOnlyCleanup)channel.closeReadOnly();else channel.close();
            throw failure; // No fallback on auth failure, including pending approval/revocation.
        }
    }

    boolean openForRead(){return !closed;}
    boolean external() { return transport.external; }
    void telemetryDiagnostic(JSONObject summary){transport.trace.telemetry(summary);}
    void finish() { try { call("session.close",null); } catch (Exception ignored) {} finally { close(); } }

    boolean matches(RakApiIdentity.Profile profile) { return this.profile.same(profile); }

    private synchronized JSONObject call(String op, JSONObject data) throws Exception {
        if (closed) throw new IOException("RAK HA session closed");
        if(!"capabilities".equals(op))transport.trace.begin(RakConnectionLog.Stage.HTTP);
        try { return transport.request(op, data); }
        catch (RakApiTransport.Refused refusal) {
            if (refusal.forbidden) close(); // Permissions may have changed; never continue stale authorization.
            throw refusal;
        } catch (Exception failure) {
            close();
            throw failure;
        }
    }

    JSONObject capabilities() throws Exception { transport.trace.begin(RakConnectionLog.Stage.CAPABILITIES);try{JSONObject result=call("capabilities",null);transport.trace.ok();return result;}catch(Exception e){transport.trace.fail(e);transport.trace.attach(e);throw e;} }
    JSONObject state() throws Exception { return call("vehicle.state", null); }
    JSONObject stateExtended() throws Exception { return call("vehicle.state_extended", null); }
    HaVehicleRefresh.Status refreshVehicle() throws Exception {
        JSONObject result=call("vehicle.refresh",null);
        Object value=result.opt("status");
        HaVehicleRefresh.Status status=value instanceof String?HaVehicleRefresh.status((String)value):null;
        if(result.length()!=1||status==null)throw new IOException("Invalid vehicle refresh result");
        return status;
    }
    JSONObject location() throws Exception { return call("vehicle.location", null); }
    JSONObject history(String field, Instant start, Instant end) throws Exception {
        if (!RakApiVehicle.knownField(field) || start == null || end == null || !start.isBefore(end)
                || java.time.Duration.between(start, end).compareTo(java.time.Duration.ofDays(31)) > 0)
            throw new IllegalArgumentException("Invalid history range");
        return call("vehicle.history", new JSONObject().put("field", field).put("start", start.toString()).put("end", end.toString()));
    }
    JSONObject subscribe(String scope) throws Exception {
        if (!"state".equals(scope) && !"location".equals(scope)) throw new IllegalArgumentException("Invalid event scope");
        return call("vehicle.subscribe", new JSONObject().put("scope", scope));
    }
    JSONObject events() throws Exception { return call("vehicle.events", null); }
    JSONObject unsubscribe() throws Exception { return call("vehicle.unsubscribe", null); }

    JSONObject commandCheck(String action) throws Exception {
        return call("command.check", new JSONObject().put("action", action(action)));
    }

    static final class Offer {
        final String action;
        private final String id;
        private final long deadline;
        private Offer(String action, String id, long deadline) {
            this.action = action; this.id = id; this.deadline = deadline;
        }
    }

    /** Caller must perform explicit UI confirmation, existing PIN/biometric gate and command exclusion. */
    synchronized Offer prepareConfirmedCommand(String action, boolean confirmed) throws Exception {
        return prepareConfirmedCommand(action,confirmed,false);
    }

    private static final String NATIVE_CACHED_BASIS="native_cached_autostart_v1";

    synchronized Offer prepareConfirmedCommand(String action, boolean confirmed, boolean nativeCached) throws Exception {
        return prepareConfirmedCommand(action,confirmed,nativeCached?NATIVE_CACHED_BASIS:null,null);
    }
    synchronized Offer prepareConfirmedManualTecelStart(String action,boolean confirmed,String generation)throws Exception{
        if(!"start".equals(action))throw new IllegalArgumentException("Invalid manual Tecel action");
        return prepareConfirmedCommand(action,confirmed,RakApiVehicle.MANUAL_TECEL_START_BASIS,RakApiWire.uuid(generation));
    }
    synchronized Offer prepareConfirmedRetainedStart(String action,boolean confirmed,String proofGeneration)throws Exception{
        if(!"start".equals(action))throw new IllegalArgumentException("Invalid retained action");
        return prepareConfirmedCommand(action,confirmed,RakApiVehicle.RETAINED_START_BASIS,RakApiWire.uuid(proofGeneration));
    }
    private Offer prepareConfirmedCommand(String action,boolean confirmed,String basis,String proofGeneration)throws Exception{
        requireConfirmation(confirmed);
        action(action);
        currentOffer = null;
        if(basis!=null&&!"start".equals(action)&&!"stop".equals(action))
            throw new IllegalArgumentException("Invalid native cached action");
        long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(30);
        JSONObject request=new JSONObject().put("action",action);
        if(basis!=null)request.put("authorization_basis",basis);
        if(proofGeneration!=null)request.put("proof_generation",proofGeneration);
        JSONObject result = call("command.prepare", request);
        if ((basis!=null&&!basis.equals(result.opt("authorization_basis")))
                 || (proofGeneration!=null&&!proofGeneration.equals(result.opt("proof_generation")))
                || !action.equals(result.opt("action")) || !(result.opt("expires_in") instanceof Integer)
                || result.getInt("expires_in") != 30) {
            close();
            throw new GeneralSecurityException("Invalid command offer");
        }
        String id = RakApiWire.uuid(RakApiIdentity.string(result, "offer_id"));
        currentOffer = new Offer(action, id, deadline);
        return currentOffer;
    }

    /**
     * Consume before any network IO. A lost response is uncertain, not failure to send.
     * Never reconstruct this offer on reconnect. sent means HA accepted its call, not physical completion.
     */
    synchronized JSONObject executeConfirmedCommand(Offer offer, boolean confirmed) throws Exception {
        requireConfirmation(confirmed);
        if (offer == null || currentOffer != offer || System.nanoTime() >= offer.deadline)
            throw new IllegalStateException("Command offer absent or expired");
        currentOffer = null;
        return call("command.execute", new JSONObject().put("offer_id", offer.id).put("confirm", true));
    }

    JSONObject commandStatus(String action, String attemptId) throws Exception {
        return call("command.status", new JSONObject().put("action", action(action)).put("attempt_id", RakApiWire.uuid(attemptId)));
    }

    RakScenarioSchema scenarioSchema() throws Exception { return new RakScenarioSchema(call("scenario.schema", null)); }
    JSONObject scenarioDynamic(String id) throws Exception {
        return call("scenario.get_dynamic", new JSONObject().put("scenario_id", RakApiWire.uuid(id)));
    }
    JSONObject createDynamic(JSONObject spec, RakScenarioSchema schema, boolean confirmed) throws Exception {
        requireConfirmation(confirmed);schema.validate(spec,true);
        return call("scenario.create_dynamic",new JSONObject().put("spec",spec));
    }
    JSONObject copyDynamic(String id,String name,RakScenarioSchema schema,boolean confirmed) throws Exception {
        requireConfirmation(confirmed);schema.validateValue(schema.name,name,new JSONObject(),true);
        return call("scenario.copy_dynamic",new JSONObject().put("scenario_id",RakApiWire.uuid(id)).put("name",name));
    }
    JSONObject enableDynamic(String id,boolean confirmed) throws Exception {
        requireConfirmation(confirmed);
        return call("scenario.enable_dynamic",new JSONObject().put("scenario_id",RakApiWire.uuid(id)));
    }
    JSONObject scenarios() throws Exception { return call("scenario.list", null); }
    JSONObject scenarioResults(String before) throws Exception {
        if (before == null) throw new IllegalArgumentException("Invalid scenario cursor");
        return call("scenario.results", new JSONObject().put("before", before.isEmpty() ? "" : RakApiWire.uuid(before)));
    }

    // Only explicit user intent may invoke these methods; no retry or queue lives here.
    JSONObject deleteScenario(String id, boolean confirmed) throws Exception {
        requireConfirmation(confirmed);
        return call("scenario.delete", new JSONObject().put("scenario_id", RakApiWire.uuid(id)).put("confirm", true));
    }
    JSONObject disableScenario(String id, boolean confirmed) throws Exception {
        requireConfirmation(confirmed);
        return call("scenario.disable", new JSONObject().put("scenario_id", RakApiWire.uuid(id)));
    }

    private static String action(String action) {
        if (!ACTIONS.contains(action) && !RakApiVehicle.extraAction(action)) throw new IllegalArgumentException("Unsupported vehicle action");
        return action;
    }
    private static void requireConfirmation(boolean confirmed) {
        if (!confirmed) throw new IllegalArgumentException("Explicit confirmation required");
    }

    @Override public void close() {
        // Cancel immediately, including when a worker is blocked in a read.
        closed = true;
        if(readOnlyCleanup)transport.closeReadOnly();else transport.close();
    }
}
