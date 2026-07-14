package com.alerting.notification;

import io.javalin.Javalin;
import io.javalin.http.Context;

/** HTTP routes for viewing notifications. */
public class NotificationController {

    private final NotificationService notifications;

    public NotificationController(NotificationService notifications) {
        this.notifications = notifications;
    }

    public void register(Javalin app) {
        app.get("/notifications", this::list);
    }

    private void list(Context ctx) {
        int limit = ctx.queryParamAsClass("limit", Integer.class).getOrDefault(100);
        ctx.json(notifications.findRecent(limit));
    }
}
