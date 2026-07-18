package com.alerting.event;

import com.alerting.evaluation.RuleEngine;
import com.alerting.model.Event;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

public class EventConsumer implements Runnable {

    private static final Logger log = LoggerFactory.getLogger(EventConsumer.class);

    private final InMemoryEventPublisher publisher;
    private final RuleEngine ruleEngine;
    private final Thread thread;
    private volatile boolean running = true;

    public EventConsumer(RuleEngine ruleEngine, InMemoryEventPublisher publisher) {
        this.ruleEngine = ruleEngine;
        this.publisher = publisher;
        this.thread = new Thread(this, "event-consumer");
        this.thread.setDaemon(false);
    }

    public void start() {
        thread.start();
        log.info("Event consumer started");
    }

    public void shutdown() {
        running = false;
        thread.interrupt();
        try {
            thread.join(5000);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            log.warn("Interrupted while waiting for event consumer to stop");
        }
        log.info("Event consumer stopped");
    }

    @Override
    public void run() {
        while (running) {
            Event event = null;
            try {
                event = publisher.take();
                ruleEngine.evaluate(event.eventType());
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                break;
            } catch (Exception e) {
                log.error("Failed to process event eventId={}, eventType={}",
                        event != null ? event.eventId() : null,
                        event != null ? event.eventType() : null,
                        e);
            }
        }
    }
}
