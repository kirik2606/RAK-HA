package ru.rak.ha;

import android.content.Context;
import android.content.SharedPreferences;
import org.json.JSONObject;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.util.Arrays;

/**
 * Staged migration: pending approval and active pairing are independently encrypted.
 * The old HA token is never read here. It is removed only after new authentication
 * and atomic promotion; no previous active pairing is replaced on a failed attempt.
 */
final class RakApiProfiles {
    private static final SecureStorage.Kind ACTIVE = SecureStorage.Kind.RAK_PAIR;
    private static final SecureStorage.Kind PENDING = SecureStorage.Kind.RAK_PENDING;

    private RakApiProfiles() {}

    static boolean configured(SharedPreferences prefs) {
        return prefs.contains(ACTIVE.cipher) && prefs.contains(ACTIVE.iv);
    }

    static boolean awaitingApproval(SharedPreferences prefs) {
        return prefs.contains(PENDING.cipher) && prefs.contains(PENDING.iv);
    }

    static synchronized RakApiIdentity.Profile active(Context context) throws Exception { return read(context, ACTIVE); }
    static synchronized RakApiIdentity.Profile pending(Context context) throws Exception { return read(context, PENDING); }

    private static RakApiIdentity.Profile read(Context context, SecureStorage.Kind kind) throws Exception {
        byte[] raw = SecureStorage.read(context, kind);
        try {
            if (raw.length == 0) return null;
            return RakApiIdentity.Profile.parse(new JSONObject(new String(raw, StandardCharsets.UTF_8)));
        } finally { Arrays.fill(raw, (byte) 0); }
    }

    private static void stage(Context context, SharedPreferences.Editor editor, SecureStorage.Kind kind,
                              RakApiIdentity.Profile profile) throws Exception {
        SecureStorage.write(context, editor, kind, profile.json().toString().getBytes(StandardCharsets.UTF_8));
    }

    static synchronized void savePending(Context context, RakApiIdentity.Pending candidate) throws Exception {
        if (candidate == null) throw new IllegalArgumentException("Missing candidate");
        RakApiIdentity.Profile previous = read(context, PENDING);
        SharedPreferences.Editor editor = SecureStorage.prefs(context).edit();
        stage(context, editor, PENDING, candidate.profile);
        if (!editor.commit()) throw new GeneralSecurityException("Pending pairing was not saved");
        if (previous != null && !previous.alias.equals(candidate.profile.alias))
            removeKeyIfUnused(context, previous.alias);
        SecureStorage.cleanup(context);
    }

    /** Must be passed the newly authenticated pending session, not an old active session. */
    static synchronized void promote(Context context, RakApiIdentity.Profile candidate, RakApiSession authenticated) throws Exception {
        promote(context,candidate,authenticated,()->true);
    }
    static synchronized void promote(Context context, RakApiIdentity.Profile candidate, RakApiSession authenticated,java.util.function.BooleanSupplier valid) throws Exception {
        promote(context,candidate,authenticated,valid,false);
    }
    static synchronized void promote(Context context, RakApiIdentity.Profile candidate, RakApiSession authenticated,java.util.function.BooleanSupplier valid,boolean selectHa) throws Exception {
        RakApiIdentity.Profile currentPending = read(context, PENDING);
        if (candidate == null || !candidate.same(currentPending) || authenticated == null || !authenticated.matches(candidate))
            throw new GeneralSecurityException("Pending identity changed");
        // Verify a live authenticated response before touching any persistent settings.
        authenticated.capabilities();
        if(!valid.getAsBoolean())throw new GeneralSecurityException("Pairing cancelled");
        RakApiIdentity.Profile previous = read(context, ACTIVE);
        SharedPreferences.Editor editor = SecureStorage.prefs(context).edit();
        stage(context, editor, ACTIVE, candidate);
        editor.putString("ha_device", RakApiVehicle.device(candidate));
        if(selectHa)selectHa(SecureStorage.prefs(context),editor,candidate);
        else if (!OnlineSettings.direct(SecureStorage.prefs(context))) editor.putString("cloud_device", RakApiVehicle.device(candidate));
        editor.remove(PENDING.cipher).remove(PENDING.iv)
                .remove(SecureStorage.Kind.HA.cipher).remove(SecureStorage.Kind.HA.iv)
                .remove("cloud_wifi_names").remove("cloud_url").remove("cloud_backup_url").remove("cloud_http");
        if (!editor.commit()) throw new GeneralSecurityException("Pairing promotion not committed");
        SecureStorage.delete(context, PENDING);
        SecureStorage.delete(context, SecureStorage.Kind.HA);
        if (previous != null && !previous.alias.equals(candidate.alias)) removeKeyIfUnused(context, previous.alias);
        SecureStorage.cleanup(context);
    }

