package com.growfin.stockpilot.alert;

import com.growfin.stockpilot.item.Item;
import com.growfin.stockpilot.events.StockEvent;
import org.springframework.context.ApplicationEventPublisher;
import com.growfin.stockpilot.job.BackgroundJob;
import com.growfin.stockpilot.job.BackgroundJobRepository;
import com.growfin.stockpilot.job.JobType;
import com.growfin.stockpilot.job.JobStatus;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import java.util.List;

@Service
public class LowStockAlertService {

    private final LowStockAlertRepository alerts;
    private final BackgroundJobRepository jobs;
    private final AlertSettings settings;
    private final ApplicationEventPublisher events;

    public LowStockAlertService(LowStockAlertRepository alerts, BackgroundJobRepository jobs, AlertSettings settings,
                                ApplicationEventPublisher events) {
        this.alerts = alerts;
        this.jobs = jobs;
        this.settings = settings;
        this.events = events;
    }

    // The caller owns the item row lock. MANDATORY keeps the alert, job, and item update in its transaction.
    @Transactional(propagation = Propagation.MANDATORY)
    public void updateEpisode(Item item, boolean allowNewEpisode) {
        // Equality is enough stock. Reset the flag so the next drop can raise a new alert.
        if (item.getOnHand() >= item.getReorderLevel()) {
            item.setLowStockActive(false);
        } else if (allowNewEpisode && !item.isLowStockActive()) {
            LowStockAlert alert = alerts.save(new LowStockAlert(item, settings.recipient()));
            jobs.save(new BackgroundJob(JobType.SEND_ALERT, alert.getId()));
            item.setLowStockActive(true);
            events.publishEvent(new StockEvent(StockEvent.Type.ALERT_CREATED, alert.getId(), alert.getStatus()));
        }
    }

    public boolean hasHistory(Long itemId) {
        return alerts.existsByItemId(itemId);
    }

    @Transactional
    public void retry(Long id, String requestedBy) {
        // Serialize retries on the alert row. Leave the old job and its attempt history intact.
        LowStockAlert alert = alerts.findForUpdate(id)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Alert was not found"));
        if (alert.getChannel() != AlertChannel.EMAIL || alert.getStatus() != AlertStatus.FAILED
                || jobs.existsByTypeAndReferenceIdAndStatusIn(JobType.SEND_ALERT, id,
                        List.of(JobStatus.PENDING, JobStatus.PROCESSING))) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "Only failed email alerts without active delivery can be retried");
        }
        alert.requeue();
        jobs.save(new BackgroundJob(JobType.SEND_ALERT, id, requestedBy));
        events.publishEvent(new StockEvent(StockEvent.Type.ALERT_UPDATED, id, alert.getStatus()));
    }

    @Transactional(readOnly = true)
    public Page<AlertResponse> list(Long itemId, AlertStatus status, AlertChannel channel, int page, int size) {
        if ((long) page * size > Integer.MAX_VALUE) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Page is too far into the result set");
        }
        return alerts.search(itemId, status, channel, PageRequest.of(page, size, Sort.Direction.DESC, "createdAt", "id"))
                .map(alert -> new AlertResponse(alert.getId(), alert.getItem().getId(), alert.getSku(),
                        alert.getItemName(), alert.getOnHand(), alert.getReorderLevel(), alert.getReorderQty(),
                        alert.getChannel(), alert.getStatus(), alert.getLastError(), alert.getCreatedAt(), alert.getSentAt()));
    }
}
