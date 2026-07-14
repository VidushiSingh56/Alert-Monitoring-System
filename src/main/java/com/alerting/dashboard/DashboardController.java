package com.alerting.dashboard;

import io.javalin.Javalin;
import io.javalin.http.Context;

/** HTTP route for dashboard summary metrics. */
public class DashboardController {

    private final DashboardService dashboard;

    public DashboardController(DashboardService dashboard) {
        this.dashboard = dashboard;
    }

    public void register(Javalin app) {
        app.get("/dashboard", this::metrics);
    }

    private void metrics(Context ctx) {
        ctx.json(dashboard.metrics());
    }
}
