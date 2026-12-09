package com.camgong.auth;

import static com.camgong.support.GroupBuySeed.groupBuy;
import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import org.junit.jupiter.api.Test;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

import com.camgong.support.IntegrationTestBase;

/** 015 T002·T004: OPERATOR_EMAIL 이 비어 있으면 운영자가 없다(spec Edge Cases). 운영 API 는 모두 403 이다. */
@TestPropertySource(properties = "camgong.operator.email=")
class OperatorUnsetIT extends IntegrationTestBase {

    @Test
    void withAnEmptySettingNoOneIsTheOperator() throws Exception {
        seedOperator();
        mockMvc.perform(get("/api/auth/me").with(as(OPERATOR)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.member.operator").value(false));
    }

    @Test
    void withAnEmptySettingEveryOperatorApiIsOperatorOnly() throws Exception {
        seedOperator();
        long id = groupBuy().insert(jdbc);
        for (MockHttpServletRequestBuilder api : com.camgong.operator.OperatorAccessIT.operatorApis(id)) {
            mockMvc.perform(api.with(as(OPERATOR)))
                    .andExpect(status().isForbidden())
                    .andExpect(jsonPath("$.title").value("OPERATOR_ONLY"));
        }
        assertThat(jdbc.queryForObject("SELECT status FROM group_buy WHERE id = ?", String.class, id)).isEqualTo("OPEN");
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM operator_action", Integer.class)).isZero();
    }
}
