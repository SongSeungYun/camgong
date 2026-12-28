package com.camgong.auth;

import static com.camgong.support.AuthBodies.signup;
import static com.camgong.support.AuthBodies.verify;
import static com.camgong.support.GroupBuyBodies.json;
import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.hasItem;
import static org.hamcrest.Matchers.not;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.ResultActions;

import com.camgong.support.Cookies;
import com.camgong.support.IntegrationTestBase;

/** quickstart 시나리오 12, 009 US1(ac.kr 접미사 + 추가 목록). skku.edu 묶음은 저장소 목록(school-overrides.tsv), sogang.ac.kr=sogang.ac.kr,sg.ac.kr 는 테스트 운영 설정이다(018). */
class SignupDomainIT extends IntegrationTestBase {

    private ResultActions submit(String email) throws Exception {
        return mockMvc.perform(post("/api/auth/signup").contentType(MediaType.APPLICATION_JSON)
                .content(json(signup(email))));
    }

    private ResultActions verifyLast(String displayName) throws Exception {
        String link = mail.sent().get(mail.sent().size() - 1).verifyLink();
        String token = link.substring(link.indexOf("token=") + "token=".length());
        return mockMvc.perform(post("/api/auth/verify").contentType(MediaType.APPLICATION_JSON)
                .content(json(verify(token, displayName))));
    }

