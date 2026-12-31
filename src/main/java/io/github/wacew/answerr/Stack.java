package io.github.wacew.answerr;

import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import java.util.function.Supplier;
import org.checkerframework.checker.nullness.qual.Nullable;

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

    static <T> T pool(Demands demands, Supplier<T> task) {
        return pool(levels(demands), task);
    }

    static <T> CompletableFuture<T> once(Demands demands, Supplier<T> task) {
        long needed = levels(demands);
        Worker worker = available(needed);
        if (worker == null) {
            return start(needed, false, task);
        }
        try {
            return CompletableFuture.completedFuture(worker.supply(needed, task));
        } catch (RuntimeException | Error failure) {
            return CompletableFuture.failedFuture(failure);
        }
    }

    private static long levels(Demands demands) {
        return Math.min(MOST, Math.max(demands.tokens() + 1, demands.depth()));
    }

    private static <T> T run(long levels, boolean shared, Supplier<T> task) {
        long needed = Math.min(levels, MOST);
        Worker worker = available(needed);
        try {
            return worker == null ? join(start(needed, shared, task)) : worker.supply(shared ? 0 : needed, task);
        } catch (StackOverflowError overflow) {
            long actual = worker == null ? needed : worker.free;
            long larger = Math.min(MOST, Math.max(actual * GROWTH, START));
            if (larger == actual) {
                throw overflow;
            }
            return join(start(larger, shared, task));
        }
    }

    private static @Nullable Worker available(long needed) {
        return Thread.currentThread() instanceof Worker worker && worker.free >= needed ? worker : null;
    }

    static <T> CompletableFuture<T> start(long levels, Supplier<T> task) {
        return start(levels, true, task);
    }

    private static <T> CompletableFuture<T> start(long levels, boolean shared, Supplier<T> task) {
        return CompletableFuture.supplyAsync(task, runnable -> {
            Worker worker = new Worker(runnable, levels, shared ? levels : 0);
            try {
                worker.start();
            } catch (OutOfMemoryError refused) {
                throw new Unavailable(levels);
            }
        });
    }

    static <T> T join(CompletableFuture<T> future) {
        try {
            return future.join();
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

        private <T> T supply(long levels, Supplier<T> task) {
            free -= levels;
            try {
                return task.get();
            } finally {
                free += levels;
            }
        }
    }

    static final class Unavailable extends OutOfMemoryError {

        private final long levels;

        Unavailable(long levels) {
            this.levels = levels;
        }

        @Override
        public String getMessage() {
            return "the system cannot start a thread with a stack for depth " + levels;
        }
    }
}
