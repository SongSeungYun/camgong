package com.camgong.groupbuy.join;

import static com.camgong.support.GroupBuySeed.groupBuy;
import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.time.Instant;
import java.util.function.LongFunction;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import com.camgong.groupbuy.GroupBuyRepository;
import com.camgong.groupbuy.close.GroupBuyCloseService;
import com.camgong.support.GroupBuyBodies;
import tools.jackson.databind.json.JsonMapper;

/**
 * 015 T003: 내린 공구(REMOVED)는 운영자가 아닌 모두에게 취소된 공구와 똑같다(plan 결정 2). 목록·검색·상세·내 활동에서 빠지고,
 * 참여·수량 변경·참여 취소·수정·취소·체크·체크표가 같은 404 다. 게이트 세 개를 모두 보고(하위 클래스가 conditional·optimistic 으로 다시 돈다),
 * 마감 확정 대상도 아니다.
 */
class RemovedHiddenIT extends JoinTestBase {

    @Autowired
    GroupBuyRepository groupBuys;

    @Autowired
    JdbcClient jdbcClient;

    @Autowired
    PlatformTransactionManager transactionManager;

    @Autowired
    GroupBuyCloseService closeService;

    @Autowired
    JsonMapper mapper;

    long cancelled;
    long removed;

    @BeforeEach
    void seed() {
        seedMember(4, "다른학교개설자", "removed.ac.kr");
        cancelled = hidden("CANCELLED", 1);
        removed = hidden("REMOVED", 1);
    }

    /** 참여자 2가 수량 1로 참여해 있는, 모집 중이었던 공구. */
    private long hidden(String status, long organizer) {
        long id = groupBuy().organizer(organizer).title(status + " 공구").status(status).quantities(24, 9).insert(jdbc);
        jdbc.update("INSERT INTO participation (group_buy_id, member_id, quantity, created_at) VALUES (?, ?, 8, ?)",
                id, organizer, java.time.LocalDateTime.of(2026, 10, 27, 0, 0));
        jdbc.update("INSERT INTO participation (group_buy_id, member_id, quantity, created_at) VALUES (?, 2, 1, ?)",
                id, java.time.LocalDateTime.of(2026, 10, 27, 0, 0));
        return id;
    }

    /** 같은 요청을 취소된 공구와 내린 공구에 보내 둘 다 404 이고 본문(instance 제외)이 같은지 본다. */
    private void sameNotFound(String what, LongFunction<org.springframework.test.web.servlet.RequestBuilder> request) throws Exception {
        String a = mockMvc.perform(request.apply(cancelled)).andExpect(status().isNotFound()).andReturn().getResponse()
                .getContentAsString();
        String b = mockMvc.perform(request.apply(removed)).andExpect(status().isNotFound()).andReturn().getResponse()
                .getContentAsString();
        var left = mapper.readTree(a);
        var right = mapper.readTree(b);
        ((tools.jackson.databind.node.ObjectNode) left).remove("instance");
        ((tools.jackson.databind.node.ObjectNode) right).remove("instance");
        assertThat(right).as(what).isEqualTo(left);
    }

