package com.alerting.notification.channel;

/**
 * A message built from an opened alert. Channels only see this normalized shape,
 * never the domain {@code Alert}/{@code Rule} objects, so alerting logic stays
 * decoupled from delivery concerns.
 *
 * @param alertId      the alert this notification belongs to
 * @param severity     CRITICAL / HIGH / MEDIUM / LOW
 * @param title        short human-readable headline
 * @param body         the full alert message
 * @param dashboardUrl optional link back to the dashboard alert (may be null)
 */
public record NotificationMessage(
        long alertId,
        String severity,
        String title,
        String body,
        String dashboardUrl
) {
}
