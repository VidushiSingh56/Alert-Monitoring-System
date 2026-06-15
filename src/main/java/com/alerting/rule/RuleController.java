package com.alerting.rule;

import com.alerting.model.Rule;
import io.javalin.Javalin;
import io.javalin.http.Context;

import java.util.Map;

/** HTTP routes for alert rules. */
public class RuleController {

    private final RuleService rules;

    public RuleController(RuleService rules) {
        this.rules = rules;
    }

    public void register(Javalin app) {
        app.post("/rules", this::create);
        app.get("/rules", this::list);
        app.get("/rules/{id}", this::getOne);
        app.put("/rules/{id}", this::update);
        app.delete("/rules/{id}", this::delete);
    }

    // Request bodies (Jackson maps JSON into these records).
    public record CreateRuleReq(String name, String eventType, Integer threshold,
                                Integer windowMinutes, String severity) {
    }

    public record UpdateRuleReq(String name, String eventType, Integer threshold,
                                Integer windowMinutes, String severity, Boolean isActive) {
    }

    private void create(Context ctx) {
        CreateRuleReq r = ctx.bodyAsClass(CreateRuleReq.class);
        if (r.name() == null || r.eventType() == null || r.threshold() == null
                || r.windowMinutes() == null || r.severity() == null) {
            ctx.status(400).json(Map.of("error",
                    "name, eventType, threshold, windowMinutes, severity are required"));
            return;
        }
        Rule created = rules.create(r.name(), r.eventType(), r.threshold(), r.windowMinutes(), r.severity());
        ctx.status(201).json(created);
    }

    private void list(Context ctx) {
        // Soft-deleted (inactive) rules are hidden unless ?includeInactive=true
        boolean includeInactive = "true".equalsIgnoreCase(ctx.queryParam("includeInactive"));
        ctx.json(rules.findAll(includeInactive));
    }

    private void getOne(Context ctx) {
        Rule rule = rules.findById(Long.parseLong(ctx.pathParam("id")));
        if (rule == null) {
            ctx.status(404).json(Map.of("error", "rule not found"));
            return;
        }
        ctx.json(rule);
    }

    private void update(Context ctx) {
        long id = Long.parseLong(ctx.pathParam("id"));
        UpdateRuleReq r = ctx.bodyAsClass(UpdateRuleReq.class);
        Rule updated = rules.update(id, r.name(), r.eventType(), r.threshold(),
                r.windowMinutes(), r.severity(), r.isActive());
        if (updated == null) {
            ctx.status(404).json(Map.of("error", "rule not found"));
            return;
        }
        ctx.json(updated);
    }

    private void delete(Context ctx) {
        long id = Long.parseLong(ctx.pathParam("id"));
        if (!rules.softDelete(id)) {
            ctx.status(404).json(Map.of("error", "rule not found"));
            return;
        }
        ctx.json(Map.of("ruleId", id, "status", "DELETED"));
    }
}
