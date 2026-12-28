package com.camgong.auth;

import static com.camgong.support.AuthBodies.login;
import static com.camgong.support.AuthBodies.signup;
import static com.camgong.support.AuthBodies.verify;
import static com.camgong.support.GroupBuyBodies.json;
import static org.hamcrest.Matchers.containsString;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.ResultActions;

import com.camgong.support.IntegrationTestBase;

/** 018 T013: member.schoolName 이 가입 확인, 로그인, /api/auth/me 응답에 들어간다. 이름이 없으면 null 이고 필드는 있다. */
class SchoolNameIT extends IntegrationTestBase {

    private ResultActions verifyAfterSignup(String email) throws Exception {
        mockMvc.perform(post("/api/auth/signup").contentType(MediaType.APPLICATION_JSON).content(json(signup(email))))
                .andExpect(status().isAccepted());
        String link = mail.sent().get(mail.sent().size() - 1).verifyLink();
        String token = link.substring(link.indexOf("token=") + "token=".length());
        return mockMvc.perform(post("/api/auth/verify").contentType(MediaType.APPLICATION_JSON)
                .content(json(verify(token, "새회원"))));
    }

    @Test
    void verifyGivesTheSchoolNameOrNull() throws Exception {
        verifyAfterSignup("kim@khu.ac.kr").andExpect(status().isOk())
                .andExpect(jsonPath("$.member.school").value("khu.ac.kr"))
                .andExpect(jsonPath("$.member.schoolName").value("경희대"));
    }

    @Test
    void verifyForAKeyWithoutANameSendsNull() throws Exception {
        verifyAfterSignup("kim@school.ac.kr").andExpect(status().isOk())
                .andExpect(jsonPath("$.member.school").value("school.ac.kr"))
                .andExpect(content().string(containsString("\"schoolName\":null")));
    }

    @Test
    void loginGivesTheSchoolName() throws Exception {
        seedLoginMember(10, "lee@khu.ac.kr", "이회원", "campus-pw-0417");
        mockMvc.perform(post("/api/auth/login").contentType(MediaType.APPLICATION_JSON)
                .content(json(login("lee@khu.ac.kr", "campus-pw-0417"))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.member.schoolName").value("경희대"));
        seedLoginMember(11, "park@school.ac.kr", "박회원", "campus-pw-0417");
        mockMvc.perform(post("/api/auth/login").contentType(MediaType.APPLICATION_JSON)
                .content(json(login("park@school.ac.kr", "campus-pw-0417"))))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("\"schoolName\":null")));
    }

    @Test
    void meGivesTheSchoolNameLookedUpEachTime() throws Exception {
        seedMember(20, "경희회원", "khu.ac.kr");
        mockMvc.perform(get("/api/auth/me").with(as(20)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.member.school").value("khu.ac.kr"))
                .andExpect(jsonPath("$.member.schoolName").value("경희대"));
        mockMvc.perform(get("/api/auth/me").with(as(ORGANIZER)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.member.school").value("school.ac.kr"))
                .andExpect(content().string(containsString("\"schoolName\":null")));
    }
}
