package com.camgong.operator;

import static com.camgong.support.GroupBuyBodies.json;
import static com.camgong.support.GroupBuySeed.groupBuy;
import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.time.Duration;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.ResultActions;

import com.camgong.support.IntegrationTestBase;

import jakarta.servlet.http.Cookie;

/** 015 T011·T012·T014: 회원 막기·막힌 회원의 로그인·풀기(plan 결정 6). */
@ExtendWith(OutputCaptureExtension.class)
class BlockMemberIT extends IntegrationTestBase {

    /** 로그인할 수 있는 개설자. */
    private static final long MEMBER = 10L;
    private static final String EMAIL = "blocked.user@school.ac.kr";
    private static final Instant NOW = START.plus(Duration.ofDays(8));     // 기본 마감(START+7일)이 지났다

    @BeforeEach
    void seed() {
        seedOperator();
        seedLoginMember(MEMBER, EMAIL, "막힐이", "password1");
        clock.set(NOW);
    }

    private ResultActions block(long groupBuyId) throws Exception {
        return mockMvc.perform(post("/api/operator/groupbuys/" + groupBuyId + "/organizer/block").with(as(OPERATOR)));
    }

    private ResultActions unblock(long groupBuyId) throws Exception {
        return mockMvc.perform(post("/api/operator/groupbuys/" + groupBuyId + "/organizer/unblock").with(as(OPERATOR)));
    }

    private ResultActions unblockByEmail(String body) throws Exception {
        return mockMvc.perform(post("/api/operator/members/unblock").with(as(OPERATOR))
                .contentType(MediaType.APPLICATION_JSON).content(body));
    }

    private ResultActions login(String email, String password) throws Exception {
        return mockMvc.perform(post("/api/auth/login").contentType(MediaType.APPLICATION_JSON)
                .content(json(Map.of("email", email, "password", password))));
    }

    /** 기기 하나의 세션 행을 넣고 그 쿠키를 돌려준다. */
    private Cookie device(long memberId, String name) {
        LocalDateTime now = utc(clock.instant());
        jdbc.update("INSERT INTO login_session (token_hash, member_id, created_at, last_used_at) VALUES (SHA2(?, 256), ?, ?, ?)",
                name, memberId, now, now);
        return new Cookie("camgong_session", name);
    }

    private ResultActions me(Cookie cookie) throws Exception {
        return mockMvc.perform(get("/api/auth/me").cookie(cookie));
    }

    private static LocalDateTime utc(Instant t) {
        return LocalDateTime.ofInstant(t, ZoneOffset.UTC);
    }

    private void participate(long groupBuyId, long memberId, int quantity) {
        jdbc.update("INSERT INTO participation (group_buy_id, member_id, quantity, created_at) VALUES (?, ?, ?, ?)",
                groupBuyId, memberId, quantity, utc(START));
    }

    private String statusOf(long id) {
        return jdbc.queryForObject("SELECT status FROM group_buy WHERE id = ?", String.class, id);
    }

    private boolean blocked(long memberId) {
        return jdbc.queryForObject("SELECT blocked_at IS NOT NULL FROM member WHERE id = ?", Boolean.class, memberId);
    }

    private List<Map<String, Object>> actions() {
        return jdbc.queryForList("SELECT operator_id, action, group_buy_id, member_id FROM operator_action ORDER BY id");
    }

    private List<Long> removedRecipients(long groupBuyId) {
        return jdbc.queryForList("SELECT recipient_id FROM notification WHERE type = 'GROUPBUY_REMOVED' AND group_buy_id = ? "
                + "ORDER BY recipient_id", Long.class, groupBuyId);
    }

    private int sessionsOf(long memberId) {
        return jdbc.queryForObject("SELECT COUNT(*) FROM login_session WHERE member_id = ?", Integer.class, memberId);
    }

    // ---- T011 ----