    /** Only after authenticated approval; retain the old direct credential and selected device. */
    private static void selectHa(SharedPreferences prefs,SharedPreferences.Editor ed,RakApiIdentity.Profile candidate){
        String old=OnlineSettings.source(prefs);
        if(OnlineSettings.direct(prefs))ed.putString(OnlineSettings.deviceKey(old),prefs.getString("cloud_device",""));
        ed.putString("online_source","ha").putString("ha_device",RakApiVehicle.device(candidate)).putString("cloud_device",RakApiVehicle.device(candidate));
    }
    static void activateSaved(Context context,java.util.function.BooleanSupplier valid)throws Exception{
        SharedPreferences prefs=SecureStorage.prefs(context);String token=VehicleProfiles.token(prefs),source=OnlineSettings.source(prefs);
        String cipher=prefs.getString(ACTIVE.cipher,""),iv=prefs.getString(ACTIVE.iv,"");
        if(!valid.getAsBoolean()||"ha".equals(OnlineSettings.source(prefs)))throw new GeneralSecurityException("Source changed");
        RakApiIdentity.Profile candidate=active(context);if(candidate==null)throw new GeneralSecurityException("No pairing");
        try(RakApiSession session=RakApiSession.connect(context,candidate)){session.capabilities();}
        synchronized(WidgetCommand.lock){synchronized(RakApiProfiles.class){
            if(!valid.getAsBoolean()||!VehicleProfiles.current(prefs,token)||!source.equals(OnlineSettings.source(prefs))||!cipher.equals(prefs.getString(ACTIVE.cipher,""))||!iv.equals(prefs.getString(ACTIVE.iv,""))||WidgetCommand.sending.get()||WidgetCommand.appCommand.get()||WidgetCommand.busy(context))throw new GeneralSecurityException("Source changed");
            SharedPreferences.Editor ed=prefs.edit();selectHa(prefs,ed,candidate);if(!ed.commit())throw new GeneralSecurityException("Source not saved");
        }}
    }

    /** A settings change is explicit, never a consequence of route selection. Run on a worker. */
    static synchronized RakApiIdentity.Profile editAddresses(Context context, String local, String external) throws Exception {
        return editAddresses(context,local,external,()->true);
    }
    static synchronized RakApiIdentity.Profile editAddresses(Context context, String local, String external,java.util.function.BooleanSupplier valid) throws Exception {
        RakApiIdentity.Profile old = read(context, ACTIVE);
        if (old == null) throw new GeneralSecurityException("No active pairing");
        RakApiIdentity.Profile candidate = old.withAddresses(local, external);
        Exception localFailure=null,externalFailure=null;
        if(!candidate.local.isEmpty()){
            if(!valid.getAsBoolean())throw new GeneralSecurityException("Address change cancelled");
            try{checkAddress(context,candidate,candidate.local,false);}catch(Exception e){localFailure=e;}
        }
        if(!candidate.external.isEmpty()){
            if(!valid.getAsBoolean())throw new GeneralSecurityException("Address change cancelled");
            try{checkAddress(context,candidate,candidate.external,true);}catch(Exception e){externalFailure=e;}
        }
        if(localFailure!=null||externalFailure!=null)
            throw new AddressFailure(localFailure,externalFailure,candidate.local.isEmpty(),candidate.external.isEmpty());
        if(!valid.getAsBoolean())throw new GeneralSecurityException("Address change cancelled");
        SharedPreferences.Editor editor = SecureStorage.prefs(context).edit();
        stage(context, editor, ACTIVE, candidate);
        if (!editor.commit()) throw new GeneralSecurityException("Address change not committed");
        SecureStorage.cleanup(context);
        return candidate;
    }

