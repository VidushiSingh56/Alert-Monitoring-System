package com.alerting.rule;

import java.time.Instant;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.LongAdder;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import com.alerting.model.Rule;

/**
 * In-memory cache of ACTIVE rules, indexed by event type for fast evaluation.
 *
 * <p>Design:
 * <ul>
 *   <li><b>rulesById</b> is the authoritative in-memory store of active rules.
 *       It is a plain {@link HashMap}: every mutation happens under
 *       {@code writeLock}, and readers never touch it directly (they read the
 *       published {@code byEventType} snapshot), so no concurrent map is needed.</li>
 *   <li><b>byEventType</b> is a derived, read-optimized index. It is held in a
 *       {@code volatile} reference and is always an <i>immutable</i> snapshot, so
 *       the hot read path (every event ingestion) is fully lock-free and never
 *       observes a half-updated index.</li>
 *   <li>Writes (rule create/update/delete) are infrequent and serialized on a
 *       single lock. Each write mutates {@code rulesById}, rebuilds the index,
 *       and atomically publishes the new snapshot.</li>
 * </ul>
 *
 * <p>The database remains the source of truth; this cache is kept consistent via
 * write-through updates from {@link RuleService}.
 */
public class RuleCache {

    private static final Logger log = LoggerFactory.getLogger(RuleCache.class);

    /**
     * Authoritative in-memory store of ACTIVE rules, keyed by id. Plain HashMap:
     * only ever read/written while holding {@code writeLock}.
     */
    private final Map<Long, Rule> rulesById = new HashMap<>();

    /**
     * Derived index: eventType -> immutable list of active rules. {@code volatile}
     * guarantees readers see a fully constructed, consistent snapshot.
     */
    private volatile Map<String, List<Rule>> byEventType = Map.of();

    /** Serializes writes so {@code rulesById} and {@code byEventType} stay consistent. */
    private final Object writeLock = new Object();

    // --- Metrics ---------------------------------------------------------------
    // Reads are on the lock-free hot path, so a contention-friendly LongAdder is used.
    // Writes/rebuilds happen under the lock but are also tracked with LongAdder so
    // stats() can read them without taking the lock.
    private final LongAdder reads = new LongAdder();
    private final LongAdder writes = new LongAdder();
    private final LongAdder rebuilds = new LongAdder();
    private volatile int activeRulesCount = 0;
    private volatile Instant lastRebuild = null;

    /** Replaces the entire cache contents. Used once at startup to warm the cache. */
    public void loadAll(List<Rule> activeRules) {
        synchronized (writeLock) {
            rulesById.clear();
            for (Rule r : activeRules) {
                if (r.isActive()) {
                    rulesById.put(r.id(), r);
                }
            }
            writes.increment();
            rebuildIndex();
        }
    }

    /** Hot path: active rules for an event type. Lock-free read of an immutable list. */
    public List<Rule> getActiveByEventType(String eventType) {
        reads.increment();
        return byEventType.getOrDefault(eventType, List.of());
    }

    /** Adds or updates a rule. An inactive rule is evicted (covers soft-delete via update). */
    public void put(Rule rule) {
        synchronized (writeLock) {
            if (rule.isActive()) {
                rulesById.put(rule.id(), rule);
            } else {
                rulesById.remove(rule.id());
            }
            writes.increment();
            rebuildIndex();
        }
    }

    /** Removes a rule from the cache (soft/hard delete). */
    public void remove(long id) {
        synchronized (writeLock) {
            if (rulesById.remove(id) != null) {
                writes.increment();
                rebuildIndex();
            }
        }
    }

    /** Number of active rules currently cached (handy for diagnostics/tests). */
    public int size() {
        return activeRulesCount;
    }

    /** Immutable snapshot of cache contents and counters. */
    public CacheStats stats() {
        return new CacheStats(
                activeRulesCount,
                byEventType.size(),
                reads.sum(),
                writes.sum(),
                rebuilds.sum(),
                lastRebuild);
    }

    /**
     * Rebuilds the event-type index from {@code rulesById} and publishes it as a new
     * immutable snapshot. Must be called while holding {@code writeLock}.
     */
    private void rebuildIndex() {
        Map<String, List<Rule>> index = new HashMap<>();
        for (Rule r : rulesById.values()) {
            index.computeIfAbsent(r.eventType(), k -> new ArrayList<>()).add(r);
        }
        Map<String, List<Rule>> frozen = new HashMap<>();
        index.forEach((eventType, list) -> frozen.put(eventType, List.copyOf(list)));
        // Atomic publish: a single volatile write swaps in the fully built snapshot.
        byEventType = Map.copyOf(frozen);
        activeRulesCount = rulesById.size();
        lastRebuild = Instant.now();
        rebuilds.increment();
        log.debug("Rule cache rebuilt: {} active rules across {} event types",
                activeRulesCount, byEventType.size());
    }
}
