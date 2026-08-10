package com.alerting.notification;

import com.alerting.model.NotificationDelivery;
import com.alerting.notification.channel.DeliveryResult;
import com.alerting.notification.channel.NotificationChannel;
import com.alerting.notification.channel.NotificationChannelException;
import com.alerting.notification.channel.NotificationMessage;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.BooleanSupplier;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Tests the dispatcher's retry/backoff, rejection, and re-drive behavior in isolation from the DB. */
class NotificationDispatcherTest {

    private FakeDeliveryStore store;
    private final NotificationMessage message =
            new NotificationMessage(42, "HIGH", "HighPaymentDeclines", "5 events in 5 min", null);

    @BeforeEach
    void setUp() {
        store = new FakeDeliveryStore();
    }

    @AfterEach
    void tearDown() {
    }

    private NotificationDispatcher dispatcher(List<NotificationChannel> channels,
                                              int threads, int queue, int maxAttempts, long backoffMs) {
        return new NotificationDispatcher(channels, store, threads, queue, maxAttempts, backoffMs, 50_000, 50_000);
    }

    @Test
    void deliversAndMarksSent() {
        FakeChannel channel = new FakeChannel("fake");
        store.addPending(7, "fake");
        NotificationDispatcher d = dispatcher(List.of(channel), 1, 100, 3, 1);

        d.dispatch(7, message);

        awaitTrue(() -> store.statusOf(1L).equals("SENT"));
        assertEquals(1, channel.calls.get());
        assertEquals("SENT", store.lastStatus());
        d.shutdown();
    }

    @Test
    void dispatchReturnsWithoutBlockingOnSlowDelivery() throws Exception {
        FakeChannel channel = new FakeChannel("fake");
        CountDownLatch entered = new CountDownLatch(1);
        CountDownLatch gate = new CountDownLatch(1);
        channel.entered = entered;
        channel.gate = gate;
        store.addPending(7, "fake");
        NotificationDispatcher d = dispatcher(List.of(channel), 1, 100, 1, 1);

        long start = System.nanoTime();
        d.dispatch(7, message);
        long dispatchDurationMs = TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - start);

        // Delivery worker is blocked on the gate, but dispatch() returned promptly.
        assertTrue(entered.await(2, TimeUnit.SECONDS));
        assertTrue(dispatchDurationMs < 500, "dispatch() should not block on HTTP; took " + dispatchDurationMs + "ms");

