package com.mppguard.dashboard;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/** Aggregations for the operations dashboard, all served from persisted data. */
@RestController
@RequestMapping("/api/v1/dashboard")
@Tag(name = "Dashboard", description = "Aggregated reliability analytics for the operations dashboard")
public class DashboardController {

    private final DashboardQueryService queryService;

    public DashboardController(DashboardQueryService queryService) {
        this.queryService = queryService;
    }

    @GetMapping("/overview")
    @Operation(summary = "Headline operation counters and rates")
    public DashboardOverview overview() {
        return queryService.overview();
    }

    @GetMapping("/analytics")
    @Operation(summary = "Status distribution, failure categories, retries, trends and latency")
    public DashboardAnalytics analytics(
            @Parameter(description = "Trend window in days (1-90)")
            @RequestParam(defaultValue = "14") int days) {
        return queryService.analytics(days);
    }

    @GetMapping("/health")
    @Operation(summary = "Coarse application, database, worker and metrics health")
    public DashboardHealth health() {
        return queryService.health();
    }
}
