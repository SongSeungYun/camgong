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
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

import com.camgong.support.IntegrationTestBase;

/** 015 T004: 운영 API 4개의 권한. 운영자 설정이 빈 경우는 OperatorUnsetIT 가 본다. */
public class OperatorAccessIT extends IntegrationTestBase {

    long id;

    @BeforeEach
    void seed() {
        seedOperator();
        id = groupBuy().insert(jdbc);
        jdbc.update("UPDATE member SET blocked_at = NOW(6) WHERE id = ?", ORGANIZER);   // 풀기 두 길이 실제로 바꿀 것이 있게
    }

    /** 운영 API. 거부된 요청은 아무것도 바꾸지 않는다. 막기·풀기 셋은 US2(T015)에서 더한다. */
    public static List<MockHttpServletRequestBuilder> operatorApis(long id) {
        return List.of(
                post("/api/operator/groupbuys/" + id + "/remove"));
    }

    private void eachApi(Function<MockHttpServletRequestBuilder, MockHttpServletRequestBuilder> setup, int status,
            String title) throws Exception {
        for (MockHttpServletRequestBuilder api : operatorApis(id)) {
            var result = mockMvc.perform(setup.apply(api)).andExpect(status().is(status));
            if (title != null) {
                result.andExpect(jsonPath("$.title").value(title));
            }
        }
        assertThat(jdbc.queryForObject("SELECT status FROM group_buy WHERE id = ?", String.class, id)).isEqualTo("OPEN");
        assertThat(jdbc.queryForObject("SELECT blocked_at IS NOT NULL FROM member WHERE id = ?", Boolean.class, ORGANIZER))
                .isTrue();
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM operator_action", Integer.class)).isZero();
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