        // Prove the worker is genuinely stuck until released.
        assertFalse(store.statusOf(1L).equals("SENT"));
        gate.countDown();
        awaitTrue(() -> store.statusOf(1L).equals("SENT"));
        d.shutdown();
    }

    @Test
    void retriesThenFailsAfterMaxAttempts() {
        FakeChannel channel = new FakeChannel("fake");
        channel.retryableFailures = Integer.MAX_VALUE;
        store.addPending(7, "fake");
        NotificationDispatcher d = dispatcher(List.of(channel), 1, 100, 3, 5);

        d.dispatch(7, message);

        awaitTrue(() -> store.statusOf(1L).equals("FAILED"));
        assertEquals(3, channel.calls.get(), "should stop after 3 attempts");
        assertEquals(3, store.attemptOf(1L));
        d.shutdown();
    }

    @Test
    void recoversFromTransientFailuresAndMarksSent() {
        FakeChannel channel = new FakeChannel("fake");
        channel.retryableFailures = 2; // fail twice, then succeed
        store.addPending(7, "fake");
        NotificationDispatcher d = dispatcher(List.of(channel), 1, 100, 3, 1);

        d.dispatch(7, message);

        awaitTrue(() -> store.statusOf(1L).equals("SENT"));
        assertEquals(3, channel.calls.get());
        assertEquals(3, store.attemptOf(1L));
        d.shutdown();
    }

    @Test
    void nonRetryableFailsImmediatelyWithoutBurningRetries() {
        FakeChannel channel = new FakeChannel("fake");
        channel.failNonRetryable = true;
        store.addPending(7, "fake");
        NotificationDispatcher d = dispatcher(List.of(channel), 1, 100, 5, 1);

        d.dispatch(7, message);

        awaitTrue(() -> store.statusOf(1L).equals("FAILED"));
        assertEquals(1, channel.calls.get(), "non-retryable failure must not retry");
        assertEquals(1, store.attemptOf(1L));
        d.shutdown();
    }

    @Test
    void queueFullRejectsWithoutRunningOnCallerThread() throws Exception {
        FakeChannel blocking = new FakeChannel("fake");
        CountDownLatch entered = new CountDownLatch(1);
        CountDownLatch gate = new CountDownLatch(1);
        blocking.entered = entered;
        blocking.gate = gate;

        store.addPending(1, "fake");
        store.addPending(2, "fake");
        store.addPending(3, "fake");
        // threads=1, queue=1: task1 runs (blocked), task2 queued, task3 must be rejected.
        NotificationDispatcher d = dispatcher(List.of(blocking), 1, 1, 1, 1);

        d.dispatch(1, message);
        assertTrue(entered.await(2, TimeUnit.SECONDS));
        d.dispatch(2, message);
        d.dispatch(3, message); // must be rejected, not run on the caller thread

        awaitTrue(() -> store.statusOf(3L).equals("FAILED"));
        assertEquals(1, blocking.calls.get(), "rejected task must not execute");
        assertTrue(store.lastErrorOf(3L).contains("delivery queue full"));

        gate.countDown();
        d.shutdown();
    }

    @Test
    void skipNonPendingRows() throws Exception {
        FakeChannel channel = new FakeChannel("fake");
        store.addPending(7, "fake");
        NotificationDispatcher d = dispatcher(List.of(channel), 1, 100, 3, 1);
        // Simulate the row already being terminal.
        store.setStatus(1L, "SENT", 1, null);

        d.dispatch(7, message);

        Thread.sleep(100);
        assertEquals(0, channel.calls.get(), "already-delivered row must not be re-dispatched");
        d.shutdown();
    }

    @Test
    void recoverPendingReEnqueuesStaleDeliveries() {
        FakeChannel channel = new FakeChannel("fake");
        store.pendingRedeliveries.add(new NotificationDeliveryStore.Redelivery(
                9L, 7L, "fake", 0, 42L, "HIGH", "5 events in 5 min"));
        NotificationDispatcher d = dispatcher(List.of(channel), 1, 100, 3, 1);

        d.recoverPending();

        awaitTrue(() -> "SENT".equals(store.statusOf(9L)));
        assertEquals(1, channel.calls.get());
        d.shutdown();
    }

    @Test
    void recoverPendingMarksUnconfiguredChannelFailed() {
        store.pendingRedeliveries.add(new NotificationDeliveryStore.Redelivery(
                9L, 7L, "ghost", 0, 42L, "HIGH", "5 events in 5 min"));
        FakeChannel channel = new FakeChannel("fake");
        NotificationDispatcher d = dispatcher(List.of(channel), 1, 100, 3, 1);

        d.recoverPending();

        awaitTrue(() -> store.statusOf(9L).equals("FAILED"));
        assertEquals(0, channel.calls.get());
        assertTrue(store.lastErrorOf(9L).contains("not configured"));
        d.shutdown();
    }

    @Test
    void enabledChannelIdsReflectsConfiguration() {
        FakeChannel console = new FakeChannel("console");
        FakeChannel slack = new FakeChannel("slack");
        slack.configured = false;
        NotificationDispatcher d = dispatcher(List.of(console, slack), 1, 100, 3, 1);

        List<String> ids = d.enabledChannelIds();
        assertTrue(ids.contains("console"));
        assertFalse(ids.contains("slack"));
        d.shutdown();
    }

    private static void awaitTrue(BooleanSupplier condition) {
        long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(5);
        while (System.nanoTime() < deadline) {
            if (condition.getAsBoolean()) {
                return;
            }
            try {
                Thread.sleep(10);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                return;
            }
        }
        throw new AssertionError("Condition not met within 5s");
    }

    /** In-memory NotificationDeliveryStore used to assert dispatcher behavior without Postgres. */
    static class FakeDeliveryStore extends NotificationDeliveryStore {

        final List<NotificationDelivery> rows = new CopyOnWriteArrayList<>();
        final List<NotificationDeliveryStore.Redelivery> pendingRedeliveries = new CopyOnWriteArrayList<>();
        private long seq = 1;

        void addPending(long notificationId, String channel) {
            rows.add(new NotificationDelivery(seq++, notificationId, channel, "PENDING", 0, null, null, null, null));
        }

        void setStatus(long id, String status, int attempt, String error) {
            updateStatus(id, status, attempt, error, status.equals("SENT") ? Instant.now() : null);
        }

        @Override
        public List<NotificationDelivery> findByNotificationId(long notificationId) {
            List<NotificationDelivery> out = new ArrayList<>();
            for (NotificationDelivery d : rows) {
                if (d.notificationId() == notificationId) {
                    out.add(d);
                }
            }
            return out;
        }

        @Override
        public Map<Long, List<NotificationDelivery>> findByNotificationIds(List<Long> ids) {
            Map<Long, List<NotificationDelivery>> out = new java.util.LinkedHashMap<>();
            for (NotificationDelivery d : rows) {
                if (ids.contains(d.notificationId())) {
                    out.computeIfAbsent(d.notificationId(), k -> new ArrayList<>()).add(d);
                }
            }
            return out;
        }

        @Override
        public void claim(long id) {
        }

        @Override
        public void updateStatus(long id, String status, int attemptCount, String lastError, Instant deliveredAt) {
            boolean found = false;
            for (int i = 0; i < rows.size(); i++) {
                NotificationDelivery d = rows.get(i);
                if (d.id() == id) {
                    rows.set(i, new NotificationDelivery(d.id(), d.notificationId(), d.channel(), status,
                            attemptCount, lastError, d.createdAt(), Instant.now(), deliveredAt));
                    found = true;
                }
            }
            if (!found) {
                // Re-drive tasks reference delivery rows not present in this fake store.
                rows.add(new NotificationDelivery(id, -1L, "fake", status, attemptCount, lastError,
                        Instant.now(), Instant.now(), deliveredAt));
            }
        }

        @Override
        public List<NotificationDeliveryStore.Redelivery> findPendingForRetry(long staleMs, int maxAttempts) {
            return new ArrayList<>(pendingRedeliveries);
        }

        String statusOf(long id) {
            NotificationDelivery d = find(id);
            return d == null ? null : d.status();
        }

        int attemptOf(long id) {
            NotificationDelivery d = find(id);
            return d == null ? -1 : d.attemptCount();
        }

        String lastErrorOf(long id) {
            NotificationDelivery d = find(id);
            return d == null ? null : d.lastError();
        }

        String lastStatus() {
            NotificationDelivery last = rows.get(rows.size() - 1);
            return last.status();
        }

        private NotificationDelivery find(long id) {
            for (NotificationDelivery d : rows) {
                if (d.id() == id) {
                    return d;
                }
            }
            return null;
        }
    }

    static class FakeChannel implements NotificationChannel {

        final String id;
        final AtomicInteger calls = new AtomicInteger();
        volatile boolean configured = true;
        volatile int retryableFailures = 0;
        volatile boolean failNonRetryable = false;
        volatile CountDownLatch entered;
        volatile CountDownLatch gate;

        FakeChannel(String id) {
            this.id = id;
        }

        @Override
        public String id() {
            return id;
        }

        @Override
        public boolean isConfigured() {
            return configured;
        }

        @Override
        public DeliveryResult send(NotificationMessage msg) throws NotificationChannelException {
            calls.incrementAndGet();
            if (entered != null) {
                entered.countDown();
            }
            if (gate != null) {
                awaitGate();
            }
            if (failNonRetryable) {
                throw new NotificationChannelException(false, 400, "invalid payload");
            }
            if (calls.get() <= retryableFailures) {
                throw new NotificationChannelException(true, 500, "upstream unavailable");
            }
            return DeliveryResult.ok();
        }

        private void awaitGate() {
            try {
                if (!gate.await(5, TimeUnit.SECONDS)) {
                    throw new IllegalStateException("gate not opened");
                }
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
        }
    }
}
