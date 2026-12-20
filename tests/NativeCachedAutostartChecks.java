package ru.rak.ha;

/** No Android context, transport, or vehicle calls. */
public final class NativeCachedAutostartChecks {
    static final long NOW=1_800_000_000_000L;
    static void require(boolean good,String label){if(!good)throw new AssertionError(label);}
    static Object intent(int action,long observed,boolean advertised)throws Exception{
        try{return Class.forName("ru.rak.ha.NativeCachedAutostart").getDeclaredMethod("capture",int.class,long.class,long.class,boolean.class)
            .invoke(null,action,observed,NOW,advertised);}
        catch(ClassNotFoundException baseline){return null;}
    }
    static boolean current(Object prior,Object latest,long now)throws Exception{
        return prior!=null&&(Boolean)prior.getClass().getDeclaredMethod("current",prior.getClass(),long.class).invoke(prior,latest,now);
    }
    public static void main(String[] args)throws Exception{
        require(intent(2,NOW-119_999,false)==null,"old gateway missing action-specific native capability keeps its previous path");
        require(intent(1,NOW-1,true)==null,"a guard action never uses the native Start/Stop path");
        require(intent(2,NOW-120_000,true)==null&&intent(2,NOW+1,true)==null,"boundary and future original times fail closed");
        require(intent(2,NOW-1,true)!=null,"recent original Start evidence with explicit cached authority needs no new projection");
        Object start=intent(2,NOW-119_999,true), refreshed=intent(2,NOW-50,true), stop=intent(3,NOW-10,true);
        Object continuation=refreshed.getClass().getDeclaredMethod("continuing",refreshed.getClass(),long.class).invoke(refreshed,start,NOW);
        require(current(start,continuation,NOW),"new compatible cached observation may preserve the uninterrupted original choice");
        require(!current(start,continuation,NOW+1),"new cache cannot keep an expired user-confirmed original alive");
        require(!current(start,null,NOW),"revoked, disconnected, foreign, or unknown scope cannot send");
        require(!current(start,intent(2,NOW-2,true),NOW),"a fresh same-label observation after invalidation must not resurrect the earlier confirmed intent");
        require(!current(start,stop,NOW),"newer Stop is a contradiction, never a substituted action");
        require(stop!=null&&current(stop,stop,NOW),"fresh native Stop uses its own exact action");
        java.lang.reflect.Method closeIfEmpty=stop.getClass().getDeclaredMethod("keepAcrossEmpty",long.class,boolean.class);
        Object empty=closeIfEmpty.invoke(stop,NOW+1,true);
        require(empty==stop&&current(stop,empty,NOW+1),"completely blank projection and exact current permission retain original Stop");
        require(closeIfEmpty.invoke(stop,NOW+1,false)==null,"permission loss is not a blank projection");
        require(closeIfEmpty.invoke(stop,NOW+120_000,true)==null,"blank projection does not re-date the proof");
        System.out.println("NATIVE_CACHED_AUTOSTART_PROOF_OK");
    }
}
