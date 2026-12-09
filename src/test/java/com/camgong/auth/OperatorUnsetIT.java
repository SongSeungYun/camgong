package com.camgong.auth;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import org.junit.jupiter.api.Test;
import org.springframework.test.context.TestPropertySource;

import com.camgong.support.IntegrationTestBase;

/** 015 T002: OPERATOR_EMAIL 이 비어 있으면 운영자가 없다(spec Edge Cases). */
@TestPropertySource(properties = "camgong.operator.email=")
class OperatorUnsetIT extends IntegrationTestBase {

    @Test
    void withAnEmptySettingNoOneIsTheOperator() throws Exception {
        seedOperator();
        mockMvc.perform(get("/api/auth/me").with(as(OPERATOR)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.member.operator").value(false));
    }
}
