package com.dayo.capstone.cadence.attendance.service;

import com.dayo.capstone.cadence.common.event.AttendanceOverriddenEvent;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.scheduling.annotation.Async;
import org.springframework.stereotype.Component;
import org.springframework.transaction.event.TransactionPhase;
import org.springframework.transaction.event.TransactionalEventListener;

/**
 * Re-checks the override rate of whoever just overrode a class-session record,
 * after the override commits and off the request thread, so monitoring can never
 * slow or fail the override itself. Resumption overrides are not monitored.
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class OverrideMonitoringListener {

    private final OverrideMonitoringService monitoringService;

    @Async("eventExecutor")
    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT, fallbackExecution = true)
    public void on(AttendanceOverriddenEvent e) {
        if (e.kind() != AttendanceOverriddenEvent.Kind.CLASS || e.actorId() == null) return;
        try {
            monitoringService.evaluate(e.institutionId(), e.actorId());
        } catch (Exception ex) {
            log.error("Override monitoring failed: eventId={}, institutionId={}", e.eventId(), e.institutionId(), ex);
        }
    }
}
