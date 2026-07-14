package com.alerting.rule;

import io.javalin.Javalin;
import io.javalin.http.Context;

/** Internal/diagnostic route exposing in-memory rule cache metrics. */
public class CacheController {

    private final RuleService rules;

    public CacheController(RuleService rules) {
        this.rules = rules;
    }

    public void register(Javalin app) {
        // Internal/diagnostic endpoint — not part of the public resource API.
        app.get("/internal/cache", this::stats);
    }

    private void stats(Context ctx) {
        ctx.json(rules.getCacheStats());
    }
}
