package com.alerting;

import com.alerting.alert.AlertController;
import com.alerting.alert.AlertService;
import com.alerting.config.Config;
import com.alerting.config.Db;
import com.alerting.dashboard.DashboardController;
import com.alerting.dashboard.DashboardService;
import com.alerting.evaluation.RuleEngine;
import com.alerting.event.EventConsumer;
import com.alerting.event.EventController;
import com.alerting.event.EventService;
import com.alerting.event.InMemoryEventPublisher;
import com.alerting.notification.NotificationController;
import com.alerting.notification.NotificationDeliveryStore;
import com.alerting.notification.NotificationDispatcher;
import com.alerting.notification.NotificationService;
import com.alerting.notification.channel.ConsoleNotificationChannel;
import com.alerting.notification.channel.NotificationChannel;
import com.alerting.notification.channel.SlackNotificationChannel;
import com.alerting.rule.CacheController;
import com.alerting.rule.RuleController;
import com.alerting.rule.RuleService;
import com.fasterxml.jackson.databind.SerializationFeature;
import com.fasterxml.jackson.datatype.jsr310.JavaTimeModule;

import io.javalin.Javalin;
import io.javalin.http.staticfiles.Location;
import io.javalin.json.JavalinJackson;

import java.util.ArrayList;
import java.util.List;

public class App {

    private static final org.slf4j.Logger log = org.slf4j.LoggerFactory.getLogger(App.class);

    public static void main(String[] args) {
        // Connection pool + schema bootstrap.
        Db.init();

        // Manual wiring (no DI framework needed at this size).
        RuleService ruleService = new RuleService();
        // Warm the in-memory rule cache from the DB before serving traffic, so the
        // evaluation hot path never has to query the DB for active rules.
        log.info("Loading rule cache...");
        ruleService.loadCache();
        log.info("Loaded {} active rules into the cache", ruleService.getCacheStats().activeRules());
        EventService eventService = new EventService();
        AlertService alertService = new AlertService();

        // Notification delivery: console is always available (dev/fallback); Slack is
        // registered only when SLACK_WEBHOOK_URL is set so the app runs without secrets.
        List<NotificationChannel> channels = new ArrayList<>();
        channels.add(new ConsoleNotificationChannel());
        SlackNotificationChannel slack = new SlackNotificationChannel();
        if (slack.isConfigured()) {
            channels.add(slack);
            log.info("Slack notification channel enabled");
        } else {
            log.warn("SLACK_WEBHOOK_URL not set — external notifications disabled, console channel only");
        }
        NotificationDeliveryStore deliveryStore = new NotificationDeliveryStore();
        NotificationDispatcher notificationDispatcher = new NotificationDispatcher(channels, deliveryStore);
        NotificationService notificationService = new NotificationService(notificationDispatcher, deliveryStore);
        RuleEngine ruleEngine = new RuleEngine(ruleService, eventService, alertService, notificationService);

        DashboardService dashboardService = new DashboardService();

        RuleController ruleController = new RuleController(ruleService);
        CacheController cacheController = new CacheController(ruleService);
        InMemoryEventPublisher eventPublisher = new InMemoryEventPublisher();
        EventConsumer eventConsumer = new EventConsumer(ruleEngine, eventPublisher);
        eventConsumer.start();

        // Crash recovery: re-drive deliveries left PENDING across a restart.
        notificationDispatcher.recoverPending();

        EventController eventController = new EventController(eventService, eventPublisher);
        AlertController alertController = new AlertController(alertService);
        NotificationController notificationController = new NotificationController(notificationService);
        DashboardController dashboardController = new DashboardController(dashboardService);

        Javalin app = Javalin.create(cfg -> {
            cfg.jsonMapper(new JavalinJackson().updateMapper(m -> {
                m.registerModule(new JavaTimeModule());
                m.disable(SerializationFeature.WRITE_DATES_AS_TIMESTAMPS);
            }));
            // Allow the React dev server (and any local origin) to call the API.
            cfg.bundledPlugins.enableCors(cors -> cors.addRule(it -> it.anyHost()));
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
        cacheController.register(app);
        eventController.register(app);
        alertController.register(app);
        notificationController.register(app);
        dashboardController.register(app);

        Runtime.getRuntime().addShutdownHook(new Thread(() -> {
            eventConsumer.shutdown();
            notificationDispatcher.shutdown();
        }));

        app.start(Config.envInt("PORT", 7070));
    }
}