    @Test
    void blockingEndsEverySessionAndRemovesEveryOpenGroupBuyOfTheOrganizer(CapturedOutput output) throws Exception {
        long open = groupBuy().organizer(MEMBER).title("모집 중").deadline(NOW.plus(Duration.ofDays(1))).insert(jdbc);
        long pending = groupBuy().organizer(MEMBER).title("마감 대기").insert(jdbc);       // 마감이 지난 OPEN
        long completed = groupBuy().organizer(MEMBER).status("COMPLETED").quantities(24, 24).insert(jdbc);
        long others = groupBuy().organizer(ORGANIZER).deadline(NOW.plus(Duration.ofDays(1))).insert(jdbc);
        participate(open, MEMBER, 9);
        participate(open, PARTICIPANT, 3);
        participate(pending, MEMBER, 9);
        participate(pending, OUTSIDER, 2);
        Cookie phone = device(MEMBER, "phone");
        Cookie laptop = device(MEMBER, "laptop");
        me(phone).andExpect(status().isOk());

        block(completed).andExpect(status().isNoContent());                 // 근거 공구는 끝난 공구여도 된다

        assertThat(blocked(MEMBER)).isTrue();
        assertThat(sessionsOf(MEMBER)).isZero();                             // 커밋 뒤 모두 지운다
        me(phone).andExpect(status().isUnauthorized()).andExpect(jsonPath("$.title").value("UNAUTHENTICATED"));
        me(laptop).andExpect(status().isUnauthorized());

        assertThat(statusOf(open)).isEqualTo("REMOVED");
        assertThat(statusOf(pending)).isEqualTo("REMOVED");
        assertThat(statusOf(completed)).isEqualTo("COMPLETED");
        assertThat(statusOf(others)).isEqualTo("OPEN");
        assertThat(jdbc.queryForObject("SELECT ended_at FROM group_buy WHERE id = ?", LocalDateTime.class, open)).isEqualTo(utc(NOW));
        assertThat(removedRecipients(open)).containsExactly(PARTICIPANT, MEMBER);
        assertThat(removedRecipients(pending)).containsExactly(OUTSIDER, MEMBER);

        assertThat(actions()).extracting(a -> a.get("action")).containsExactlyInAnyOrder("REMOVE", "REMOVE", "BLOCK");
        assertThat(actions()).filteredOn(a -> a.get("action").equals("REMOVE")).extracting(a -> a.get("group_buy_id"))
                .containsExactlyInAnyOrder(open, pending);
        assertThat(actions()).filteredOn(a -> a.get("action").equals("BLOCK")).singleElement().satisfies(a -> {
            assertThat(a.get("operator_id")).isEqualTo(OPERATOR);
            assertThat(a.get("member_id")).isEqualTo(MEMBER);
            assertThat(a.get("group_buy_id")).isEqualTo(completed);
        });
        assertThat(output).contains("operator-action action=BLOCK groupBuyId=" + completed + " memberId=" + MEMBER
                + " operatorId=" + OPERATOR).doesNotContain(EMAIL).doesNotContain(OPERATOR_EMAIL);
    }

    /** 커밋 뒤 삭제에서 빠진 세션(삭제 실패, 막기 직전 로그인)도 다음 요청에서 거른다. */
    @Test
    void aSessionThatEscapedTheDeletionIsStillUnauthenticatedAndRevoked() throws Exception {
        long id = groupBuy().organizer(MEMBER).insert(jdbc);
        block(id).andExpect(status().isNoContent());
        Cookie late = device(MEMBER, "late");

        me(late).andExpect(status().isUnauthorized());
        mockMvc.perform(post("/api/groupbuys").with(as(MEMBER)).contentType(MediaType.APPLICATION_JSON)
                .content(json(com.camgong.support.GroupBuyBodies.valid()))).andExpect(status().isUnauthorized());

        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM login_session WHERE token_hash = SHA2('late', 256)", Integer.class))
                .isZero();
    }

    /** 막기의 공구 잠금은 개설자 인덱스로 이 회원의 행만 잠근다. 한 회원이 대부분을 열었어도 전체 훑기를 고르지 않는다. */
    @Test
    void blockingLocksOnlyTheOrganizersRowsThroughTheOrganizerIndex() {
        for (int i = 0; i < 9; i++) {
            groupBuy().organizer(MEMBER).insert(jdbc);
        }
        groupBuy().insert(jdbc);
        jdbc.execute("ANALYZE TABLE group_buy");

        Map<String, Object> plan = jdbc.queryForMap("EXPLAIN " + OperatorService.OPEN_OF_ORGANIZER.replace(":id", String.valueOf(MEMBER)));

        assertThat(plan.get("key")).as(plan.toString()).isEqualTo("idx_group_buy_organizer_id");
        assertThat(plan.get("type")).isEqualTo("ref");
    }

