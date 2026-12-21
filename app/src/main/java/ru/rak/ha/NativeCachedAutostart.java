package ru.rak.ha;

/** Scoped in-app confirmation choice; never a command, transport grant or vehicle measurement. */
final class NativeCachedAutostart {
    final int action;
    final boolean retained,manualTecelStart;
    final String proofGeneration;
    private final long observed;
    private final Object uninterruptedChoice;
    private NativeCachedAutostart(int action,long observed,Object uninterruptedChoice,boolean retained,boolean manualTecelStart,String proofGeneration){
        this.action=action;this.observed=observed;this.uninterruptedChoice=uninterruptedChoice;this.retained=retained;this.manualTecelStart=manualTecelStart;
        this.proofGeneration=proofGeneration;
    }
    static NativeCachedAutostart capture(int action,long at,long now,boolean advertised){
        return advertised&&(action==AutostartState.START||action==AutostartState.STOP)&&fresh(at,now)
            ?new NativeCachedAutostart(action,at,new Object(),false,false,""):null;
    }
    /** Current gateway capability time is not a timestamp for any vehicle field. */
    static NativeCachedAutostart captureRetainedStart(long capabilityReadAt,String proofGeneration){
        return new NativeCachedAutostart(AutostartState.START,capabilityReadAt,new Object(),true,false,proofGeneration);
    }
    /** The UUID names one authenticated command capability, not a phase, a reading, or an execution receipt. */
    static NativeCachedAutostart captureManualTecelStart(long capabilityReadAt,String generation){
        return capabilityReadAt>0&&generation!=null&&generation.matches("[0-9a-f]{8}(-[0-9a-f]{4}){3}-[0-9a-f]{12}")
            ?new NativeCachedAutostart(AutostartState.START,capabilityReadAt,new Object(),false,true,generation):null;
    }
    private boolean validAt(long now){return manualTecelStart?observed>0&&observed<=now:fresh(observed,now);}
    /** A matching later proof cannot revive a choice cleared by any intervening blocker. */
    NativeCachedAutostart continuing(NativeCachedAutostart prior,long now){
        return prior!=null&&prior.action==action&&prior.retained==retained&&prior.manualTecelStart==manualTecelStart&&proofGeneration.equals(prior.proofGeneration)&&observed>=prior.observed&&prior.validAt(now)
            ?new NativeCachedAutostart(action,observed,prior.uninterruptedChoice,retained,manualTecelStart,proofGeneration):this;
    }
    /** Only complete projection omission, never an explicit blocked/unknown row. */
    NativeCachedAutostart keepAcrossEmpty(long now,boolean scopedActionStillAdvertised){
        return !manualTecelStart&&scopedActionStillAdvertised&&fresh(observed,now)?this:null;
    }
    boolean current(NativeCachedAutostart latest,long now){
        return latest!=null&&latest.uninterruptedChoice==uninterruptedChoice&&latest.action==action&&latest.observed>=observed
            &&validAt(now)&&latest.validAt(now);
    }
    private static boolean fresh(long at,long now){
        return at>0&&at<=now&&now-at<AutostartState.SAMPLE_MS;
    }
}
