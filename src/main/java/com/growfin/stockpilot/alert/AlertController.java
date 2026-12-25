package com.growfin.stockpilot.alert;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.Positive;
import org.springframework.data.web.PagedModel;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/alerts")
public class AlertController {

    private final LowStockAlertService alerts;

    public AlertController(LowStockAlertService alerts) {
        this.alerts = alerts;
    }

    @GetMapping
    public PagedModel<AlertResponse> list(
            @RequestParam(required = false) @Positive Long itemId,
            @RequestParam(required = false) AlertStatus status,
            @RequestParam(required = false) AlertChannel channel,
            @RequestParam(defaultValue = "0") @Min(0) int page,
            @RequestParam(defaultValue = "20") @Min(1) @Max(100) int size) {
        return new PagedModel<>(alerts.list(itemId, status, channel, page, size));
    }
}