    @Test
    void blockingTwiceChangesNothingMore() throws Exception {
        long id = groupBuy().organizer(MEMBER).insert(jdbc);
        block(id).andExpect(status().isNoContent());
        LocalDateTime first = jdbc.queryForObject("SELECT blocked_at FROM member WHERE id = ?", LocalDateTime.class, MEMBER);
        clock.set(NOW.plus(Duration.ofHours(1)));

        block(id).andExpect(status().isNoContent());

        assertThat(jdbc.queryForObject("SELECT blocked_at FROM member WHERE id = ?", LocalDateTime.class, MEMBER)).isEqualTo(first);
        assertThat(actions()).hasSize(2);                                    // REMOVE 1 + BLOCK 1 그대로
    }

    @Test
    void theOperatorCannotBlockThemself() throws Exception {
        long id = groupBuy().organizer(OPERATOR).insert(jdbc);
        Cookie mine = device(OPERATOR, "operator-phone");

        block(id).andExpect(status().isConflict()).andExpect(jsonPath("$.title").value("CANNOT_BLOCK_SELF"));

        assertThat(blocked(OPERATOR)).isFalse();
        assertThat(statusOf(id)).isEqualTo("OPEN");
        assertThat(actions()).isEmpty();
        me(mine).andExpect(status().isOk());
    }

    @Test
    void aWithdrawnOrganizerCannotBeBlocked() throws Exception {
        long id = groupBuy().organizer(MEMBER).status("COMPLETED").quantities(24, 24).insert(jdbc);
        mockMvc.perform(post("/api/auth/withdraw").with(as(MEMBER)).contentType(MediaType.APPLICATION_JSON)
                .content("{\"password\":\"password1\"}")).andExpect(status().isNoContent());

        block(id).andExpect(status().isConflict()).andExpect(jsonPath("$.title").value("ORGANIZER_WITHDRAWN"));

        assertThat(blocked(MEMBER)).isFalse();
        assertThat(actions()).isEmpty();
    }

    @Test
    void blockingThroughAMissingGroupBuyIsNotFound() throws Exception {
        block(999_999).andExpect(status().isNotFound());
        block(0).andExpect(status().isNotFound());
        assertThat(actions()).isEmpty();
    }

    // ---- T012 ----

    @Test
    void aBlockedMemberWithTheRightPasswordIsBlockedAndGetsNoSession() throws Exception {
        OperatorAccessIT.block(jdbc, MEMBER);

        login(EMAIL, "password1")
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.title").value("ACCOUNT_BLOCKED"))
                .andExpect(jsonPath("$.detail").value("이용이 제한된 계정입니다."))
                .andExpect(header().doesNotExist("Set-Cookie"));

        assertThat(sessionsOf(MEMBER)).isZero();
        // 성공이 아니므로 실패 기록을 지우지 않는다(plan 결정 6).
        assertThat(jdbc.queryForObject("SELECT failed_count FROM login_attempt WHERE email_key = ?", Integer.class, EMAIL))
                .isEqualTo(1);
    }

    @Test
    void aBlockedMemberWithAWrongPasswordLooksLikeAnyWrongLogin() throws Exception {
        OperatorAccessIT.block(jdbc, MEMBER);

        login(EMAIL, "wrong-password")
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.title").value("INVALID_CREDENTIALS"));
    }

    @Test
    void aPasswordResetDoesNotUnblock() throws Exception {
        OperatorAccessIT.block(jdbc, MEMBER);

        mockMvc.perform(post("/api/auth/password-reset").contentType(MediaType.APPLICATION_JSON)
                .content(json(Map.of("email", EMAIL)))).andExpect(status().isAccepted());
        assertThat(mail.sent()).hasSize(1);
        String link = mail.sent().get(0).verifyLink();
        String token = link.substring(link.indexOf("token=") + "token=".length());
        mockMvc.perform(post("/api/auth/password-reset/confirm").contentType(MediaType.APPLICATION_JSON)
                .content(json(Map.of("token", token, "password", "new-password1")))).andExpect(status().isNoContent());

        login(EMAIL, "new-password1").andExpect(status().isForbidden()).andExpect(jsonPath("$.title").value("ACCOUNT_BLOCKED"));
        assertThat(blocked(MEMBER)).isTrue();
    }

