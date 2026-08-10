package com.alerting.notification.channel;

/**
 * Outcome of a successful delivery attempt.
 *
 * @param providerReference an optional provider-side identifier (e.g. a Slack
 *                          message ts). Null when the channel has none.
 */
public record DeliveryResult(String providerReference) {

    public static DeliveryResult ok() {
        return new DeliveryResult(null);
    }

    public static DeliveryResult ok(String providerReference) {
        return new DeliveryResult(providerReference);
    }
}