    // QR v2 is also an address discovery mechanism for a previously approved identity.
    // The invitation is not consumed and no new key is created when both identities match.
    static synchronized boolean updateFromInvitation(Context context,RakApiIdentity.Invitation invitation,
                                                      java.util.function.BooleanSupplier valid)throws Exception{
        RakApiIdentity.Profile old=read(context,ACTIVE);
        if(old==null||!old.serverId.equals(invitation.serverId))return false;
        try{
            if(!old.spki.equals(invitation.spki))throw new GeneralSecurityException("Server key changed");
            editAddresses(context,invitation.local,invitation.external,valid);
            return true;
        }finally{invitation.discard();}
    }
    static void checkAddress(Context context,RakApiIdentity.Profile profile,String origin,boolean external)throws Exception {
        if(profile==null||origin==null||origin.isEmpty())throw new IllegalArgumentException("Address missing");
        try(RakApiSession session=RakApiSession.connectAt(context,profile,origin,external)){session.capabilities();session.finish();}
    }
    static final class AddressFailure extends GeneralSecurityException {
        final String result;
        AddressFailure(Exception local,Exception external,boolean noLocal,boolean noExternal){
            super("Address validation failed",local!=null?local:external);
            result="Локальный: "+(noLocal?"не указан":local==null?"проверен":RakConnectionLog.explanation(local,"проверка не пройдена"))+
                "\nВнешний: "+(noExternal?"не указан":external==null?"проверен":RakConnectionLog.explanation(external,"проверка не пройдена"));
        }
    }

    static synchronized void cancelPending(Context context) throws Exception {
        RakApiIdentity.Profile old = read(context, PENDING);
        if (!SecureStorage.prefs(context).edit().remove(PENDING.cipher).remove(PENDING.iv).commit())
            throw new GeneralSecurityException("Pending pairing not removed");
        SecureStorage.delete(context, PENDING);
        if (old != null) removeKeyIfUnused(context, old.alias);
    }

    static synchronized void forgetActive(Context context) throws Exception {
        RakApiIdentity.Profile old = read(context, ACTIVE);
        SharedPreferences.Editor editor = SecureStorage.prefs(context).edit().remove(ACTIVE.cipher).remove(ACTIVE.iv).remove("ha_device");
        if (!OnlineSettings.direct(SecureStorage.prefs(context))) editor.remove("cloud_device");
        if (!editor.commit())
            throw new GeneralSecurityException("Active pairing not removed");
        SecureStorage.delete(context, ACTIVE);
        if (old != null) removeKeyIfUnused(context, old.alias);
        // Local removal cannot revoke the server-side client. HA administrator controls revocation.
    }

    static synchronized java.util.Set<String> profileAliases(Context context,String id) {
        java.util.Set<String> result=new java.util.HashSet<>();
        SharedPreferences p=SecureStorage.prefs(context);
        String prefix=id.equals(VehicleProfiles.active(p))?"":VehicleProfiles.prefix(id);
        for(SecureStorage.Kind kind:new SecureStorage.Kind[]{ACTIVE,PENDING}) {
            try {
                String cipher=p.getString(prefix+kind.cipher,""),iv=p.getString(prefix+kind.iv,"");
                if(cipher.isEmpty()||iv.isEmpty())continue;
                SecureStorage.policy(context,cipher);
                byte[] raw=SecureStorage.decrypt(kind,cipher,iv);
                try{result.add(RakApiIdentity.Profile.parse(new JSONObject(new String(raw,StandardCharsets.UTF_8))).alias);}
                finally{Arrays.fill(raw,(byte)0);}
            }catch(Exception ignored){/* Keep an unreadable key rather than guessing its alias. */}
        }
        return result;
    }
    static synchronized void removeUnusedAliases(Context context,java.util.Set<String> aliases) {
        for(String alias:aliases)removeKeyIfUnused(context,alias);
    }
    private static void removeKeyIfUnused(Context context, String alias) {
        try {
            RakApiIdentity.Profile active = read(context, ACTIVE), pending = read(context, PENDING);
            for(String pre:VehicleProfiles.credentialPrefixes(SecureStorage.prefs(context)))if(!pre.isEmpty())for(SecureStorage.Kind kind:new SecureStorage.Kind[]{ACTIVE,PENDING}){SharedPreferences p=SecureStorage.prefs(context);if(!p.contains(pre+kind.cipher)&&!p.contains(pre+kind.iv))continue;String cipher=p.getString(pre+kind.cipher,"");SecureStorage.policy(context,cipher);byte[] raw=SecureStorage.decrypt(kind,cipher,p.getString(pre+kind.iv,""));try{if(alias.equals(RakApiIdentity.Profile.parse(new JSONObject(new String(raw,StandardCharsets.UTF_8))).alias))return;}finally{Arrays.fill(raw,(byte)0);}}
            if ((active == null || !alias.equals(active.alias)) && (pending == null || !alias.equals(pending.alias)))
                RakApiIdentity.delete(alias);
        } catch (Exception ignored) {
            // If either credential cannot be checked, keep the key rather than destroy a working pairing.
        }
    }
}
