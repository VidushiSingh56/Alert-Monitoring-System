package com.alerting.evaluation;

import com.alerting.alert.AlertService;
import com.alerting.event.EventService;
import com.alerting.model.Alert;
import com.alerting.model.Rule;
import com.alerting.notification.NotificationService;
import com.alerting.rule.RuleService;

import java.util.List;

/**
 * Synchronous evaluation: invoked right after an event is ingested. For every
 * active rule matching the event type, counts matching events in the rule's
 * window and opens an alert (+ notifies) when the threshold is crossed.
 */
public class RuleEngine {

    private final RuleService ruleService;
    private final EventService eventService;
    private final AlertService alertService;
    private final NotificationService notificationService;

    public RuleEngine(RuleService ruleService, EventService eventService,
                      AlertService alertService, NotificationService notificationService) {
        this.ruleService = ruleService;
        this.eventService = eventService;
        this.alertService = alertService;
        this.notificationService = notificationService;
    }

    public void evaluate(String eventType) {
        List<Rule> rules = ruleService.findActiveByEventType(eventType);
        for (Rule rule : rules) {
            // Only count events newer than the rule's last alert boundary (its resolve/
            // ack time), so resolving an alert fully resets the counter.
            java.time.Instant after = alertService.lastAlertBoundary(rule.id());
            // Hot path: sum pre-aggregated per-minute buckets instead of COUNT(*)-ing the
            // whole raw-event window, so evaluation cost stays flat as traffic grows.
            long count = eventService.countInWindow(rule.eventType(), rule.windowMinutes(), after);
            // Alert fires only when the count EXCEEDS the threshold (e.g. threshold 3 -> 4+ events).
            if (count > rule.threshold()) {
                String message = String.format(
                        "%s: %d events of '%s' in %d min (threshold %d)",
                        rule.name(), count, rule.eventType(), rule.windowMinutes(), rule.threshold());
                Alert alert = alertService.raiseIfAbsent(rule, message);
                if (alert != null) {
                    notificationService.send(alert);
                }
            }
        }
    }
}
