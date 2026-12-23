package com.dayo.capstone.cadence.config;

import com.dayo.capstone.cadence.attendance.service.AtRiskDetectionService;
import lombok.RequiredArgsConstructor;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.time.LocalDateTime;

/**
 * PRD Sections 4.1 and 14: the nightly at-risk attendance detection, across
 * every institution that isn't suspended. Rules and thresholds are in
 * AtRiskDetectionService and app.at-risk.* in application.properties.
 */
@Component
@RequiredArgsConstructor
public class AtRiskFlagJob {

    private final AtRiskDetectionService detection;

    @Scheduled(cron = "${app.at-risk.cron:0 30 2 * * *}")
    public void run() {
        detection.runAll(LocalDateTime.now());
    }
}
