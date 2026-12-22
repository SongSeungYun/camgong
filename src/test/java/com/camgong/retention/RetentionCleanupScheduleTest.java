package com.camgong.retention;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.scheduling.annotation.Scheduled;

/** 012 FR-005: 정리는 하루 한 번 돈다. 첫 정리는 기동 5분 뒤이고, camgong.retention.cleanup.enabled 가 없으면 켜진다. */
class RetentionCleanupScheduleTest {

    @Test
    void theCleanupRunsFiveMinutesAfterStartupThenEveryIntervalAndIsOnUnlessSwitchedOff() throws Exception {
        Scheduled scheduled = RetentionCleanup.Scheduling.class.getDeclaredMethod("scheduled").getAnnotation(Scheduled.class);
        assertThat(scheduled.initialDelayString()).isEqualTo("PT5M");
        assertThat(scheduled.fixedDelayString()).isEqualTo("${camgong.retention.cleanup.interval:1d}");

        ConditionalOnProperty on = RetentionCleanup.Scheduling.class.getAnnotation(ConditionalOnProperty.class);
        assertThat(on.name()).containsExactly("camgong.retention.cleanup.enabled");
        assertThat(on.havingValue()).isEqualTo("true");
        assertThat(on.matchIfMissing()).isTrue();
    }
}