    // ---- T014 ----

    private long blockedWithARemovedGroupBuy() throws Exception {
        long id = groupBuy().organizer(MEMBER).deadline(NOW.plus(Duration.ofDays(1))).insert(jdbc);
        block(id).andExpect(status().isNoContent());
        jdbc.update("DELETE FROM operator_action");
        return id;
    }

    @Test
    void unblockingThroughTheGroupBuyLetsTheMemberLogInAndLeavesRemovedGroupBuys() throws Exception {
        long id = blockedWithARemovedGroupBuy();

        unblock(id).andExpect(status().isNoContent());

        login(EMAIL, "password1").andExpect(status().isOk());
        assertThat(statusOf(id)).isEqualTo("REMOVED");
        assertThat(actions()).singleElement().satisfies(a -> {
            assertThat(a.get("operator_id")).isEqualTo(OPERATOR);
            assertThat(a.get("action")).isEqualTo("UNBLOCK");
            assertThat(a.get("member_id")).isEqualTo(MEMBER);
            assertThat(a.get("group_buy_id")).isEqualTo(id);
        });
    }

    @Test
    void unblockingByEmailNormalisesTheAddressAndLeavesRemovedGroupBuys() throws Exception {
        long id = blockedWithARemovedGroupBuy();

        unblockByEmail("{\"email\":\"  Blocked.User@School.AC.KR \"}").andExpect(status().isNoContent());

        login(EMAIL, "password1").andExpect(status().isOk());
        assertThat(statusOf(id)).isEqualTo("REMOVED");
        assertThat(actions()).singleElement().satisfies(a -> {
            assertThat(a.get("action")).isEqualTo("UNBLOCK");
            assertThat(a.get("member_id")).isEqualTo(MEMBER);
            assertThat(a.get("group_buy_id")).isNull();
        });
    }

    @Test
    void unblockingAnUnknownOrWithdrawnEmailIsMemberNotFound() throws Exception {
        seedLoginMember(11, "gone@school.ac.kr", "떠난이", "password1");
        mockMvc.perform(post("/api/auth/withdraw").with(as(11)).contentType(MediaType.APPLICATION_JSON)
                .content("{\"password\":\"password1\"}")).andExpect(status().isNoContent());

        unblockByEmail("{\"email\":\"nobody@school.ac.kr\"}")
                .andExpect(status().isNotFound()).andExpect(jsonPath("$.title").value("MEMBER_NOT_FOUND"));
        unblockByEmail("{\"email\":\"gone@school.ac.kr\"}")
                .andExpect(status().isNotFound()).andExpect(jsonPath("$.title").value("MEMBER_NOT_FOUND"));
        assertThat(actions()).isEmpty();
    }

    @Test
    void unblockingByEmailNeedsAnEmail() throws Exception {
        for (String body : List.of("{}", "{\"email\":\"\"}", "{\"email\":\"   \"}", "{\"email\":null}")) {
            unblockByEmail(body).andExpect(status().isBadRequest()).andExpect(jsonPath("$.errors[0].field").value("email"));
        }
    }

    @Test
    void unblockingAMemberWhoIsNotBlockedChangesNothing() throws Exception {
        long id = groupBuy().organizer(MEMBER).insert(jdbc);

        unblock(id).andExpect(status().isNoContent());
        unblockByEmail("{\"email\":\"" + EMAIL + "\"}").andExpect(status().isNoContent());

        assertThat(actions()).isEmpty();
        unblock(999_999).andExpect(status().isNotFound());
    }

    @Test
    void unblockingAWithdrawnOrganizerThroughTheGroupBuyChangesNothing() throws Exception {
        long id = groupBuy().organizer(MEMBER).status("COMPLETED").quantities(24, 24).insert(jdbc);
        mockMvc.perform(post("/api/auth/withdraw").with(as(MEMBER)).contentType(MediaType.APPLICATION_JSON)
                .content("{\"password\":\"password1\"}")).andExpect(status().isNoContent());

        unblock(id).andExpect(status().isNoContent());

        assertThat(actions()).isEmpty();
    }
}
