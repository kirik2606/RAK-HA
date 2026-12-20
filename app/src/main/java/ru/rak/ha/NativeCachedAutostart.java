package ru.rak.ha;

/** Original foreground observation, not a command, transport grant or state refresh. */
final class NativeCachedAutostart {
    final int action;
    private final long observed;
    private final Object uninterruptedChoice;
    private NativeCachedAutostart(int action,long observed,Object uninterruptedChoice){
        this.action=action;this.observed=observed;this.uninterruptedChoice=uninterruptedChoice;
    }
    static NativeCachedAutostart capture(int action,long at,long now,boolean advertised){
        return advertised&&(action==AutostartState.START||action==AutostartState.STOP)&&fresh(at,now)
            ?new NativeCachedAutostart(action,at,new Object()):null;
    }
    /** A later matching observation cannot revive a choice cleared by any intervening blocker. */
    NativeCachedAutostart continuing(NativeCachedAutostart prior,long now){
        return prior!=null&&prior.action==action&&observed>=prior.observed&&fresh(prior.observed,now)
            ?new NativeCachedAutostart(action,observed,prior.uninterruptedChoice):this;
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
