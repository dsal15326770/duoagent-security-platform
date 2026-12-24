package com.canjian.multiagent.controller;

import com.canjian.multiagent.dto.DashboardDtos.OverviewResponse;
import com.canjian.multiagent.security.AuthContext;
import com.canjian.multiagent.security.AuthService;
import com.canjian.multiagent.service.DashboardService;
import com.canjian.multiagent.service.GeoLocationService;
import com.canjian.multiagent.service.RealtimeEventService;
import org.springframework.http.MediaType;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

import java.util.List;
import java.util.Map;

@RestController
@RequestMapping("/api/dashboard")
public class DashboardController {

    private final DashboardService dashboardService;
    private final RealtimeEventService realtimeEventService;
    private final GeoLocationService geoLocationService;
    private final AuthService authService;

    public DashboardController(
            DashboardService dashboardService,
            RealtimeEventService realtimeEventService,
            GeoLocationService geoLocationService,
            AuthService authService
    ) {
        this.dashboardService = dashboardService;
        this.realtimeEventService = realtimeEventService;
        this.geoLocationService = geoLocationService;
        this.authService = authService;
    }

    @GetMapping("/overview")
    public OverviewResponse overview(
            @RequestParam(required = false) Long runId,
            @RequestParam(required = false) String severity,
            @RequestParam(required = false) String region,
            @RequestParam(required = false) String category
    ) {
        if (runId != null) {
            authService.requireRunAccess(runId);
        }
        return dashboardService.buildOverview(runId, severity, region, category, authService.getAccessibleRunIds());
    }

    @GetMapping(value = "/stream", produces = MediaType.TEXT_EVENT_STREAM_VALUE)
    public SseEmitter stream() {
        var user = AuthContext.requireUser();
        return realtimeEventService.subscribe(user.id(), user.isAdmin());
    }

    @GetMapping("/geo-presets")
    public List<GeoLocationService.GeoPreset> geoPresets() {
        return geoLocationService.listPresets();
    }

    @GetMapping("/health")
    public Map<String, Object> health() {
        var user = AuthContext.requireUser();
        if (user.isAdmin()) {
            return Map.of(
                    "status", "UP",
                    "sseSubscribers", realtimeEventService.getSubscriberCount()
            );
        }
        return Map.of("status", "UP");
    }
}
