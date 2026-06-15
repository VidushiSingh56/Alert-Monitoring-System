package com.alerting.notification;

import com.alerting.model.Alert;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Out of scope for the MVP: message queues and websockets. For now a
 * notification is just a log line. Swap this impl later for email/Slack/etc.
 */
public class NotificationService {

    private static final Logger log = LoggerFactory.getLogger(NotificationService.class);

    public void send(Alert alert) {
        log.info("NOTIFY [{}] alert#{} rule#{}: {}",
                alert.severity(), alert.id(), alert.ruleId(), alert.message());
    }
}
