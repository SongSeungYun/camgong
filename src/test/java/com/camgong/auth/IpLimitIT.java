package com.camgong.auth;

import static com.camgong.support.AuthBodies.signup;
import static com.camgong.support.GroupBuyBodies.json;
import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.time.Duration;
import java.util.Map;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.http.MediaType;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.web.servlet.ResultActions;

import com.camgong.support.IntegrationTestBase;

/** 017 US2 IP 한도(plan 검증 6, 8). MailDailyCapIT 와 같은 속성(컨텍스트 공유). */
@TestPropertySource(properties = { "camgong.auth.mail.signup-daily-cap=3", "camgong.auth.mail.reset-daily-cap=2",
        "camgong.auth.ip-hourly-limit=5" })
@ExtendWith(OutputCaptureExtension.class)
class IpLimitIT extends IntegrationTestBase {

    private static final String IP = "192.0.2.77";

    @Autowired
    IpRateLimiter limiter;

    @BeforeEach
    void clearIpCounts() {
        limiter.clear();
    }

    private ResultActions post(String path, String ip, Map<String, Object> body) throws Exception {
        return mockMvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post(path)
                .header("X-Forwarded-For", ip).contentType(MediaType.APPLICATION_JSON).content(json(body)));
    }

    @Test
    void theSixthRequestFromOneIpIsRefusedWhateverTheEarlierResults(CapturedOutput output) throws Exception {
        post("/api/auth/signup", IP, signup("ip1@school.ac.kr")).andExpect(status().isAccepted());
        post("/api/auth/signup", IP, signup("ip@gmail.com")).andExpect(status().isBadRequest());
        post("/api/auth/signup/resend", IP, Map.of("email", "none@school.ac.kr")).andExpect(status().isNotFound());
        post("/api/auth/password-reset", IP, Map.of("email", "m1@school.ac.kr")).andExpect(status().isAccepted());
        post("/api/auth/password-reset", IP, Map.of("email", "ip@gmail.com")).andExpect(status().isBadRequest());
        mail.clear();

        post("/api/auth/signup", IP, signup("ip2@school.ac.kr")).andExpect(status().isTooManyRequests())
                .andExpect(jsonPath("$.title").value("TOO_MANY_REQUESTS"))
                .andExpect(jsonPath("$.retryAt").value("2026-10-27T10:00:00+09:00"))
                .andExpect(header().exists("Retry-After"));
        post("/api/auth/signup/resend", IP, Map.of("email", "ip1@school.ac.kr")).andExpect(status().isTooManyRequests());
        post("/api/auth/password-reset", IP, Map.of("email", "m2@school.ac.kr")).andExpect(status().isTooManyRequests());

        assertThat(mail.sent()).isEmpty();
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM pending_signup WHERE email_key = 'ip2@school.ac.kr'",
                Integer.class)).isZero();

        // 다른 IP 는 그대로 받는다
        post("/api/auth/signup", "192.0.2.78", signup("ip2@school.ac.kr")).andExpect(status().isAccepted());

        // 창이 시작된 지 1시간 뒤에는 같은 IP 도 다시 받는다
        clock.advance(Duration.ofHours(1));
        post("/api/auth/signup", IP, signup("ip3@school.ac.kr")).andExpect(status().isAccepted());

        assertThat(output.getAll()).doesNotContain(IP).doesNotContain("192.0.2.78");   // FR-006
    }

    @Test
    void aBodyThatFailsFormatValidationIsNotCounted() throws Exception {
        for (int i = 0; i < 6; i++) {
            post("/api/auth/signup", IP, Map.of()).andExpect(status().isBadRequest());
        }

        post("/api/auth/signup", IP, signup("ip1@school.ac.kr")).andExpect(status().isAccepted());
    }
}
