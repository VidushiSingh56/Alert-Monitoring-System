package com.alerting.notification.channel;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Development / fallback channel. Always available, never fails, and preserves
 * the original "NOTIFY alert#..." console output. Used when no external channel
 * is configured or as a baseline alongside Slack.
 */
public class ConsoleNotificationChannel implements NotificationChannel {

    private static final Logger log = LoggerFactory.getLogger(ConsoleNotificationChannel.class);

    @Override
    public String id() {
        return "console";
    }

    @Override
    public boolean isConfigured() {
        return true;
    }

    @Override
    public DeliveryResult send(NotificationMessage message) {
        log.info("NOTIFY alert#{}: [{}] {} — {}", message.alertId(), message.severity(), message.title(), message.body());
        return DeliveryResult.ok();
    }
}
