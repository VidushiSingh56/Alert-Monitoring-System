package com.alerting.simulator;

import java.util.concurrent.atomic.AtomicLong;
import java.util.concurrent.atomic.AtomicLongArray;

/**
 * Lock-free counters and a fixed-bucket latency histogram (1ms buckets up to
 * MAX_MS). Cheap enough to update on every request from many threads.
 */
public class Metrics {

    private static final int MAX_MS = 3000;

    private final AtomicLong sent = new AtomicLong();
    private final AtomicLong ok = new AtomicLong();
    private final AtomicLong failed = new AtomicLong();
    private final AtomicLong retries = new AtomicLong();
    private final AtomicLongArray latency = new AtomicLongArray(MAX_MS + 1);

    public void incSent() { sent.incrementAndGet(); }
    public void incRetry() { retries.incrementAndGet(); }
    public void recordFail() { failed.incrementAndGet(); }

    public void recordOk(long ms) {
        ok.incrementAndGet();
        if (ms < 0) ms = 0;
        if (ms > MAX_MS) ms = MAX_MS;
        latency.incrementAndGet((int) ms);
    }

    public long sent() { return sent.get(); }
    public long ok() { return ok.get(); }
    public long failed() { return failed.get(); }
    public long retries() { return retries.get(); }

    /** Approximate latency percentile in milliseconds (e.g. 95.0 for p95). */
    public long percentile(double p) {
        long total = 0;
        for (int i = 0; i <= MAX_MS; i++) total += latency.get(i);
        if (total == 0) return 0;
        long target = (long) Math.ceil(p / 100.0 * total);
        long cum = 0;
        for (int i = 0; i <= MAX_MS; i++) {
            cum += latency.get(i);
            if (cum >= target) return i;
        }
        return MAX_MS;
    }
}
