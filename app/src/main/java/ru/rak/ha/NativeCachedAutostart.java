package ru.rak.ha;

/** Original foreground observation, not a command, transport grant or state refresh. */
final class NativeCachedAutostart {
    final int action;
    private final long observed;
    private NativeCachedAutostart(int action,long observed){this.action=action;this.observed=observed;}
    static NativeCachedAutostart capture(int action,long at,long now,boolean advertised){
        return advertised&&(action==AutostartState.START||action==AutostartState.STOP)&&fresh(at,now)
            ?new NativeCachedAutostart(action,at):null;
    }
    /** Only complete projection omission, never an explicit blocked/unknown row. */
    NativeCachedAutostart keepAcrossEmpty(long now,boolean scopedActionStillAdvertised){
        return scopedActionStillAdvertised&&fresh(observed,now)?this:null;
    }
    boolean current(NativeCachedAutostart latest,long now){
        return latest!=null&&latest.action==action&&latest.observed>=observed
            &&fresh(observed,now)&&fresh(latest.observed,now);
    }
    private static boolean fresh(long at,long now){
        return at>0&&at<=now&&now-at<AutostartState.SAMPLE_MS;
    }
}
