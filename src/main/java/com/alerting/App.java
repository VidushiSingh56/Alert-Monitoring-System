package com.alerting;

import com.alerting.alert.AlertController;
import com.alerting.alert.AlertService;
import com.alerting.config.Db;
import com.alerting.event.EventController;
import com.alerting.event.EventService;
import com.alerting.evaluation.RuleEngine;
import com.alerting.notification.NotificationService;
import com.alerting.rule.RuleController;
import com.alerting.rule.RuleService;
import com.fasterxml.jackson.databind.SerializationFeature;
import com.fasterxml.jackson.datatype.jsr310.JavaTimeModule;
import io.javalin.Javalin;
import io.javalin.http.staticfiles.Location;
import io.javalin.json.JavalinJackson;

public class App {

    public static void main(String[] args) {
        // Connection pool + schema bootstrap.
        Db.init();

        // Manual wiring (no DI framework needed at this size).
        RuleService ruleService = new RuleService();
        EventService eventService = new EventService();
        AlertService alertService = new AlertService();
        NotificationService notificationService = new NotificationService();
        RuleEngine ruleEngine = new RuleEngine(ruleService, eventService, alertService, notificationService);

        RuleController ruleController = new RuleController(ruleService);
        EventController eventController = new EventController(eventService, ruleEngine);
        AlertController alertController = new AlertController(alertService);

        Javalin app = Javalin.create(cfg -> {
            cfg.jsonMapper(new JavalinJackson().updateMapper(m -> {
                m.registerModule(new JavaTimeModule());
                m.disable(SerializationFeature.WRITE_DATES_AS_TIMESTAMPS);
            }));
            // Serves Swagger UI (/swagger/) and the OpenAPI spec (/openapi.yaml) from resources/public.
            cfg.staticFiles.add(sf -> {
                sf.hostedPath = "/";
                sf.directory = "/public";
                sf.location = Location.CLASSPATH;
            });
        });

        app.get("/", ctx -> ctx.redirect("/swagger/"));
        app.get("/health", ctx -> ctx.json(java.util.Map.of("status", "UP")));
        ruleController.register(app);
        eventController.register(app);
        alertController.register(app);

        app.start(7070);
    }
}
