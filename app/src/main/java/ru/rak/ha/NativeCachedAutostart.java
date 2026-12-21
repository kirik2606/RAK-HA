package ru.rak.ha;

/** Scoped in-app confirmation choice; never a command, transport grant or vehicle measurement. */
final class NativeCachedAutostart {
    final int action;
    final boolean retained;
    final String proofGeneration;
    private final long observed;
    private final Object uninterruptedChoice;
    private NativeCachedAutostart(int action,long observed,Object uninterruptedChoice,boolean retained,String proofGeneration){
        this.action=action;this.observed=observed;this.uninterruptedChoice=uninterruptedChoice;this.retained=retained;
        this.proofGeneration=proofGeneration;
    }
    static NativeCachedAutostart capture(int action,long at,long now,boolean advertised){
        return advertised&&(action==AutostartState.START||action==AutostartState.STOP)&&fresh(at,now)
            ?new NativeCachedAutostart(action,at,new Object(),false,""):null;
    }
    /** Current gateway capability time is not a timestamp for any vehicle field. */
    static NativeCachedAutostart captureRetainedStart(long capabilityReadAt,String proofGeneration){
        return new NativeCachedAutostart(AutostartState.START,capabilityReadAt,new Object(),true,proofGeneration);
    }
    /** A matching later proof cannot revive a choice cleared by any intervening blocker. */
    NativeCachedAutostart continuing(NativeCachedAutostart prior,long now){
        return prior!=null&&prior.action==action&&prior.retained==retained&&proofGeneration.equals(prior.proofGeneration)&&observed>=prior.observed&&fresh(prior.observed,now)
            ?new NativeCachedAutostart(action,observed,prior.uninterruptedChoice,retained,proofGeneration):this;
    }
    /** Only complete projection omission, never an explicit blocked/unknown row. */
    NativeCachedAutostart keepAcrossEmpty(long now,boolean scopedActionStillAdvertised){
        return scopedActionStillAdvertised&&fresh(observed,now)?this:null;
    }
    boolean current(NativeCachedAutostart latest,long now){
        return latest!=null&&latest.uninterruptedChoice==uninterruptedChoice&&latest.action==action&&latest.observed>=observed
            &&fresh(observed,now)&&fresh(latest.observed,now);
    }
    private static boolean fresh(long at,long now){
        return at>0&&at<=now&&now-at<AutostartState.SAMPLE_MS;
    }
}