    private int pendingRows() {
        return jdbc.queryForObject("SELECT COUNT(*) FROM pending_signup", Integer.class);
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "student@gmail.com",
            "a@stanford.edu",
            "a@ac.kr",
            "a@fakeac.kr",
            "student@evil.school.ac.kr.attacker.com",
            "student@school.ac.kr.evil.com",
            "a@xskku.edu"})
    void nonUniversityDomainsAreRejectedWithNothingStored(String email) throws Exception {
        submit(email).andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors.length()").value(1))
                .andExpect(jsonPath("$.errors[0].field").value("email"))
                .andExpect(jsonPath("$.errors[0].message").value("대학 메일로만 가입할 수 있습니다."));

        assertThat(pendingRows()).isZero();
        assertThat(mail.sent()).isEmpty();
    }

    @Test
    void caseAndSurroundingSpacesAreIgnored() throws Exception {
        submit("  Student@SCHOOL.AC.KR ").andExpect(status().isAccepted());

        assertThat(pendingRows()).isEqualTo(1);
        assertThat(mail.sent()).hasSize(1);
    }

    @ParameterizedTest
    @CsvSource({
            "kim@snu.ac.kr, snu.ac.kr, 서울대",
            "lee@cs.snu.ac.kr, snu.ac.kr, 서울대",
            "a@skku.edu, skku.edu, 성균관대",
            "b@g.skku.edu, skku.edu, 성균관대",          // 018: 저장소 목록 묶음
            "c@mail.g.skku.edu, skku.edu, 성균관대",
            "e@ewhain.net, ewha.ac.kr, 이화여대",
            "f@handong.edu, handong.edu, 한동대",
            "g@sangmyung.kr, smu.ac.kr, 상명대",
            "h@kcu.ac, kcu.ac, 숭실사이버대",
            "i@soongsil.ac.kr, ssu.ac.kr, 숭실대",
            "j@kku.ac.kr, kku.ac.kr, 건국대 글로컬",
            "d@sg.ac.kr, sogang.ac.kr, 서강대"})            // 테스트 운영 설정 묶음
    void verifyStoresTheSchoolAndEveryMemberResponseCarriesIt(String email, String school, String schoolName)
            throws Exception {
        submit(email).andExpect(status().isAccepted());
        String session = Cookies.sessionOf(verifyLast("새회원").andExpect(status().isOk())
                .andExpect(jsonPath("$.member.school").value(school))
                .andExpect(jsonPath("$.member.schoolName").value(schoolName))
                .andReturn());

        assertThat(jdbc.queryForObject("SELECT school FROM member WHERE email_key = ?", String.class, email))
                .isEqualTo(school);
        mockMvc.perform(get("/api/auth/me").cookie(new jakarta.servlet.http.Cookie("camgong_session", session)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.member.school").value(school))
                .andExpect(jsonPath("$.member.schoolName").value(schoolName));
        mockMvc.perform(post("/api/auth/login").contentType(MediaType.APPLICATION_JSON)
                        .content(json(com.camgong.support.AuthBodies.login(email, "campus-pw-0417"))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.member.school").value(school))
                .andExpect(jsonPath("$.member.schoolName").value(schoolName));
    }

    private long signedUp(String email, String displayName) throws Exception {
        submit(email).andExpect(status().isAccepted());
        verifyLast(displayName).andExpect(status().isOk());
        return jdbc.queryForObject("SELECT id FROM member WHERE email_key = ?", Long.class, Keys.normalize(email));
    }

    @ParameterizedTest
    @CsvSource({
            "kim@snu.ac.kr, '  Lee@CS.SNU.AC.KR '",
            "a@skku.edu, B@g.skku.edu",
            "c@sogang.ac.kr, d@sg.ac.kr",
            "e@soongsil.ac.kr, f@ssu.ac.kr",              // 018 묶음: 학생 별칭, 수신 별칭, 통합
            "g@sm.ac.kr, h@sookmyung.ac.kr",
            "i@gwnu.ac.kr, j@kangwon.ac.kr",
            "k@ewhain.net, l@ewha.ac.kr"})
    void aMemberOnAnotherDomainOfTheSameSchoolSeesAndJoinsTheGroupBuy(String opener, String joiner) throws Exception {
        // 009 US2: 하위 도메인·묶음 도메인·대소문자가 달라도 실제 가입한 두 회원은 같은 학교다
        long a = signedUp(opener, "여는회원");
        long b = signedUp(joiner, "참여회원");
        String location = mockMvc.perform(post("/api/groupbuys").with(as(a)).contentType(MediaType.APPLICATION_JSON)
                        .content(json(com.camgong.support.GroupBuyBodies.valid())))
                .andExpect(status().isCreated()).andReturn().getResponse().getHeader("Location");
        long id = Long.parseLong(location.substring(location.lastIndexOf('/') + 1));

        mockMvc.perform(get("/api/groupbuys").with(as(b))).andExpect(status().isOk())
                .andExpect(jsonPath("$.items[*].id", hasItem((int) id)));
        mockMvc.perform(get("/api/groupbuys/" + id).with(as(b))).andExpect(status().isOk());
        mockMvc.perform(post("/api/groupbuys/" + id + "/participations").with(as(b)).contentType(MediaType.APPLICATION_JSON)
                .content("{\"quantity\":1,\"expectedUnitPrice\":1200}")).andExpect(status().isCreated());
    }

    @Test
    void aBranchCampusWithItsOwnKeyIsAnotherSchool() throws Exception {
        // 018 FR-010: 건국대 글로컬(kku.ac.kr)은 건국대(konkuk.ac.kr)와 다른 학교다
        long a = signedUp("a@kku.ac.kr", "글로컬회원");
        long b = signedUp("b@konkuk.ac.kr", "서울회원");
        String location = mockMvc.perform(post("/api/groupbuys").with(as(a)).contentType(MediaType.APPLICATION_JSON)
                        .content(json(com.camgong.support.GroupBuyBodies.valid())))
                .andExpect(status().isCreated()).andReturn().getResponse().getHeader("Location");
        long id = Long.parseLong(location.substring(location.lastIndexOf('/') + 1));

        mockMvc.perform(get("/api/groupbuys").with(as(b))).andExpect(status().isOk())
                .andExpect(jsonPath("$.items[*].id", not(hasItem((int) id))));
        mockMvc.perform(get("/api/groupbuys/" + id).with(as(b))).andExpect(status().isNotFound());
        mockMvc.perform(post("/api/groupbuys/" + id + "/participations").with(as(b)).contentType(MediaType.APPLICATION_JSON)
                .content("{\"quantity\":1,\"expectedUnitPrice\":1200}")).andExpect(status().isNotFound());
    }

    @Test
    void aDomainNoLongerAllowedAtVerifyTimeIsRejectedOnTheTokenAndNothingIsConsumed() throws Exception {
        // 신청 뒤 운영자가 추가 목록에서 뺀 상황: 지금 목록에 없는 도메인의 신청 행을 직접 만든다.
        submit("a@school.ac.kr").andExpect(status().isAccepted());
        jdbc.update("UPDATE pending_signup SET email_key = 'a@stanford.edu', email = 'a@stanford.edu'");

        verifyLast("새회원").andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors.length()").value(1))
                .andExpect(jsonPath("$.errors[0].field").value("token"))
                .andExpect(jsonPath("$.errors[0].message").value("이 메일로는 더 이상 가입할 수 없습니다."));

        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM member WHERE email_key = 'a@stanford.edu'", Integer.class)).isZero();
        assertThat(jdbc.queryForObject("SELECT used_at IS NULL FROM pending_signup", Boolean.class)).isTrue();
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM login_session", Integer.class)).isZero();
    }
}
