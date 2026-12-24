package com.google.common.util.concurrent;
public interface ListenableFuture<T>{boolean cancel(boolean b);boolean isDone();T get();}
