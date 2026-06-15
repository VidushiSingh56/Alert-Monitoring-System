package com.alerting.alert;

import com.alerting.model.Alert;
import io.javalin.Javalin;
import io.javalin.http.Context;

import java.util.Map;

/** HTTP routes for viewing and transitioning alerts. */
public class AlertController {

    private final AlertService alerts;

    public AlertController(AlertService alerts) {
        this.alerts = alerts;
    }

    public void register(Javalin app) {
        app.get("/alerts", this::list);
        app.get("/alerts/{id}", this::getOne);
        app.patch("/alerts/{id}/acknowledge", this::acknowledge);
        app.patch("/alerts/{id}/resolve", this::resolve);
    }

    private void list(Context ctx) {
        // Optional filters: /alerts?status=OPEN&severity=HIGH
        ctx.json(alerts.findAll(ctx.queryParam("status"), ctx.queryParam("severity")));
    }

    private void getOne(Context ctx) {
        Alert alert = alerts.findById(Long.parseLong(ctx.pathParam("id")));
        if (alert == null) {
            ctx.status(404).json(Map.of("error", "alert not found"));
            return;
        }
        ctx.json(alert);
    }

    private void acknowledge(Context ctx) {
        Alert alert = alerts.acknowledge(Long.parseLong(ctx.pathParam("id")));
        if (alert == null) {
            ctx.status(404).json(Map.of("error", "alert not found"));
            return;
        }
        ctx.json(alert);
    }

    private void resolve(Context ctx) {
        Alert alert = alerts.resolve(Long.parseLong(ctx.pathParam("id")));
        if (alert == null) {
            ctx.status(404).json(Map.of("error", "alert not found"));
            return;
        }
        ctx.json(alert);
    }
}
