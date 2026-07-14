package com.alerting.rule;

import java.time.Instant;

/**
 * Immutable snapshot of {@link RuleCache} state and counters, for diagnostics
 * and dashboards.
 *
 * @param activeRules   number of active rules currently held in the cache
 * @param eventTypes    number of distinct event types indexed
 * @param cacheReads    total hot-path reads served from memory (lock-free)
 * @param cacheWrites   total write-through mutations (create/update/delete)
 * @param cacheRebuilds total times the event-type index was rebuilt
 * @param lastRebuild   when the index was last rebuilt (null if never)
 */
public record CacheStats(
        int activeRules,
        int eventTypes,
        long cacheReads,
        long cacheWrites,
        long cacheRebuilds,
        Instant lastRebuild
) {
}
