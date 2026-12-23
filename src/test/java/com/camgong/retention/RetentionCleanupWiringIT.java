package com.camgong.retention;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Duration;

import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.ApplicationContext;
import org.springframework.scheduling.config.FixedDelayTask;
import org.springframework.scheduling.config.ScheduledTaskHolder;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.TestPropertySource;

import com.camgong.support.IntegrationTestBase;

/** 012 FR-005: 켜면 정리가 하루 간격(application.yml interval 1d)으로 예약되고, 꺼 두면(테스트 기본) 예약되지 않는다. */
class RetentionCleanupWiringIT {

    @Nested
    @DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
    @TestPropertySource(properties = "camgong.retention.cleanup.enabled=true")
    class Enabled extends IntegrationTestBase {

        @Autowired
        ScheduledTaskHolder tasks;

        @Test
        void theCleanupIsScheduledDailyStartingFiveMinutesAfterStartup() {
            assertThat(tasks.getScheduledTasks())
                    .filteredOn(t -> t.toString().equals("com.camgong.retention.RetentionCleanup$Scheduling.scheduled"))
                    .singleElement().satisfies(t -> {
                        FixedDelayTask task = (FixedDelayTask) t.getTask();
                        assertThat(task.getIntervalDuration()).isEqualTo(Duration.ofDays(1));
                        assertThat(task.getInitialDelayDuration()).isEqualTo(Duration.ofMinutes(5));
                    });
        }
    }

    @Nested
    class Disabled extends IntegrationTestBase {

        @Autowired
        ApplicationContext context;

        @Test
        void noSchedulingBeanIsRegistered() {
            assertThat(context.getBeanNamesForType(RetentionCleanup.Scheduling.class)).isEmpty();
        }
    }
}
