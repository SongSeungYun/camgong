package com.camgong.operator;

import static com.camgong.support.GroupBuySeed.groupBuy;
import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ThreadLocalRandom;

import javax.sql.DataSource;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;

import jakarta.servlet.http.Cookie;

import com.camgong.support.Concurrent;
import com.camgong.support.IntegrationTestBase;

/**
 * 015 T008: 마지막 수량 참여와 내리기가 겹칠 때(plan 결정 4). 둘 다 공구 행을 FOR UPDATE 로 잡으므로 차례로 처리되고, 결과는 둘 중 하나다.
 * - 참여가 먼저: 완료(COMPLETED)된 뒤 내려진다. 완료 알림과 내림 알림이 모두에게 간다.
 * - 내리기가 먼저: 참여가 404 다. 내림 알림만 기존 참여자에게 간다.
 */
class RemoveRaceIT extends IntegrationTestBase {

    private static final int REPEAT = Integer.getInteger("race.repeat", 20) * 5;   // 기본 100회

    @Autowired
    DataSource dataSource;

    /** 경쟁하는 요청은 미리 넣은 세션 쿠키를 보낸다(as() 가 요청 스레드에서 DB 를 만지지 않게). */
    @BeforeEach
    void sessions() {
        seedOperator();
        for (long member : new long[] { PARTICIPANT, OPERATOR }) {
            LocalDateTime now = LocalDateTime.ofInstant(clock.instant(), ZoneOffset.UTC);
            jdbc.update("INSERT INTO login_session (token_hash, member_id, created_at, last_used_at) VALUES (SHA2(?, 256), ?, ?, ?)",
                    "race-" + member, member, now, now);
        }
    }

    private static Cookie cookie(long member) {
        return new Cookie("camgong_session", "race-" + member);
    }

    /** 남은 수량 1: 총 10, 개설자 9. */
    private long lastOneLeft() {
        long id = groupBuy().quantities(10, 9).insert(jdbc);
        jdbc.update("INSERT INTO participation (group_buy_id, member_id, quantity, created_at) VALUES (?, ?, 9, ?)", id, ORGANIZER,
                LocalDateTime.ofInstant(START, ZoneOffset.UTC));
        return id;
    }

    private int join(long id) throws Exception {
        return mockMvc.perform(post("/api/groupbuys/" + id + "/participations").cookie(cookie(PARTICIPANT))
                .contentType(MediaType.APPLICATION_JSON).content("{\"quantity\":1,\"expectedUnitPrice\":1200}"))
                .andReturn().getResponse().getStatus();
    }

    private int remove(long id) throws Exception {
        return mockMvc.perform(post("/api/operator/groupbuys/" + id + "/remove").cookie(cookie(OPERATOR)))
                .andReturn().getResponse().getStatus();
    }

    private List<Long> recipients(long id, String type) {
        return jdbc.queryForList("SELECT recipient_id FROM notification WHERE group_buy_id = ? AND type = ? ORDER BY recipient_id",
                Long.class, id, type);
    }

    /** 두 결과 중 하나인지와 I1·I2 를 확인하고 결과 이름을 돌려준다. */
    private String verify(long id, int join, int remove) {
        assertThat(remove).as("내리기").isEqualTo(204);
        assertThat(jdbc.queryForObject("SELECT status FROM group_buy WHERE id = ?", String.class, id)).isEqualTo("REMOVED");
        assertThat(jdbc.queryForObject("SELECT ended_at IS NOT NULL FROM group_buy WHERE id = ?", Boolean.class, id)).isTrue();
        int secured = jdbc.queryForObject("SELECT secured_quantity FROM group_buy WHERE id = ?", Integer.class, id);
        int sum = jdbc.queryForObject("SELECT SUM(quantity) FROM participation WHERE group_buy_id = ?", Integer.class, id);
        assertThat(secured).as("I1").isEqualTo(sum);
        assertThat(secured).as("I2").isBetween(1, 10);
        if (join == 201) {
            assertThat(secured).isEqualTo(10);
            assertThat(recipients(id, "GROUPBUY_COMPLETED")).containsExactly(ORGANIZER, PARTICIPANT);
            assertThat(recipients(id, "GROUPBUY_REMOVED")).containsExactly(ORGANIZER, PARTICIPANT);
            return "completed-then-removed";
        }
        assertThat(join).as("참여").isEqualTo(404);
        assertThat(secured).isEqualTo(9);
        assertThat(recipients(id, "GROUPBUY_COMPLETED")).isEmpty();
        assertThat(recipients(id, "GROUPBUY_REMOVED")).containsExactly(ORGANIZER);
        return "removed-then-join-404";
    }

    @Test
    void theLastJoinRacingARemovalEndsInOneOfTwoOutcomes() throws Exception {
        List<String> outcomes = new ArrayList<>();
        for (int i = 0; i < REPEAT; i++) {
            long id = lastOneLeft();
            List<Callable<Integer>> calls = List.of(() -> {
                Thread.sleep(ThreadLocalRandom.current().nextInt(3));
                return join(id);
            }, () -> {
                Thread.sleep(ThreadLocalRandom.current().nextInt(3));
                return remove(id);
            });
            List<Integer> s = Concurrent.all(calls);
            outcomes.add(verify(id, s.get(0), s.get(1)));
        }
        System.out.println("join/remove outcomes: " + outcomes.stream().distinct().map(o -> o + "=" +
                outcomes.stream().filter(o::equals).count()).toList());
    }

    /**
     * 공구 행을 잡아 둔 채 두 요청을 차례로 보내, 둘 다 그 행에서 막힌 것을 확인한 뒤 푼다. 둘은 겹친 채 하나씩 처리된다. 먼저 줄 선 쪽이 먼저
     * 락을 받는다(InnoDB 는 같은 무게면 오래 기다린 쪽부터 준다). 그래서 두 결과를 각각 확정적으로 만든다.
     */
    @Test
    void aJoinQueuedFirstCompletesThenTheRemovalFollows() throws Exception {
        assertThat(overlap(true)).isEqualTo("completed-then-removed");
    }

    @Test
    void aRemovalQueuedFirstMakesTheWaitingJoinNotFound() throws Exception {
        assertThat(overlap(false)).isEqualTo("removed-then-join-404");
    }

    private String overlap(boolean joinFirst) throws Exception {
        long id = lastOneLeft();
        CompletableFuture<Integer> joining;
        CompletableFuture<Integer> removing;
        try (var c = dataSource.getConnection()) {
            c.setAutoCommit(false);
            c.createStatement().executeQuery("SELECT id FROM group_buy WHERE id = " + id + " FOR UPDATE").close();
            if (joinFirst) {
                joining = CompletableFuture.supplyAsync(() -> call(() -> join(id)));
                awaitLockWait(5000);
                removing = CompletableFuture.supplyAsync(() -> call(() -> remove(id)));
            } else {
                removing = CompletableFuture.supplyAsync(() -> call(() -> remove(id)));
                awaitLockWait(5000);
                joining = CompletableFuture.supplyAsync(() -> call(() -> join(id)));
            }
            awaitLockWaits(2, 5000);
            c.commit();
        }
        return verify(id, joining.get(), removing.get());
    }

    private static int call(Callable<Integer> c) {
        try {
            return c.call();
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }
}
