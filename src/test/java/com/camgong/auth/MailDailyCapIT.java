package com.camgong.auth;

import static com.camgong.support.AuthBodies.signup;
import static com.camgong.support.GroupBuyBodies.json;
import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.http.MediaType;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.ResultActions;

import com.camgong.support.IntegrationTestBase;

/** 017 US1 하루 메일 상한(plan 검증 1~4). 테스트 설정: 가입 3, 재설정 2, IP 5. */
@TestPropertySource(properties = { "camgong.auth.mail.signup-daily-cap=3", "camgong.auth.mail.reset-daily-cap=2",
        "camgong.auth.ip-hourly-limit=5" })
@ExtendWith(OutputCaptureExtension.class)
class MailDailyCapIT extends IntegrationTestBase {

    private static final ZoneId KST = ZoneId.of("Asia/Seoul");
    // 테스트마다 다른 IP 를 줘서 IP 한도(5)에 걸리지 않게 한다.
    private static final AtomicInteger IP = new AtomicInteger(1);

    private String ip() {
        return "198.51.100." + IP.getAndIncrement() % 250;
    }

    private ResultActions submit(String email) throws Exception {
        return mockMvc.perform(post("/api/auth/signup").header("X-Forwarded-For", ip())
                .contentType(MediaType.APPLICATION_JSON).content(json(signup(email))));
    }

    private ResultActions resend(String email) throws Exception {
        return mockMvc.perform(post("/api/auth/signup/resend").header("X-Forwarded-For", ip())
                .contentType(MediaType.APPLICATION_JSON).content(json(Map.of("email", email))));
    }

    private ResultActions reset(String email) throws Exception {
        return mockMvc.perform(post("/api/auth/password-reset").header("X-Forwarded-For", ip())
                .contentType(MediaType.APPLICATION_JSON).content(json(Map.of("email", email))));
    }

    private Integer quota(LocalDate day, String kind) {
        return jdbc.queryForList("SELECT sent FROM mail_quota WHERE day = ? AND kind = ?", Integer.class, day, kind)
                .stream().findFirst().orElse(null);
    }

    private LocalDate today() {
        return LocalDate.ofInstant(clock.instant(), KST);
    }

    private static Instant kst(String localDateTime) {
        return LocalDateTime.parse(localDateTime).atZone(KST).toInstant();
    }

    private void fillSignupCap() throws Exception {
        for (int i = 1; i <= 3; i++) {
            submit("cap" + i + "@school.ac.kr").andExpect(status().isAccepted());
        }
    }