    @Test
    void everyWritePathAndTheCheckSheetAnswerTheSame404AsForACancelledGroupBuy() throws Exception {
        String join = GroupBuyBodies.json(body(1, 1200));
        sameNotFound("참여", id -> org.springframework.test.web.servlet.request.MockMvcRequestBuilders
                .post("/api/groupbuys/" + id + "/participations").with(as(OUTSIDER)).contentType(MediaType.APPLICATION_JSON).content(join));
        // 이미 참여한 회원의 재참여: 같은 수량이면 사전 검사 값으로 200 을, 다른 수량이면 사전 검사의 사유 판정을 탄다. 둘 다 404 여야 한다.
        sameNotFound("같은 수량 재참여", id -> org.springframework.test.web.servlet.request.MockMvcRequestBuilders
                .post("/api/groupbuys/" + id + "/participations").with(as(PARTICIPANT)).contentType(MediaType.APPLICATION_JSON).content(join));
        sameNotFound("다른 수량 재참여", id -> org.springframework.test.web.servlet.request.MockMvcRequestBuilders
                .post("/api/groupbuys/" + id + "/participations").with(as(PARTICIPANT)).contentType(MediaType.APPLICATION_JSON)
                .content(GroupBuyBodies.json(body(2, 1200))));
        sameNotFound("같은 수량 변경", id -> put("/api/groupbuys/" + id + "/participations/me").with(as(PARTICIPANT))
                .contentType(MediaType.APPLICATION_JSON).content(join));
        sameNotFound("수량 변경", id -> put("/api/groupbuys/" + id + "/participations/me").with(as(PARTICIPANT))
                .contentType(MediaType.APPLICATION_JSON).content(GroupBuyBodies.json(body(2, 1200))));
        sameNotFound("참여 취소", id -> org.springframework.test.web.servlet.request.MockMvcRequestBuilders
                .delete("/api/groupbuys/" + id + "/participations/me").with(as(PARTICIPANT)));
        sameNotFound("수정", id -> put("/api/groupbuys/" + id).with(as(ORGANIZER)).contentType(MediaType.APPLICATION_JSON)
                .content(GroupBuyBodies.json(GroupBuyBodies.valid())));
        sameNotFound("취소", id -> org.springframework.test.web.servlet.request.MockMvcRequestBuilders
                .post("/api/groupbuys/" + id + "/cancel").with(as(ORGANIZER)));
        sameNotFound("입금 체크", id -> put("/api/groupbuys/" + id + "/participations/2/payment").with(as(ORGANIZER))
                .contentType(MediaType.APPLICATION_JSON).content("{\"confirmed\":true}"));
        sameNotFound("수령 체크", id -> put("/api/groupbuys/" + id + "/participations/2/receipt").with(as(ORGANIZER))
                .contentType(MediaType.APPLICATION_JSON).content("{\"confirmed\":true}"));
        sameNotFound("체크표", id -> get("/api/groupbuys/" + id + "/check-sheet").with(as(ORGANIZER)));
        sameNotFound("상세(개설자)", id -> get("/api/groupbuys/" + id).with(as(ORGANIZER)));
        sameNotFound("상세(참여자)", id -> get("/api/groupbuys/" + id).with(as(PARTICIPANT)));

        assertThat(statusOf(removed)).isEqualTo("REMOVED");
        assertThat(jdbc.queryForObject("SELECT secured_quantity FROM group_buy WHERE id = ?", Integer.class, removed)).isEqualTo(9);
        assertThat(jdbc.queryForList("SELECT quantity FROM participation WHERE group_buy_id = ? ORDER BY member_id", Integer.class,
                removed)).containsExactly(8, 1);
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM participation WHERE group_buy_id = ? AND paid_at IS NOT NULL",
                Integer.class, removed)).isZero();
    }

    /** 완료였다가 내린 공구: 체크 경로가 "완료인지"를 숨김보다 먼저 보면 404 가 아니라 200 이 된다. */
    @Test
    void aGroupBuyRemovedAfterCompletionIsMissingForTheCheckSheetAndDetail() throws Exception {
        long completedThenRemoved = groupBuy().title("완료 뒤 내림").status("REMOVED").quantities(10, 10).insert(jdbc);
        jdbc.update("INSERT INTO participation (group_buy_id, member_id, quantity, created_at) VALUES (?, 1, 9, ?), (?, 2, 1, ?)",
                completedThenRemoved, java.time.LocalDateTime.of(2026, 10, 27, 0, 0), completedThenRemoved,
                java.time.LocalDateTime.of(2026, 10, 27, 0, 0));
        mockMvc.perform(get("/api/groupbuys/" + completedThenRemoved + "/check-sheet").with(as(ORGANIZER)))
                .andExpect(status().isNotFound());
        mockMvc.perform(put("/api/groupbuys/" + completedThenRemoved + "/participations/2/payment").with(as(ORGANIZER))
                .contentType(MediaType.APPLICATION_JSON).content("{\"confirmed\":true}")).andExpect(status().isNotFound());
        mockMvc.perform(get("/api/groupbuys/" + completedThenRemoved).with(as(PARTICIPANT))).andExpect(status().isNotFound());
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM participation WHERE group_buy_id = ? AND paid_at IS NOT NULL",
                Integer.class, completedThenRemoved)).isZero();
    }

    @Test
    void listsSearchesSchoolSearchAndMyActivityLeaveItOut() throws Exception {
        long other = hidden("REMOVED", 4);         // 내린 공구만 있는 학교
        long visible = groupBuy().title("보이는 공구").insert(jdbc);
        jdbc.update("INSERT INTO participation (group_buy_id, member_id, quantity, created_at) VALUES (?, 1, 9, ?)",
                visible, java.time.LocalDateTime.of(2026, 10, 27, 0, 0));
        for (String status : new String[] { "OPEN", "PENDING_CLOSE", "COMPLETED", "FAILED" }) {
            mockMvc.perform(get("/api/groupbuys").param("status", status)).andExpect(status().isOk())
                    .andExpect(jsonPath("$.items[?(@.id == " + removed + ")]").isEmpty())
                    .andExpect(jsonPath("$.items[?(@.id == " + other + ")]").isEmpty());
            mockMvc.perform(get("/api/groupbuys").param("status", status).param("q", "REMOVED").with(as(PARTICIPANT)))
                    .andExpect(status().isOk()).andExpect(jsonPath("$.items").isEmpty());
        }
        mockMvc.perform(get("/api/groupbuys").with(as(PARTICIPANT))).andExpect(status().isOk())
                .andExpect(jsonPath("$.items[*].id").value(org.hamcrest.Matchers.contains((int) visible)));
        mockMvc.perform(get("/api/schools").param("q", "removed")).andExpect(status().isOk())
                .andExpect(jsonPath("$.items").isEmpty());
        for (String role : new String[] { "organizer", "participant" }) {
            mockMvc.perform(get("/api/me/groupbuys").param("role", role).with(as(ORGANIZER))).andExpect(status().isOk())
                    .andExpect(jsonPath("$.items[*].id").value(org.hamcrest.Matchers.contains((int) visible)));
        }
        mockMvc.perform(get("/api/me/groupbuys").param("role", "participant").with(as(PARTICIPANT))).andExpect(status().isOk())
                .andExpect(jsonPath("$.items").isEmpty());
    }

    @Test
    void eachQuantityGateTreatsARemovedGroupBuyAsMissing() {
        TransactionTemplate tx = new TransactionTemplate(transactionManager);
        Instant now = clock.instant();
        QuantityGate[] gates = { new PessimisticQuantityGate(groupBuys, clock), new OptimisticQuantityGate(groupBuys, clock),
                new ConditionalUpdateQuantityGate(jdbcClient, clock) };
        for (QuantityGate gate : gates) {
            for (int delta : new int[] { 1, -1 }) {
                GateResult r = tx.execute(s -> gate.reserve(removed, delta, delta > 0 ? 1200 : null, now));
                assertThat(r.outcome()).as(gate.getClass().getSimpleName() + " delta=" + delta)
                        .isEqualTo(GateResult.Outcome.NOT_FOUND);
            }
        }
        assertThat(secured(removed)).isEqualTo(9);
    }

    @Test
    void aRemovedGroupBuyPastItsDeadlineIsNotClosed() {
        jdbc.update("UPDATE group_buy SET deadline = ? WHERE id = ?", java.time.LocalDateTime.of(2026, 10, 26, 0, 0), removed);
        closeService.closeExpired();
        assertThat(statusOf(removed)).isEqualTo("REMOVED");
        assertThat(events.failed()).isEmpty();
    }
}
