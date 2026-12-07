package pk.edu.nust.mcs.parking.web;

import java.time.Instant;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import pk.edu.nust.mcs.parking.application.AnalyticsService;
import pk.edu.nust.mcs.parking.application.AnalyticsService.DwellView;
import pk.edu.nust.mcs.parking.application.AnalyticsService.ForecastView;
import pk.edu.nust.mcs.parking.application.AnalyticsService.HeatmapView;
import pk.edu.nust.mcs.parking.application.AnalyticsService.RepeatView;
import pk.edu.nust.mcs.parking.application.AnalyticsService.RevenueView;
import pk.edu.nust.mcs.parking.application.AnalyticsService.UtilisationView;

/**
 * Admin analytics and occupancy forecasting endpoints (F5).
 */
@RestController
@RequestMapping("/api/admin/analytics")
public class AnalyticsController {

    private final AnalyticsService analyticsService;

    public AnalyticsController(AnalyticsService analyticsService) {
        this.analyticsService = analyticsService;
    }

    @GetMapping("/heatmap")
    public HeatmapView heatmap(
            @RequestParam(required = false) Long lotId,
            @RequestParam(required = false) Instant from,
            @RequestParam(required = false) Instant to) {
        return analyticsService.buildHeatmap(lotId, from, to);
    }

    @GetMapping("/utilisation")
    public UtilisationView utilisation(@RequestParam(required = false) Long lotId) {
        return analyticsService.buildUtilisation(lotId);
    }

    @GetMapping("/dwell")
    public DwellView dwell(
            @RequestParam(required = false) Long lotId,
            @RequestParam(required = false) Instant from,
            @RequestParam(required = false) Instant to) {
        return analyticsService.buildDwell(lotId, from, to);
    }

    @GetMapping("/revenue")
    public RevenueView revenue(
            @RequestParam(required = false) Long lotId,
            @RequestParam(defaultValue = "30") int days) {
        return analyticsService.buildRevenue(lotId, days);
    }

    @GetMapping("/repeat")
    public RepeatView repeat(@RequestParam(required = false) Long lotId) {
        return analyticsService.buildRepeatVisitors(lotId);
    }

    @GetMapping("/forecast")
    public ForecastView forecast(
            @RequestParam(required = false) Long lotId,
            @RequestParam(defaultValue = "24") int horizonHours) {
        return analyticsService.buildForecast(lotId, horizonHours);
    }
}
