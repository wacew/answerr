package io.github.wacew.answerr;

import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import java.util.function.Supplier;

final class Stack {

    static final long START = 1 << 12;
    static final long LOOP = 1 << 16;
    static final long MOST = 1 << 21;
    private static final long FRAME = 1 << 10;
    private static final long BASE = 1 << 20;
    private static final ThreadLocal<Long> FREE = ThreadLocal.withInitial(() -> 0L);

    private Stack() {}

    static <T> T supply(long levels, Supplier<T> task) {
        return run(levels, false, task);
    }

    static <T> T pool(long levels, Supplier<T> task) {
        return run(levels, true, task);
    }

    private static <T> T run(long levels, boolean shared, Supplier<T> task) {
        long needed = Math.min(Math.max(levels, 1), MOST);
        long actual = Math.max(needed, FREE.get());
        long larger = Math.min(MOST, Math.max(actual * 16, START));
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
        long free = FREE.get();
        if (free < needed) {
            return fresh(needed, shared, task);
        }
        FREE.set(shared ? free : free - needed);
        try {
            return task.get();
        } finally {
            FREE.set(free);
        }
    }

    private static <T> T fresh(long levels, boolean shared, Supplier<T> task) {
        try {
            return CompletableFuture.supplyAsync(
                            () -> {
                                FREE.set(shared ? levels : 0L);
                                return task.get();
                            },
                            runnable -> {
                                Thread thread = new Thread(null, runnable, "answerr", BASE + levels * FRAME);
                                thread.setDaemon(true);
                                try {
                                    thread.start();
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

    static final class Unavailable extends OutOfMemoryError {

        Unavailable(long levels) {
            super("cannot start a thread with a stack of " + levels + " levels");
        }
    }
}