    @Test
    void theFourthSignupOfTheDayIsRefusedWithoutMailAndLeavesNoPendingRow() throws Exception {
        fillSignupCap();

        submit("cap4@school.ac.kr").andExpect(status().isTooManyRequests())
                .andExpect(jsonPath("$.title").value("DAILY_MAIL_LIMIT"))
                .andExpect(jsonPath("$.detail").value("오늘은 메일을 더 보낼 수 없습니다. 내일 다시 시도해 주세요."))
                .andExpect(jsonPath("$.retryAt").value("2026-10-28T00:00:00+09:00"))
                .andExpect(header().exists("Retry-After"));

        assertThat(mail.sent()).hasSize(3);
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM pending_signup WHERE email_key = 'cap4@school.ac.kr'",
                Integer.class)).isZero();
        assertThat(quota(today(), "SIGNUP")).isEqualTo(3);
    }

    @Test
    void resendCountsTowardsTheSameCapAndKeepsTheAddressCountWhenRefused() throws Exception {
        fillSignupCap();
        clock.advance(Duration.ofMinutes(2));
        String tokenHash = jdbc.queryForObject("SELECT token_hash FROM pending_signup WHERE email_key = 'cap1@school.ac.kr'",
                String.class);

        resend("cap1@school.ac.kr").andExpect(status().isTooManyRequests())
                .andExpect(jsonPath("$.title").value("DAILY_MAIL_LIMIT"));

        assertThat(jdbc.queryForObject("SELECT sent_count FROM pending_signup WHERE email_key = 'cap1@school.ac.kr'",
                Integer.class)).isEqualTo(1);
        assertThat(jdbc.queryForObject("SELECT token_hash FROM pending_signup WHERE email_key = 'cap1@school.ac.kr'",
                String.class)).as("앞서 받은 링크가 그대로 쓰인다").isEqualTo(tokenHash);
        assertThat(mail.sent()).hasSize(3);
    }

    @Test
    void aCapOfZeroSendsNothingEvenAsTheFirstOfTheDay() {
        var props = new AuthProperties(null, null, null, null, new AuthProperties.Mail(Duration.ofMinutes(1), 5, 0, 0),
                null, true, 4, null, null, null, 20);
        var zero = new MailQuota(org.springframework.jdbc.core.simple.JdbcClient.create(jdbc), props);

        assertThat(zero.tryConsume(MailQuota.Kind.SIGNUP, clock.instant())).isFalse();
        assertThat(zero.exhausted(MailQuota.Kind.RESET, clock.instant())).isTrue();
        assertThat(quota(today(), "SIGNUP")).isNull();
    }

    @Test
    void earlierChecksAnswerFirstWhenTheCapIsAlsoFull() throws Exception {
        fillSignupCap();

        // 확인 순서(plan 결정 2): 이미 가입 → 주소 한도 → 하루 상한. 먼저 걸린 쪽이 답한다.
        submit("m1@school.ac.kr").andExpect(status().isConflict())
                .andExpect(jsonPath("$.title").value("ALREADY_REGISTERED"));
        resend("cap1@school.ac.kr").andExpect(status().isTooManyRequests())
                .andExpect(jsonPath("$.title").value("TOO_MANY_REQUESTS"))
                .andExpect(jsonPath("$.retryAt").value("2026-10-27T09:01:00+09:00"));
        reset("m1@school.ac.kr").andExpect(status().isAccepted());
        reset("m2@school.ac.kr").andExpect(status().isAccepted());
        reset("m1@school.ac.kr").andExpect(status().isTooManyRequests())
                .andExpect(jsonPath("$.title").value("TOO_MANY_REQUESTS"));
        reset("nobody@gmail.com").andExpect(status().isBadRequest());

        assertThat(quota(today(), "SIGNUP")).isEqualTo(3);
        assertThat(quota(today(), "RESET")).isEqualTo(2);
    }

    @Test
    void aResendWithinTheCapIsCounted() throws Exception {
        submit("cap1@school.ac.kr").andExpect(status().isAccepted());
        clock.advance(Duration.ofMinutes(2));

        resend("cap1@school.ac.kr").andExpect(status().isAccepted());

        assertThat(quota(today(), "SIGNUP")).isEqualTo(2);
    }

    @Test
    void theCapStartsAgainAtMidnightKst() throws Exception {
        clock.set(kst("2026-10-27T23:59:59"));
        fillSignupCap();
        submit("cap4@school.ac.kr").andExpect(status().isTooManyRequests())
                .andExpect(jsonPath("$.retryAt").value("2026-10-28T00:00:00+09:00"))
                .andExpect(header().string("Retry-After", "1"));

        clock.set(kst("2026-10-28T00:00:00"));
        submit("cap4@school.ac.kr").andExpect(status().isAccepted());

        assertThat(quota(LocalDate.parse("2026-10-27"), "SIGNUP")).isEqualTo(3);
        assertThat(quota(LocalDate.parse("2026-10-28"), "SIGNUP")).isEqualTo(1);
    }

    @Test
    void aMemberCanStillResetOnADayTheSignupCapIsFull() throws Exception {
        fillSignupCap();
        mail.clear();

        reset("m1@school.ac.kr").andExpect(status().isAccepted());

        assertThat(mail.sent()).singleElement().satisfies(s -> assertThat(s.toEmail()).isEqualTo("m1@school.ac.kr"));
        assertThat(quota(today(), "RESET")).isEqualTo(1);
    }

    @Test
    void aNonMemberResetDoesNotCount() throws Exception {
        reset("nobody@school.ac.kr").andExpect(status().isAccepted());

        assertThat(quota(today(), "RESET")).isNull();
        assertThat(mail.sent()).isEmpty();
    }

    @Test
    void onceTheResetCapIsFullMembersAndNonMembersGetTheSameAnswer() throws Exception {
        reset("m1@school.ac.kr").andExpect(status().isAccepted());
        reset("m2@school.ac.kr").andExpect(status().isAccepted());
        mail.clear();

        MvcResult member = reset("m3@school.ac.kr").andExpect(status().isTooManyRequests()).andReturn();
        MvcResult nonMember = reset("nobody@school.ac.kr").andExpect(status().isTooManyRequests()).andReturn();

        assertThat(mail.sent()).isEmpty();
        assertThat(quota(today(), "RESET")).isEqualTo(2);
        // 거부된 요청은 재설정 행도 남기지 않는다(주소 한도가 회원·비회원 사이에서 갈라지지 않게)
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM password_reset WHERE email_key IN "
                + "('m3@school.ac.kr', 'nobody@school.ac.kr')", Integer.class)).isZero();
        Map<?, ?> a = body(member);
        Map<?, ?> b = body(nonMember);
        assertThat(a.get("title")).isEqualTo("DAILY_MAIL_LIMIT");
        assertThat(a.keySet()).isEqualTo(b.keySet());
        for (String key : new String[] { "status", "title", "detail", "retryAt" }) {
            assertThat(b.get(key)).as(key).isEqualTo(a.get(key));
        }
        assertThat(member.getResponse().getHeader("Retry-After"))
                .isEqualTo(nonMember.getResponse().getHeader("Retry-After"));
    }

    @Test
    void theWarningIsLoggedOncePerKindPerDayWithoutAddresses(CapturedOutput output) throws Exception {
        // 경고한 날짜는 메모리에 남으므로 다른 테스트와 겹치지 않는 날을 쓴다.
        clock.set(kst("2026-11-15T12:00:00"));
        fillSignupCap();
        submit("over1@school.ac.kr").andExpect(status().isTooManyRequests());
        submit("over2@school.ac.kr").andExpect(status().isTooManyRequests());
        reset("m1@school.ac.kr").andExpect(status().isAccepted());
        reset("m2@school.ac.kr").andExpect(status().isAccepted());
        reset("m3@school.ac.kr").andExpect(status().isTooManyRequests());
        reset("nobody@school.ac.kr").andExpect(status().isTooManyRequests());

        var lines = output.getAll().lines().filter(l -> l.contains("하루 메일 상한 도달")).toList();
        assertThat(lines).filteredOn(l -> l.contains("kind=SIGNUP cap=3")).hasSize(1);
        assertThat(lines).filteredOn(l -> l.contains("kind=RESET cap=2")).hasSize(1);
        assertThat(lines).hasSize(2).allSatisfy(l -> assertThat(l).contains("WARN").doesNotContain("@"));
    }

    private Map<?, ?> body(MvcResult r) throws Exception {
        return tools.jackson.databind.json.JsonMapper.builder().build().readValue(
                r.getResponse().getContentAsString(java.nio.charset.StandardCharsets.UTF_8), Map.class);
    }
}
