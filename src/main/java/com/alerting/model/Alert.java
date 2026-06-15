package com.alerting.model;

import java.time.Instant;

public record Alert(
        Long id,
        long ruleId,
        String severity,
        String status,
        String message,
        Instant createdAt,
        Instant acknowledgedAt,
        Instant resolvedAt
) {
}
