package com.camgong.operator;

import static com.camgong.support.GroupBuySeed.groupBuy;
import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.util.List;
import java.util.function.Function;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

import com.camgong.support.IntegrationTestBase;

/** 015 T004: 운영 API 4개의 권한. 운영자 설정이 빈 경우는 OperatorUnsetIT 가 본다. */
public class OperatorAccessIT extends IntegrationTestBase {

    /** 막힌 회원. 이메일 m4@school.ac.kr. */
    public static final long BLOCKED = 4L;

    long id;
    long blockedId;

    @BeforeEach
    void seed() {
        seedOperator();
        seedMember(BLOCKED, "막힌이");
        block(jdbc, BLOCKED);
        id = groupBuy().insert(jdbc);
        blockedId = groupBuy().organizer(BLOCKED).insert(jdbc);
    }

    /** 풀기 두 길이 실제로 바꿀 것이 있게 회원을 막아 둔다. */
    public static void block(JdbcTemplate jdbc, long memberId) {
        jdbc.update("UPDATE member SET blocked_at = NOW(6) WHERE id = ?", memberId);
    }

    /**
     * 운영 API 4개. 거부된 요청은 아무것도 바꾸지 않는다: 내리기·막기는 id(개설자 ORGANIZER, 안 막힘), 풀기 둘은 막힌 회원(BLOCKED)과
     * 그가 연 blockedId 를 대상으로 해서 잘못 통과하면 상태가 바뀐다.
     */
    public static List<MockHttpServletRequestBuilder> operatorApis(long id, long blockedId) {
        return List.of(
                post("/api/operator/groupbuys/" + id + "/remove"),
                post("/api/operator/groupbuys/" + id + "/organizer/block"),
                post("/api/operator/groupbuys/" + blockedId + "/organizer/unblock"),
                post("/api/operator/members/unblock").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"email\":\"m" + BLOCKED + "@" + SCHOOL + "\"}"));
    }

    /** 거부된 뒤 아무것도 바뀌지 않았는지. */
    public static void assertNothingChanged(JdbcTemplate jdbc, long id) {
        assertThat(jdbc.queryForObject("SELECT status FROM group_buy WHERE id = ?", String.class, id)).isEqualTo("OPEN");
        assertThat(jdbc.queryForObject("SELECT blocked_at IS NULL FROM member WHERE id = ?", Boolean.class, ORGANIZER)).isTrue();
        assertThat(jdbc.queryForObject("SELECT blocked_at IS NOT NULL FROM member WHERE id = ?", Boolean.class, BLOCKED)).isTrue();
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM operator_action", Integer.class)).isZero();
    }

    private void eachApi(Function<MockHttpServletRequestBuilder, MockHttpServletRequestBuilder> setup, int status,
            String title) throws Exception {
        for (MockHttpServletRequestBuilder api : operatorApis(id, blockedId)) {
            mockMvc.perform(setup.apply(api)).andExpect(status().is(status)).andExpect(jsonPath("$.title").value(title));
        }
        assertNothingChanged(jdbc, id);
    }

    @Test
    void anonymousIsUnauthenticated() throws Exception {
        eachApi(api -> api, 401, "UNAUTHENTICATED");
    }

    @Test
    void anOrdinaryMemberIsOperatorOnly() throws Exception {
        eachApi(api -> api.with(as(OUTSIDER)), 403, "OPERATOR_ONLY");
        eachApi(api -> api.with(as(PARTICIPANT)), 403, "OPERATOR_ONLY");
    }

    @Test
    void aForeignOriginIsForbiddenEvenForTheOperator() throws Exception {
        eachApi(api -> api.with(as(OPERATOR)).header("Origin", "https://evil.example"), 403, "FORBIDDEN_ORIGIN");
    }
}
