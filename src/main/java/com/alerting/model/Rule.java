package com.alerting.model;

import java.time.Instant;

public record Rule(
        Long id,
        String name,
        String eventType,
        int threshold,
        int windowMinutes,
        String severity,
        boolean isActive,
        Instant createdAt
) {
}
