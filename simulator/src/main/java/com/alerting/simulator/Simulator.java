package com.alerting.simulator;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.ThreadLocalRandom;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.locks.LockSupport;

/**
 * Standalone upstream-microservice mimic. Generates business events at a
 * configurable rate across N threads and POSTs them to the Alert Monitor's
 * /events endpoint over real HTTP, with retry + backoff and latency metrics.
 *
 * Run: ./gradlew :simulator:run --args="--rate 500 --threads 20 --declineRate 70"
 */
public class Simulator {

    public static void main(String[] args) throws Exception {
        Map<String, String> opt = parse(args);
        String url = opt.getOrDefault("url", "http://localhost:7070");
        double rate = Double.parseDouble(opt.getOrDefault("rate", "100"));
        int threads = Integer.parseInt(opt.getOrDefault("threads", "4"));
        long durationSec = Long.parseLong(opt.getOrDefault("duration", "0"));
        double declineRate = Double.parseDouble(opt.getOrDefault("declineRate", "100"));
        double duplicateRate = Double.parseDouble(opt.getOrDefault("duplicateRate", "0"));
        int maxRetries = Integer.parseInt(opt.getOrDefault("retries", "3"));
        long backoffMs = Long.parseLong(opt.getOrDefault("backoffMs", "100"));
        String scenario = opt.getOrDefault("scenario", "payment-gateway-failure");
        String service = opt.getOrDefault("service", "payment-service");
        String endpoint = url + "/events";

        banner(scenario, rate, declineRate, threads, durationSec, endpoint, duplicateRate);

        Metrics metrics = new Metrics();
        HttpClient client = HttpClient.newBuilder()
                .version(HttpClient.Version.HTTP_1_1)
                .connectTimeout(Duration.ofSeconds(5))
                .build();

        AtomicBoolean running = new AtomicBoolean(true);
        long deadline = durationSec > 0
                ? System.nanoTime() + durationSec * 1_000_000_000L
                : Long.MAX_VALUE;

        double ratePerThread = rate / threads;
        long intervalNanos = ratePerThread > 0 ? (long) (1_000_000_000L / ratePerThread) : 0;

        ExecutorService pool = Executors.newFixedThreadPool(threads);
        for (int t = 0; t < threads; t++) {
            pool.submit(() -> {
                long next = System.nanoTime();
                while (running.get() && System.nanoTime() < deadline) {
                    boolean decline = ThreadLocalRandom.current().nextDouble(100) < declineRate;
                    String eventId = UUID.randomUUID().toString();
                    String eventType = decline ? "PAYMENT_DECLINED" : "PAYMENT_APPROVED";
                    String reason = decline ? "BANK_TIMEOUT" : "OK";
                    String body = "{\"service\":\"" + service + "\",\"eventType\":\"" + eventType + "\",\"reason\":\"" + reason + "\",\"eventId\":\"" + eventId + "\"}";
                    send(client, endpoint, body, metrics, maxRetries, backoffMs);
                    if (ThreadLocalRandom.current().nextDouble(100) < duplicateRate) {
                        send(client, endpoint, body, metrics, maxRetries, backoffMs);
                    }
                    if (intervalNanos > 0) {
                        next += intervalNanos;
                        long sleep = next - System.nanoTime();
                        if (sleep > 0) LockSupport.parkNanos(sleep);
                        else next = System.nanoTime();
                    }
                }
            });
        }

        long startMs = System.currentTimeMillis();
        ScheduledExecutorService reporter = Executors.newSingleThreadScheduledExecutor();
        long[] lastSent = {0};
        long[] lastMs = {startMs};
        reporter.scheduleAtFixedRate(() -> {
            long now = System.currentTimeMillis();
            long s = metrics.sent();
            double dt = (now - lastMs[0]) / 1000.0;
            double tput = dt > 0 ? (s - lastSent[0]) / dt : 0;
            lastSent[0] = s;
            lastMs[0] = now;
            System.out.printf("[%4ds] sent=%d ok=%d err=%d retries=%d | %.0f ev/s | p50=%dms p95=%dms p99=%dms%n",
                    (now - startMs) / 1000, s, metrics.ok(), metrics.failed(), metrics.retries(),
                    tput, metrics.percentile(50), metrics.percentile(95), metrics.percentile(99));
        }, 2, 2, TimeUnit.SECONDS);

        AtomicBoolean finished = new AtomicBoolean(false);
        Runnable finish = () -> {
            if (!finished.compareAndSet(false, true)) return;
            running.set(false);
            pool.shutdownNow();
            reporter.shutdownNow();
            summary(metrics, System.currentTimeMillis() - startMs);
        };
        Runtime.getRuntime().addShutdownHook(new Thread(finish));

        if (durationSec > 0) {
            pool.shutdown();
            pool.awaitTermination(durationSec + 30, TimeUnit.SECONDS);
            finish.run();
        } else {
            // Run until Ctrl+C (handled by the shutdown hook).
            Thread.currentThread().join();
        }
    }

