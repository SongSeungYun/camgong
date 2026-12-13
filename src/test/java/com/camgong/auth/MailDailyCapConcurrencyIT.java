package com.camgong.auth;

import static com.camgong.support.AuthBodies.signup;
import static com.camgong.support.GroupBuyBodies.json;
import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.test.context.TestPropertySource;

import com.camgong.support.IntegrationTestBase;

/** 017 US1-5(핵심 로직): 상한 직전에 요청이 몰려도 상한을 넘는 메일은 한 통도 나가지 않는다(plan 검증 5). */
@TestPropertySource(properties = { "camgong.auth.mail.signup-daily-cap=3", "camgong.auth.mail.reset-daily-cap=2",
        "camgong.auth.ip-hourly-limit=5" })
class MailDailyCapConcurrencyIT extends IntegrationTestBase {

    @Test
    void twentyDifferentAddressesAtOnceSendExactlyTheCap() throws Exception {
        List<MockHttpServletResponse> responses = runConcurrently(20, i -> mockMvc.perform(post("/api/auth/signup")
                .header("X-Forwarded-For", "203.0.113." + i)
                .contentType(MediaType.APPLICATION_JSON).content(json(signup("race" + i + "@school.ac.kr"))))
                .andReturn().getResponse());

        assertThat(responses).filteredOn(r -> r.getStatus() == 202).hasSize(3);
        assertThat(responses).filteredOn(r -> r.getStatus() != 202).hasSize(17)
                .allSatisfy(r -> {
                    assertThat(r.getStatus()).isEqualTo(429);
                    assertThat(r.getContentAsString(StandardCharsets.UTF_8)).contains("\"DAILY_MAIL_LIMIT\"");
                });
        assertThat(jdbc.queryForObject("SELECT sent FROM mail_quota WHERE kind = 'SIGNUP'", Integer.class)).isEqualTo(3);
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM pending_signup", Integer.class)).isEqualTo(3);
        assertThat(mail.sent()).hasSize(3);
    }

    @Test
    void fiveMembersResettingAtOnceSendExactlyTheCap() throws Exception {
        seedMembers(10, 14);

        List<MockHttpServletResponse> responses = runConcurrently(5, i -> mockMvc.perform(post("/api/auth/password-reset")
                .header("X-Forwarded-For", "203.0.113." + (100 + i))
                .contentType(MediaType.APPLICATION_JSON).content(json(Map.of("email", "m" + (10 + i) + "@school.ac.kr"))))
                .andReturn().getResponse());

        assertThat(responses).filteredOn(r -> r.getStatus() == 202).hasSize(2);
        assertThat(responses).filteredOn(r -> r.getStatus() != 202).hasSize(3)
                .allSatisfy(r -> {
                    assertThat(r.getStatus()).isEqualTo(429);
                    assertThat(r.getContentAsString(StandardCharsets.UTF_8)).contains("\"DAILY_MAIL_LIMIT\"");
                });
        assertThat(jdbc.queryForObject("SELECT sent FROM mail_quota WHERE kind = 'RESET'", Integer.class)).isEqualTo(2);
        assertThat(mail.sent()).hasSize(2);
    }

    interface Call {
        MockHttpServletResponse run(int i) throws Exception;
    }

    /** n 개를 한꺼번에 출발시킨다(ResendIT·PasswordResetIT 와 같은 고정 스레드 풀, 출발선을 맞추려고 래치를 더한다). */
    private static List<MockHttpServletResponse> runConcurrently(int n, Call call) throws Exception {
        ExecutorService pool = Executors.newFixedThreadPool(n);
        CountDownLatch start = new CountDownLatch(1);
        List<Future<MockHttpServletResponse>> futures = new ArrayList<>();
        for (int i = 0; i < n; i++) {
            int index = i;
            futures.add(pool.submit((Callable<MockHttpServletResponse>) () -> {
                start.await();
                return call.run(index);
            }));
        }
        start.countDown();
        List<MockHttpServletResponse> out = new ArrayList<>();
        for (Future<MockHttpServletResponse> f : futures) {
            out.add(f.get());
        }
        pool.shutdown();
        return out;
    }
}
