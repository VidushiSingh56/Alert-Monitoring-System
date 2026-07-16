package com.alerting.event;

import com.alerting.evaluation.RuleEngine;
import com.alerting.model.Event;
import io.javalin.Javalin;
import io.javalin.http.Context;

import java.util.Map;
import java.util.UUID;

/** HTTP routes for event ingestion. */
public class EventController {

    private final EventService events;
    private final RuleEngine engine;

    public EventController(EventService events, RuleEngine engine) {
        this.events = events;
        this.engine = engine;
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
        // Only evaluate rules for genuinely new events — duplicates must not
        // trigger evaluation, alerts, or notifications a second time.
        if (!result.isDuplicate()) {
            engine.evaluate(result.event().eventType());
        }
        ctx.status(result.isDuplicate() ? 200 : 201).json(result.event());
    }
}
