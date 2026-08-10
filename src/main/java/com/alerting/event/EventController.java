package com.alerting.event;

import com.alerting.model.Event;
import io.javalin.Javalin;
import io.javalin.http.Context;

import com.alerting.evaluation.RuleEngine;
import java.util.Map;
import java.util.UUID;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
/** HTTP routes for event ingestion. */
public class EventController {

    private static final Logger log = LoggerFactory.getLogger(EventController.class);
    // private final RuleEngine ruleEngine;

    private final EventService events;
    private final EventPublisher eventPublisher;

    public EventController(EventService events,EventPublisher eventPublisher) {
        this.events = events;
        this.eventPublisher = eventPublisher;
    }

    public void register(Javalin app) {
        app.post("/events", this::ingest);
        app.get("/events", this::list);
    }

    private void list(Context ctx) {
        // Optional filters: /events?eventType=PAYMENT_DECLINED&limit=50
        String eventType = ctx.queryParam("eventType");
        int limit = ctx.queryParamAsClass("limit", Integer.class).getOrDefault(100);
        ctx.json(events.findRecent(eventType, limit));
    }

    public record IngestReq(String service, String eventType, String reason, UUID eventId) {
    }

    private void ingest(Context ctx) {
        IngestReq r = ctx.bodyAsClass(IngestReq.class);
        if (r.eventType() == null || r.eventType().isBlank()) {
            ctx.status(400).json(Map.of("error", "eventType is required"));
            return;
        }
        EventService.IngestResult result = events.ingest(r.service(), r.eventType(), r.reason(), r.eventId());
        if (!result.isDuplicate()) {

            eventPublisher.publish(result.event());
            // ruleEngine.evaluate(result.event().eventType());
        }
        // else
        // {
        //     System.out.println("Ignoring duplicate event: {}" + result.event().eventId());
        // }
        ctx.status(result.isDuplicate() ? 200 : 201).json(result.event());
    }
}
