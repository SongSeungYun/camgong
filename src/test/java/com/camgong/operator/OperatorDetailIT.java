package com.camgong.operator;

import static com.camgong.support.GroupBuySeed.groupBuy;
import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.contains;
import static org.hamcrest.Matchers.nullValue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.time.LocalDateTime;
import java.time.ZoneOffset;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.ResultActions;

import com.camgong.support.IntegrationTestBase;

/** 015 T009: 운영자의 상세 보기(plan 결정 5). 운영자(example.ac.kr)는 시드 공구(school.ac.kr)와 학교가 다르다. */
class OperatorDetailIT extends IntegrationTestBase {

    private static final String CHAT = "https://open.kakao.com/o/abc";   // GroupBuySeed 의 오픈채팅 링크

    @BeforeEach
    void seed() {
        seedOperator();
    }

    private long seeded(long organizer, String status) {
        long id = groupBuy().organizer(organizer).status(status).quantities(24, 12).insert(jdbc);
        participate(id, organizer, 9);
        participate(id, PARTICIPANT, 3);
        return id;
    }

    private void participate(long groupBuyId, long memberId, int quantity) {
        jdbc.update("INSERT INTO participation (group_buy_id, member_id, quantity, created_at) VALUES (?, ?, ?, ?)",
                groupBuyId, memberId, quantity, LocalDateTime.ofInstant(START, ZoneOffset.UTC));
    }

    private ResultActions detail(long requester, long id) throws Exception {
        return mockMvc.perform(get("/api/groupbuys/" + id).with(as(requester)));
    }

    @Test
    void theOperatorSeesAnotherSchoolsGroupBuyWithItsOpenChatButNoRoster() throws Exception {
        long id = seeded(ORGANIZER, "OPEN");
        detail(OPERATOR, id)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("OPEN"))
                .andExpect(jsonPath("$.isOrganizer").value(false))
                .andExpect(jsonPath("$.openChatUrl").value(CHAT))
                .andExpect(jsonPath("$.participants").value(nullValue()))
                .andExpect(jsonPath("$.organizerStatus").value("ACTIVE"));
    }

    @Test
    void theOperatorSeesCancelledAndRemovedGroupBuysWithTheirStatus() throws Exception {
        long cancelled = seeded(ORGANIZER, "CANCELLED");
        long removed = seeded(ORGANIZER, "REMOVED");
        long failed = seeded(ORGANIZER, "FAILED");
        detail(OPERATOR, cancelled).andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("CANCELLED"))
                .andExpect(jsonPath("$.openChatUrl").value(CHAT));
        detail(OPERATOR, removed).andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("REMOVED"))
                .andExpect(jsonPath("$.openChatUrl").value(CHAT));
        detail(OPERATOR, failed).andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("FAILED"))
                .andExpect(jsonPath("$.openChatUrl").value(CHAT));   // 개설자에게도 숨기는 실패 공구여도 운영자에게는 준다
    }

    @Test
    void organizerStatusTellsBlockedAndWithdrawnOrganizers() throws Exception {
        long blocked = seeded(ORGANIZER, "OPEN");
        jdbc.update("UPDATE member SET blocked_at = NOW(6) WHERE id = ?", ORGANIZER);
        long withdrawn = seeded(OUTSIDER, "COMPLETED");
        jdbc.update("UPDATE member SET withdrawn_at = NOW(6) WHERE id = ?", OUTSIDER);

        detail(OPERATOR, blocked).andExpect(status().isOk()).andExpect(jsonPath("$.organizerStatus").value("BLOCKED"));
        detail(OPERATOR, withdrawn).andExpect(status().isOk()).andExpect(jsonPath("$.organizerStatus").value("WITHDRAWN"));
    }

    @Test
    void theRosterIsShownOnlyWhenTheOperatorIsTheOrganizer() throws Exception {
        long own = seeded(OPERATOR, "OPEN");
        detail(OPERATOR, own)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.isOrganizer").value(true))
                .andExpect(jsonPath("$.participants.length()").value(2))
                .andExpect(jsonPath("$.organizerStatus").value("ACTIVE"));
    }

    @Test
    void ordinaryMembersGetNoOrganizerStatusAndCannotSeeARemovedGroupBuy() throws Exception {
        long open = seeded(ORGANIZER, "OPEN");
        long removed = seeded(ORGANIZER, "REMOVED");
        detail(PARTICIPANT, open).andExpect(status().isOk()).andExpect(jsonPath("$.organizerStatus").value(nullValue()));
        detail(ORGANIZER, open).andExpect(status().isOk()).andExpect(jsonPath("$.organizerStatus").value(nullValue()));
        detail(ORGANIZER, removed).andExpect(status().isNotFound());
        detail(PARTICIPANT, removed).andExpect(status().isNotFound());
    }

    @Test
    void theOperatorJoinsOnlyInTheirOwnSchool() throws Exception {
        // 015 FR-003: 운영자 예외는 보기뿐이다. 참여·수량 변경·참여 취소는 009 규칙대로 다른 학교 공구가 없는 공구다.
        // title 까지 본다: 운영자는 참여 행이 없어 학교 검사를 건너뛰어도 수량 변경·취소가 PARTICIPATION_NOT_FOUND 404 가 된다.
        long id = seeded(ORGANIZER, "OPEN");
        String join = "{\"quantity\":1,\"expectedUnitPrice\":1200}";
        mockMvc.perform(post("/api/groupbuys/" + id + "/participations").with(as(OPERATOR))
                .contentType(MediaType.APPLICATION_JSON).content(join))
                .andExpect(status().isNotFound()).andExpect(jsonPath("$.title").value("Not Found"));
        mockMvc.perform(put("/api/groupbuys/" + id + "/participations/me").with(as(OPERATOR))
                .contentType(MediaType.APPLICATION_JSON).content(join))
                .andExpect(status().isNotFound()).andExpect(jsonPath("$.title").value("Not Found"));
        mockMvc.perform(delete("/api/groupbuys/" + id + "/participations/me").with(as(OPERATOR)))
                .andExpect(status().isNotFound()).andExpect(jsonPath("$.title").value("Not Found"));

        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM participation WHERE member_id = ?", Integer.class, OPERATOR)).isZero();
        assertThat(jdbc.queryForObject("SELECT secured_quantity FROM group_buy WHERE id = ?", Integer.class, id)).isEqualTo(12);
    }

    @Test
    void theOperatorsListIsTheirOwnSchoolLikeAnyMember() throws Exception {
        seeded(ORGANIZER, "OPEN");
        long own = seeded(OPERATOR, "OPEN");
        mockMvc.perform(get("/api/groupbuys").with(as(OPERATOR))).andExpect(status().isOk())
                .andExpect(jsonPath("$.items[*].id", contains((int) own)));
        mockMvc.perform(get("/api/groupbuys?school=" + SCHOOL).with(as(OPERATOR))).andExpect(status().isOk())
                .andExpect(jsonPath("$.items[*].id", contains((int) own)));
    }

    @Test
    void theListRejectsTheHiddenStatuses() throws Exception {
        for (String s : new String[] { "REMOVED", "CANCELLED" }) {
            mockMvc.perform(get("/api/groupbuys?status=" + s))
                    .andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.errors[0].field").value("status"));
            mockMvc.perform(get("/api/groupbuys?status=" + s).with(as(OPERATOR)))
                    .andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.errors[0].field").value("status"));
        }
    }
}
