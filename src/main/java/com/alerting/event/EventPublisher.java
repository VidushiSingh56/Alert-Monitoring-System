package com.alerting.event;

import com.alerting.model.Event;

public interface EventPublisher {
    void publish(Event event);
    void shutdown();
}
