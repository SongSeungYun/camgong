package com.camgong.operator;

import static com.camgong.support.GroupBuySeed.groupBuy;
import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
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
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;

import com.camgong.groupbuy.close.GroupBuyCloseService;
import com.camgong.support.IntegrationTestBase;

/** 015 T005~T007: 공구 내리기(plan 결정 4). 운영자(example.ac.kr)는 시드 공구(school.ac.kr)와 학교가 다르다. */
@ExtendWith(OutputCaptureExtension.class)
class RemoveGroupBuyIT extends IntegrationTestBase {

    private static final Instant ENDED = START.minus(Duration.ofDays(1));
    private static final Instant NOW = START.plus(Duration.ofHours(1));

    @Autowired
    GroupBuyCloseService closeService;

    @BeforeEach
    void seed() {
        seedOperator();
        clock.set(NOW);
    }

    /** 개설자(9개) + 참여자 2(3개) + 참여자 3(2개). 끝난 공구면 ended_at 을 ENDED 로 둔다. */
    private long seedWithParticipants(String status) {
        long id = groupBuy().title("내릴 공구").status(status).quantities(24, 14).insert(jdbc);
        participate(id, ORGANIZER, 9);
        participate(id, PARTICIPANT, 3);
        participate(id, OUTSIDER, 2);
        if (!status.equals("OPEN")) {
            jdbc.update("UPDATE group_buy SET ended_at = ? WHERE id = ?", utc(ENDED), id);
        }
        return id;
    }

    private void participate(long groupBuyId, long memberId, int quantity) {
        jdbc.update("INSERT INTO participation (group_buy_id, member_id, quantity, created_at) VALUES (?, ?, ?, ?)",
                groupBuyId, memberId, quantity, utc(START));
    }

    private static LocalDateTime utc(Instant t) {
        return LocalDateTime.ofInstant(t, ZoneOffset.UTC);
    }

    private String statusOf(long id) {
        return jdbc.queryForObject("SELECT status FROM group_buy WHERE id = ?", String.class, id);
    }

    private LocalDateTime endedAt(long id) {
        return jdbc.queryForObject("SELECT ended_at FROM group_buy WHERE id = ?", LocalDateTime.class, id);
    }

    private List<Long> removedRecipients() {
        return jdbc.queryForList("SELECT recipient_id FROM notification WHERE type = 'GROUPBUY_REMOVED' ORDER BY recipient_id",
                Long.class);
    }

    private List<Map<String, Object>> actions() {
        return jdbc.queryForList("SELECT operator_id, action, group_buy_id, member_id, created_at FROM operator_action ORDER BY id");
    }

