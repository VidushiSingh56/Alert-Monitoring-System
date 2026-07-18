package com.alerting.event;

import com.alerting.model.Event;

import java.util.concurrent.BlockingQueue;
import java.util.concurrent.LinkedBlockingQueue;

public class InMemoryEventPublisher implements EventPublisher {

    private final BlockingQueue<Event> queue;

    public InMemoryEventPublisher() {
        this(10000);
    }

    public InMemoryEventPublisher(int capacity) {
        this.queue = new LinkedBlockingQueue<>(capacity);
    }

    @Override
    public void publish(Event event) {
        try {
            queue.put(event);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new RuntimeException("Interrupted while publishing event " + event.eventId(), e);
        }
    }

    Event take() throws InterruptedException {
        return queue.take();
    }

    @Override
    public void shutdown() {
    }
}
