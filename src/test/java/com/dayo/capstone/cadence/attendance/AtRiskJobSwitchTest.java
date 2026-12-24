package com.dayo.capstone.cadence.attendance;

import com.dayo.capstone.cadence.config.AtRiskFlagJob;
import com.dayo.capstone.cadence.support.IntegrationTestBase;
import com.dayo.capstone.cadence.attendance.service.AtRiskDetectionService;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.ApplicationContext;

import static org.assertj.core.api.Assertions.assertThat;

/** The nightly at-risk job is off unless app.at-risk.enabled=true. */
class AtRiskJobSwitchTest extends IntegrationTestBase {

    @Autowired ApplicationContext context;

    @Test
    void theNightlyJobIsNotScheduledByDefault() {
        assertThat(context.getBeansOfType(AtRiskFlagJob.class)).isEmpty();
    }

    @Test
    void turningItOnSchedulesIt() {
        new ApplicationContextRunner()
                .withBean(AtRiskDetectionService.class, () -> Mockito.mock(AtRiskDetectionService.class))
                .withUserConfiguration(AtRiskFlagJob.class)
                .withPropertyValues("app.at-risk.enabled=true")
                .run(ctx -> assertThat(ctx).hasSingleBean(AtRiskFlagJob.class));
        new ApplicationContextRunner()
                .withBean(AtRiskDetectionService.class, () -> Mockito.mock(AtRiskDetectionService.class))
                .withUserConfiguration(AtRiskFlagJob.class)
                .withPropertyValues("app.at-risk.enabled=false")
                .run(ctx -> assertThat(ctx).doesNotHaveBean(AtRiskFlagJob.class));
    }
}