    @Test
    void removingAnOpenGroupBuyOfAnotherSchoolEndsItAndNotifiesEveryParticipant(CapturedOutput output) throws Exception {
        long id = seedWithParticipants("OPEN");

        removeAs(OPERATOR, id).andExpect(status().isNoContent());

        assertThat(statusOf(id)).isEqualTo("REMOVED");
        assertThat(endedAt(id)).isEqualTo(utc(NOW));
        assertThat(removedRecipients()).containsExactly(ORGANIZER, PARTICIPANT, OUTSIDER);   // 개설자 포함
        assertThat(jdbc.queryForList("SELECT DISTINCT group_buy_title FROM notification", String.class)).containsExactly("내릴 공구");
        mockMvc.perform(get("/api/notifications").with(as(PARTICIPANT)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.items[0].type").value("GROUPBUY_REMOVED"))
                .andExpect(jsonPath("$.items[0].groupBuyTitle").value("내릴 공구"))
                .andExpect(jsonPath("$.items[0].linkable").value(false));
        assertThat(actions()).singleElement().satisfies(a -> {
            assertThat(a.get("operator_id")).isEqualTo(OPERATOR);
            assertThat(a.get("action")).isEqualTo("REMOVE");
            assertThat(a.get("group_buy_id")).isEqualTo(id);
            assertThat(a.get("member_id")).isNull();
            assertThat(a.get("created_at")).isEqualTo(utc(NOW));
        });
        // 이벤트 로그는 받는 사람 수만, 운영 로그는 id 만 남긴다(이메일 없음).
        assertThat(output).contains("GroupBuyRemoved groupBuyId=" + id + " recipients=3")
                .contains("operator-action action=REMOVE groupBuyId=" + id + " memberId=null operatorId=" + OPERATOR)
                .doesNotContain(OPERATOR_EMAIL);
    }

    @Test
    void removingTwiceChangesNothingMore() throws Exception {
        long id = seedWithParticipants("OPEN");
        removeAs(OPERATOR, id).andExpect(status().isNoContent());
        clock.set(NOW.plus(Duration.ofHours(1)));

        removeAs(OPERATOR, id).andExpect(status().isNoContent());

        assertThat(endedAt(id)).isEqualTo(utc(NOW));
        assertThat(removedRecipients()).hasSize(3);
        assertThat(actions()).hasSize(1);
    }

    @Test
    void aMissingGroupBuyIsNotFound() throws Exception {
        removeAs(OPERATOR, 999_999).andExpect(status().isNotFound());
        mockMvc.perform(post("/api/operator/groupbuys/abc/remove").with(as(OPERATOR))).andExpect(status().isBadRequest());
        assertThat(actions()).isEmpty();
    }

    @Test
    void removingACompletedGroupBuyNotifiesKeepsItsEndAndClosesTheCheckSheet() throws Exception {
        long id = seedWithParticipants("COMPLETED");
        mockMvc.perform(get("/api/groupbuys/" + id + "/check-sheet").with(as(ORGANIZER))).andExpect(status().isOk());

        removeAs(OPERATOR, id).andExpect(status().isNoContent());

        assertThat(statusOf(id)).isEqualTo("REMOVED");
        assertThat(endedAt(id)).isEqualTo(utc(ENDED));
        assertThat(removedRecipients()).containsExactly(ORGANIZER, PARTICIPANT, OUTSIDER);
        mockMvc.perform(get("/api/groupbuys/" + id + "/check-sheet").with(as(ORGANIZER))).andExpect(status().isNotFound());
    }

    /** 내리기 전에 받은 완료 알림도 상세(이제 404)로 가지 않는다. 목록과 읽음 응답이 같다. */
    @Test
    void removingACompletedGroupBuyMakesItsEarlierNotificationsUnlinkable() throws Exception {
        long id = seedWithParticipants("COMPLETED");
        jdbc.update("INSERT INTO notification (event_id, recipient_id, type, group_buy_id, group_buy_title, created_at) "
                + "VALUES (UUID(), ?, 'GROUPBUY_COMPLETED', ?, '내릴 공구', ?)", PARTICIPANT, id, utc(ENDED));
        long completed = jdbc.queryForObject(   // LAST_INSERT_ID 는 연결마다라 풀에서 다른 연결을 받으면 0 이다. 고유한 값으로 찾는다
                "SELECT id FROM notification WHERE recipient_id = ? AND group_buy_id = ? AND type = 'GROUPBUY_COMPLETED'", Long.class, PARTICIPANT, id);
        mockMvc.perform(get("/api/notifications").with(as(PARTICIPANT)))
                .andExpect(jsonPath("$.items[0].linkable").value(true));

        removeAs(OPERATOR, id).andExpect(status().isNoContent());

        mockMvc.perform(get("/api/notifications").with(as(PARTICIPANT)))
                .andExpect(jsonPath("$.items[0].type").value("GROUPBUY_REMOVED"))
                .andExpect(jsonPath("$.items[1].id").value(completed))
                .andExpect(jsonPath("$.items[1].linkable").value(false));
        mockMvc.perform(put("/api/notifications/" + completed + "/read").with(as(PARTICIPANT)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.linkable").value(false));
    }

    @Test
    void removingAFailedGroupBuyNotifiesAndKeepsItsEnd() throws Exception {
        long id = seedWithParticipants("FAILED");

        removeAs(OPERATOR, id).andExpect(status().isNoContent());

        assertThat(statusOf(id)).isEqualTo("REMOVED");
        assertThat(endedAt(id)).isEqualTo(utc(ENDED));
        assertThat(removedRecipients()).containsExactly(ORGANIZER, PARTICIPANT, OUTSIDER);
    }

    @Test
    void removingACancelledGroupBuyOnlyLeavesARecord() throws Exception {
        long id = seedWithParticipants("CANCELLED");

        removeAs(OPERATOR, id).andExpect(status().isNoContent());

        assertThat(statusOf(id)).isEqualTo("REMOVED");
        assertThat(endedAt(id)).isEqualTo(utc(ENDED));
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM notification", Integer.class)).isZero();
        assertThat(actions()).singleElement().satisfies(a -> assertThat(a.get("action")).isEqualTo("REMOVE"));
    }

    @Test
    void aWithdrawnParticipantIsNotNotified() throws Exception {
        long id = seedWithParticipants("OPEN");
        jdbc.update("UPDATE member SET withdrawn_at = ? WHERE id = ?", utc(START), OUTSIDER);

        removeAs(OPERATOR, id).andExpect(status().isNoContent());

        assertThat(removedRecipients()).containsExactly(ORGANIZER, PARTICIPANT);
    }

    /** T007: 마감이 지났지만 확정 전인 공구를 내리면 마감 확정이 건드리지 않는다. */
    @Test
    void closingAfterRemovingAnExpiredOpenGroupBuyLeavesItRemovedWithoutFailureNotices() throws Exception {
        long id = groupBuy().status("OPEN").deadline(START.plus(Duration.ofMinutes(30))).quantities(24, 12).insert(jdbc);
        participate(id, ORGANIZER, 9);
        participate(id, PARTICIPANT, 3);
        long control = groupBuy().title("대조").status("OPEN").deadline(START.plus(Duration.ofMinutes(30))).quantities(24, 9)
                .insert(jdbc);
        participate(control, ORGANIZER, 9);

        removeAs(OPERATOR, id).andExpect(status().isNoContent());
        closeService.closeExpired();

        assertThat(statusOf(control)).as("확정이 실제로 돌았다").isEqualTo("FAILED");
        assertThat(statusOf(id)).isEqualTo("REMOVED");
        assertThat(endedAt(id)).isEqualTo(utc(NOW));
        assertThat(jdbc.queryForList("SELECT DISTINCT group_buy_id FROM notification WHERE type = 'GROUPBUY_FAILED'", Long.class))
                .containsExactly(control);
        assertThat(removedRecipients()).containsExactly(ORGANIZER, PARTICIPANT);
    }
}
