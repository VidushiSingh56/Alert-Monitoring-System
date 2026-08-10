package com.alerting.notification;

import com.alerting.config.Config;
import com.alerting.model.NotificationDelivery;
import com.alerting.notification.channel.NotificationChannel;
import com.alerting.notification.channel.NotificationChannelException;
import com.alerting.notification.channel.NotificationMessage;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.RejectedExecutionHandler;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * Owns the bounded notification-delivery executor. External HTTP delivery runs
 * exclusively on {@code notification-delivery-N} worker threads — the event
 * consumer only enqueues work here and never performs (or blocks on) HTTP.
 *
 * <p>Each queued task is one channel delivery for one notification and contains
 * the bounded retry loop: exponential backoff with jitter, honoring
 * {@code Retry-After} hints, stopping after {@code maxAttempts} or on
 * non-retryable failures. Delivery outcomes are persisted to
 * {@code notification_deliveries}.
 */
public class NotificationDispatcher {

    private static final Logger log = LoggerFactory.getLogger(NotificationDispatcher.class);

    private static final int DEFAULT_THREADS = 2;
    private static final int DEFAULT_QUEUE = 1000;
    private static final int DEFAULT_MAX_ATTEMPTS = 3;
    private static final long DEFAULT_BACKOFF_BASE_MS = 1000;
    private static final long DEFAULT_BACKOFF_CAP_MS = 30_000;
    private static final long DEFAULT_STALE_REDRIVE_MS = 30_000;

    private final List<NotificationChannel> channels;
    private final NotificationDeliveryStore store;
    private final ThreadPoolExecutor executor;
    private final int maxAttempts;
    private final long backoffBaseMs;
    private final long backoffCapMs;

    public NotificationDispatcher(List<NotificationChannel> channels, NotificationDeliveryStore store) {
        this(channels, store,
                Config.envInt("NOTIFICATION_DELIVERY_THREADS", DEFAULT_THREADS),
                Config.envInt("NOTIFICATION_DELIVERY_QUEUE", DEFAULT_QUEUE),
                Config.envInt("NOTIFICATION_MAX_ATTEMPTS", DEFAULT_MAX_ATTEMPTS),
                Config.envLong("NOTIFICATION_BACKOFF_BASE_MS", DEFAULT_BACKOFF_BASE_MS),
                Config.envLong("NOTIFICATION_BACKOFF_CAP_MS", DEFAULT_BACKOFF_CAP_MS),
                Config.envLong("NOTIFICATION_STALE_REDRIVE_MS", DEFAULT_STALE_REDRIVE_MS));
    }

    /** Visible for testing: injects executor/retry configuration directly. */
    public NotificationDispatcher(List<NotificationChannel> channels, NotificationDeliveryStore store,
                                  int threads, int queueCapacity, int maxAttempts,
                                  long backoffBaseMs, long backoffCapMs, long staleRedriveMs) {
        this.channels = new ArrayList<>(channels);
        this.store = store;
        this.maxAttempts = maxAttempts;
        this.backoffBaseMs = backoffBaseMs;
        this.backoffCapMs = backoffCapMs;
        this.executor = new ThreadPoolExecutor(
                threads, threads, 0L, TimeUnit.MILLISECONDS,
                new LinkedBlockingQueue<>(queueCapacity),
                new NamedThreadFactory(),
                rejectedHandler());
        this.staleRedriveMs = staleRedriveMs;
    }

    private final long staleRedriveMs;

    /** Ids of channels currently configured — used to seed PENDING delivery rows. */
    public List<String> enabledChannelIds() {
        List<String> ids = new ArrayList<>();
        for (NotificationChannel channel : channels) {
            if (channel.isConfigured()) {
                ids.add(channel.id());
            }
        }
        return ids;
    }

    /**
     * Enqueues delivery work for a notification whose PENDING rows were already
     * persisted (in the notification transaction). Called only after commit.
     * Never blocks on external calls.
     */
    public void dispatch(long notificationId, NotificationMessage message) {
        for (NotificationDelivery row : store.findByNotificationId(notificationId)) {
            if (!"PENDING".equals(row.status())) {
                continue;
            }
            NotificationChannel channel = findChannel(row.channel());
            if (channel == null || !channel.isConfigured()) {
                store.updateStatus(row.id(), "FAILED", row.attemptCount(),
                        "channel '" + row.channel() + "' not configured", null);
                continue;
            }
            store.claim(row.id());
            submit(new DeliveryTask(row.id(), channel, message, row.attemptCount()));
        }
    }

