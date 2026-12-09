package com.camgong.auth;

import static com.camgong.support.AuthBodies.login;
import static com.camgong.support.AuthBodies.signup;
import static com.camgong.support.AuthBodies.verify;
import static com.camgong.support.GroupBuyBodies.json;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;

import com.camgong.support.IntegrationTestBase;

/** 015 T002: MemberView.operator 가 /api/auth/me, 로그인, 가입 확인 응답에 들어간다. */
class OperatorFlagIT extends IntegrationTestBase {

    @Test
    void theOperatorSeesOperatorTrueOnLoginAndMe() throws Exception {
        seedOperator();
        mockMvc.perform(post("/api/auth/login").contentType(MediaType.APPLICATION_JSON)
                .content(json(login(" Operator@Example.ac.kr", "password1"))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.member.operator").value(true));
        mockMvc.perform(get("/api/auth/me").with(as(OPERATOR)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.member.operator").value(true));
    }

    @Test
    void otherMembersSeeOperatorFalse() throws Exception {
        seedOperator();
        seedLoginMember(10, "someone@school.ac.kr", "다른회원", "password1");
        mockMvc.perform(post("/api/auth/login").contentType(MediaType.APPLICATION_JSON)
                .content(json(login("someone@school.ac.kr", "password1"))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.member.operator").value(false));
        mockMvc.perform(get("/api/auth/me").with(as(ORGANIZER)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.member.operator").value(false));
    }

    @Test
    void signingUpWithTheOperatorEmailGivesOperatorTrueOnVerify() throws Exception {
        mockMvc.perform(post("/api/auth/signup").contentType(MediaType.APPLICATION_JSON)
                .content(json(signup(OPERATOR_EMAIL)))).andExpect(status().isAccepted());
        String link = mail.sent().get(mail.sent().size() - 1).verifyLink();
        String token = link.substring(link.indexOf("token=") + "token=".length());

        mockMvc.perform(post("/api/auth/verify").contentType(MediaType.APPLICATION_JSON)
                .content(json(verify(token, "운영자"))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.member.operator").value(true));
    }
}
