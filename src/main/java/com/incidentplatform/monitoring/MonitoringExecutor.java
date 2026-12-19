package com.incidentplatform.monitoring;

import java.time.Duration;
import java.util.concurrent.Executor;
import java.util.concurrent.SynchronousQueue;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;

final class MonitoringExecutor implements Executor, AutoCloseable {
    private final ThreadPoolExecutor workers;
    private final Duration shutdownGrace;

    MonitoringExecutor(int capacity, Duration shutdownGrace) {
        this.shutdownGrace = shutdownGrace;
        workers = new ThreadPoolExecutor(capacity, capacity, 0, TimeUnit.MILLISECONDS,
                new SynchronousQueue<>(), Thread.ofPlatform().name("health-worker-", 0).daemon().factory());
    }

    @Override
    public void execute(Runnable command) {
        workers.execute(command);
    }

    int activeCount() {
        return workers.getActiveCount();
    }

    @Override
    public void close() {
        workers.shutdown();
        try {
            if (!workers.awaitTermination(shutdownGrace.toNanos(), TimeUnit.NANOSECONDS)) {
                workers.shutdownNow();
            }
        } catch (InterruptedException ex) {
            workers.shutdownNow();
            Thread.currentThread().interrupt();
        }
    }
}
