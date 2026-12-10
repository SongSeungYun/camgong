package com.camgong.auth;

import static com.camgong.support.GroupBuySeed.groupBuy;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import org.junit.jupiter.api.Test;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

import com.camgong.operator.OperatorAccessIT;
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
        seedMember(OperatorAccessIT.BLOCKED, "막힌이");
        OperatorAccessIT.block(jdbc, OperatorAccessIT.BLOCKED);
        long id = groupBuy().insert(jdbc);
        long blockedId = groupBuy().organizer(OperatorAccessIT.BLOCKED).insert(jdbc);
        for (MockHttpServletRequestBuilder api : OperatorAccessIT.operatorApis(id, blockedId)) {
            mockMvc.perform(api.with(as(OPERATOR)))
                    .andExpect(status().isForbidden())
                    .andExpect(jsonPath("$.title").value("OPERATOR_ONLY"));
        }
        OperatorAccessIT.assertNothingChanged(jdbc, id);
    }
}
