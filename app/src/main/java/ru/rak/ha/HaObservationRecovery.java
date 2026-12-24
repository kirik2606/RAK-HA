package ru.rak.ha;

import java.util.function.BooleanSupplier;

/** One in-memory read-only result observation. Holds no transport, execute token or retry path. */
final class HaObservationRecovery<T> {
    private T value;
    private String device;
    private BooleanSupplier sameBinding;
    private long deadline;
    private int generation=-1;

    void hold(T observation,String selected,BooleanSupplier binding,long expires,long now){
        if(observation==null||binding==null||!binding.getAsBoolean()||now>=expires)return;
        value=observation;device=selected;sameBinding=binding;deadline=expires;generation=-1;
    }
    T available(String selected,boolean permitted,long now){
        if(value!=null&&(!permitted||!device.equals(selected)||!sameBinding.getAsBoolean()||now>=deadline))clear();
        return value;
    }
    long readFor(int currentGeneration,long now){
        if(value==null||generation==currentGeneration||now>=deadline)return 0;
        generation=currentGeneration;return deadline-now;
    }
    void clear(){value=null;device=null;sameBinding=null;generation=-1;deadline=0;}
}