    private static void send(HttpClient client, String endpoint, String body,
                             Metrics m, int maxRetries, long backoffMs) {
        m.incSent();
        HttpRequest req = HttpRequest.newBuilder(URI.create(endpoint))
                .timeout(Duration.ofSeconds(5))
                .header("Content-Type", "application/json")
                .POST(HttpRequest.BodyPublishers.ofString(body))
                .build();
        int attempt = 0;
        while (true) {
            try {
                long t0 = System.nanoTime();
                HttpResponse<Void> resp = client.send(req, HttpResponse.BodyHandlers.discarding());
                long ms = (System.nanoTime() - t0) / 1_000_000;
                int sc = resp.statusCode();
                if (sc >= 200 && sc < 300) { m.recordOk(ms); return; }
                if (sc < 500) { m.recordFail(); return; } // 4xx: don't retry
            } catch (Exception e) {
                // network error / timeout -> retry
            }
            if (attempt++ >= maxRetries) { m.recordFail(); return; }
            m.incRetry();
            long backoff = backoffMs * (1L << (attempt - 1))
                    + ThreadLocalRandom.current().nextLong(backoffMs + 1);
            try {
                Thread.sleep(backoff);
            } catch (InterruptedException ie) {
                Thread.currentThread().interrupt();
                m.recordFail();
                return;
            }
        }
    }

    private static Map<String, String> parse(String[] args) {
        Map<String, String> m = new HashMap<>();
        for (int i = 0; i < args.length; i++) {
            String a = args[i];
            if (!a.startsWith("--")) continue;
            String key = a.substring(2);
            String val;
            int eq = key.indexOf('=');
            if (eq >= 0) {
                val = key.substring(eq + 1);
                key = key.substring(0, eq);
            } else if (i + 1 < args.length && !args[i + 1].startsWith("--")) {
                val = args[++i];
            } else {
                val = "true";
            }
            m.put(key, val);
        }
        return m;
    }

    private static void banner(String scenario, double rate, double declineRate,
                               int threads, long durationSec, String endpoint, double duplicateRate) {
        String bar = "=".repeat(52);
        System.out.println(bar);
        System.out.println(" Event Simulator — upstream microservice mimic");
        System.out.println(bar);
        System.out.println(" Scenario     : " + scenario);
        System.out.printf(" Events/sec   : %.0f%n", rate);
        System.out.printf(" Decline Rate : %.0f%%%n", declineRate);
        System.out.printf(" Duplicate Rate : %.0f%%%n", duplicateRate);
        System.out.println(" Threads      : " + threads);
        System.out.println(" Duration     : " + (durationSec > 0 ? durationSec + "s" : "until Ctrl+C"));
        System.out.println(" Target       : " + endpoint);
        System.out.println(bar);
    }

    private static void summary(Metrics m, long elapsedMs) {
        double secs = elapsedMs / 1000.0;
        System.out.println();
        System.out.println("---- Summary ----");
        System.out.printf("Duration   : %.1fs%n", secs);
        System.out.printf("Sent       : %d%n", m.sent());
        System.out.printf("OK         : %d%n", m.ok());
        System.out.printf("Failed     : %d%n", m.failed());
        System.out.printf("Retries    : %d%n", m.retries());
        System.out.printf("Throughput : %.0f ev/s%n", secs > 0 ? m.sent() / secs : 0);
        System.out.printf("Latency    : p50=%dms p95=%dms p99=%dms%n",
                m.percentile(50), m.percentile(95), m.percentile(99));
    }
}