    /**
     * Startup crash recovery: re-enqueues PENDING deliveries that are stale
     * (never completed within {@code NOTIFICATION_STALE_REDRIVE_MS}) and still
     * within the retry budget. Messages are rebuilt from the persisted
     * notification/alert rows.
     */
    public void recoverPending() {
        List<NotificationDeliveryStore.Redelivery> pending = store.findPendingForRetry(staleRedriveMs, maxAttempts);
        if (pending.isEmpty()) {
            return;
        }
        log.info("Re-driving {} stale pending notification deliveries", pending.size());
        for (NotificationDeliveryStore.Redelivery r : pending) {
            NotificationChannel channel = findChannel(r.channel());
            if (channel == null || !channel.isConfigured()) {
                store.updateStatus(r.deliveryId(), "FAILED", r.attemptCount(),
                        "channel '" + r.channel() + "' not configured", null);
                continue;
            }
            NotificationMessage message = new NotificationMessage(
                    r.alertId(), r.severity(), "Alert #" + r.alertId(), r.message(), null);
            submit(new DeliveryTask(r.deliveryId(), channel, message, r.attemptCount()));
        }
    }

    /** Gracefully stops the executor (no new tasks, drain in-flight), then closes channels. */
    public void shutdown() {
        executor.shutdown();
        try {
            if (!executor.awaitTermination(5, TimeUnit.SECONDS)) {
                log.warn("Delivery executor did not drain within 5s; forcing shutdown");
                executor.shutdownNow();
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            executor.shutdownNow();
        }
        for (NotificationChannel channel : channels) {
            channel.close();
        }
        log.info("Notification dispatcher stopped");
    }

    private void submit(DeliveryTask task) {
        try {
            executor.execute(task);
        } catch (RejectedExecutionException e) {
            task.markRejected("delivery queue full");
        }
    }

    private NotificationChannel findChannel(String id) {
        for (NotificationChannel channel : channels) {
            if (channel.id().equals(id)) {
                return channel;
            }
        }
        return null;
    }

    private RejectedExecutionHandler rejectedHandler() {
        return (r, e) -> {
            if (r instanceof DeliveryTask task) {
                task.markRejected("delivery queue full");
            }
        };
    }

    /** One delivery attempt sequence for a single (notification, channel) pair. */
    private final class DeliveryTask implements Runnable {

        private final long deliveryId;
        private final NotificationChannel channel;
        private final NotificationMessage message;
        private final int startingAttempts;

        DeliveryTask(long deliveryId, NotificationChannel channel, NotificationMessage message, int startingAttempts) {
            this.deliveryId = deliveryId;
            this.channel = channel;
            this.message = message;
            this.startingAttempts = startingAttempts;
        }

        @Override
        public void run() {
            int attempt = startingAttempts + 1;
            long backoff = backoffBaseMs;
            while (true) {
                try {
                    channel.send(message);
                    store.updateStatus(deliveryId, "SENT", attempt, null, Instant.now());
                    log.info("Notification delivered via {} (attempt {})", channel.id(), attempt);
                    return;
                } catch (NotificationChannelException e) {
                    if (attempt >= maxAttempts || !e.isRetryable()) {
                        store.updateStatus(deliveryId, "FAILED", attempt, errorMessage(e), null);
                        log.warn("Notification delivery to {} failed permanently (attempt {}): {}",
                                channel.id(), attempt, e.getMessage());
                        return;
                    }
                    store.updateStatus(deliveryId, "PENDING", attempt, errorMessage(e), null);
                    if (!sleep(delayFor(e, backoff))) {
                        store.updateStatus(deliveryId, "FAILED", attempt, "interrupted during retry backoff", null);
                        return;
                    }
                    backoff = Math.min(backoff * 2, backoffCapMs);
                    attempt++;
                }
            }
        }

        /** Marks the delivery failed without running it — used when the queue rejected the task. */
        void markRejected(String reason) {
            log.warn("Notification delivery to {} rejected: {}", channel.id(), reason);
            store.updateStatus(deliveryId, "FAILED", startingAttempts, reason, null);
        }

        private long delayFor(NotificationChannelException e, long backoff) {
            if (e.getSuggestedRetryDelay() > 0) {
                return Math.min(e.getSuggestedRetryDelay(), backoffCapMs);
            }
            // Exponential backoff with ±20% jitter to avoid thundering herds.
            long jittered = (long) (backoff * (0.8 + 0.4 * Math.random()));
            return Math.min(jittered, backoffCapMs);
        }

        private boolean sleep(long millis) {
            try {
                Thread.sleep(millis);
                return true;
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                return false;
            }
        }

        private String errorMessage(NotificationChannelException e) {
            String msg = e.getMessage();
            if (e.getHttpStatus() > 0) {
                return "HTTP " + e.getHttpStatus() + (msg == null ? "" : " — " + msg);
            }
            return msg == null ? "unknown error" : msg;
        }
    }

    private static final class NamedThreadFactory implements java.util.concurrent.ThreadFactory {
        private final AtomicInteger counter = new AtomicInteger(1);

        @Override
        public Thread newThread(Runnable r) {
            Thread t = new Thread(r, "notification-delivery-" + counter.getAndIncrement());
            t.setDaemon(false);
            return t;
        }
    }
}
