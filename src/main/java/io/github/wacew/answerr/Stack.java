package io.github.wacew.answerr;

import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import java.util.function.Supplier;

final class Stack {

    static final long START = 1 << 12;
    static final long LOOP = 1 << 16;
    static final long MOST = 1 << 21;
    static final long GROWTH = 4;
    private static final long FRAME = 1 << 10;
    private static final long BASE = 1 << 20;

    private Stack() {}

    static <T> T supply(long levels, Supplier<T> task) {
        return run(levels, false, task);
    }

    static <T> T pool(long levels, Supplier<T> task) {
        return run(levels, true, task);
    }

    private static <T> T run(long levels, boolean shared, Supplier<T> task) {
        long needed = Math.min(Math.max(levels, 1), MOST);
        long actual = Math.max(needed, Thread.currentThread() instanceof Worker worker ? worker.free : 0);
        long larger = Math.min(MOST, Math.max(actual * GROWTH, START));
        try {
            return once(needed, shared, task);
        } catch (StackOverflowError overflow) {
            if (larger == actual) {
                throw overflow;
            }
            return fresh(larger, shared, task);
        }
    }

    private static <T> T once(long needed, boolean shared, Supplier<T> task) {
        if (!(Thread.currentThread() instanceof Worker worker) || worker.free < needed) {
            return fresh(needed, shared, task);
        }
        long free = worker.free;
        worker.free = shared ? free : free - needed;
        try {
            return task.get();
        } finally {
            worker.free = free;
        }
    }

    private static <T> T fresh(long levels, boolean shared, Supplier<T> task) {
        try {
            return CompletableFuture.supplyAsync(task, runnable -> {
                        Worker worker = new Worker(runnable, levels, shared ? levels : 0);
                        try {
                            worker.start();
                        } catch (OutOfMemoryError refused) {
                            throw new Unavailable(levels);
                        }
                    })
                    .join();
        } catch (CompletionException e) {
            if (e.getCause() instanceof RuntimeException runtime) {
                throw runtime;
            }
            if (e.getCause() instanceof Error error) {
                throw error;
            }
            throw e;
        }
    }

    private static final class Worker extends Thread {

        private long free;

        private Worker(Runnable task, long levels, long free) {
            super(null, task, "answerr", BASE + levels * FRAME);
            this.free = free;
            setDaemon(true);
        }
    }

    static final class Unavailable extends OutOfMemoryError {

        Unavailable(long levels) {
            super("the system cannot start a thread with a stack of " + levels + " levels");
        }
    }
}
