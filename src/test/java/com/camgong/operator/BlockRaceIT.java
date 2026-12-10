package com.camgong.operator;

import static com.camgong.support.GroupBuySeed.groupBuy;
import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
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
import com.camgong.support.GroupBuyBodies;
import com.camgong.support.IntegrationTestBase;

/**
 * 015 T013: 막기와 그 회원의 새 개설이 겹칠 때(plan 결정 6, FR-009). 개설은 회원 행을 FOR SHARE 로, 막기는 FOR UPDATE 로 잡으므로 차례로
 * 처리된다: 막기가 먼저면 개설이 401, 개설이 먼저면 막기가 그 새 공구까지 내린다. 어느 쪽이든 막힌 회원의 모집 중 공구는 남지 않는다.
 */
class BlockRaceIT extends IntegrationTestBase {

    private static final int REPEAT = Integer.getInteger("race.repeat", 20) * 5;   // 기본 100회

    @Autowired
    DataSource dataSource;

    @BeforeEach
    void operator() {
        seedOperator();
    }

    /** 경쟁하는 요청은 미리 넣은 세션 쿠키를 보낸다(as() 가 요청 스레드에서 회원 행 잠금을 기다리지 않게, WithdrawRaceIT 와 같다). */
    private Cookie session(long member) {
        LocalDateTime now = LocalDateTime.ofInstant(clock.instant(), ZoneOffset.UTC);
        jdbc.update("INSERT INTO login_session (token_hash, member_id, created_at, last_used_at) VALUES (SHA2(?, 256), ?, ?, ?) "
                + "AS new ON DUPLICATE KEY UPDATE last_used_at = new.last_used_at", "race-" + member, member, now, now);
        return new Cookie("camgong_session", "race-" + member);
    }

    private int block(long groupBuyId) throws Exception {
        return mockMvc.perform(post("/api/operator/groupbuys/" + groupBuyId + "/organizer/block")
                .cookie(new Cookie("camgong_session", "race-" + OPERATOR))).andReturn().getResponse().getStatus();
    }

    private int open(long member, int n) throws Exception {
        Map<String, Object> body = GroupBuyBodies.with(GroupBuyBodies.valid(), "title", "경쟁 " + n);
        return mockMvc.perform(post("/api/groupbuys").cookie(new Cookie("camgong_session", "race-" + member))
                .contentType(MediaType.APPLICATION_JSON).content(GroupBuyBodies.json(body))).andReturn().getResponse().getStatus();
    }

    private int join(long member, long groupBuyId) throws Exception {
        return mockMvc.perform(post("/api/groupbuys/" + groupBuyId + "/participations").cookie(new Cookie("camgong_session", "race-" + member))
                .contentType(MediaType.APPLICATION_JSON).content("{\"quantity\":1,\"expectedUnitPrice\":1200}"))
                .andReturn().getResponse().getStatus();
    }

    /** 막힌 회원이 연 OPEN 공구 수. 0 이어야 한다. */
    private int blockedButOpen() {
        return jdbc.queryForObject("SELECT COUNT(*) FROM group_buy g JOIN member m ON m.id = g.organizer_id "
                + "WHERE m.blocked_at IS NOT NULL AND g.status = 'OPEN'", Integer.class);
    }

    /** 막을 근거 공구(끝난 공구)를 가진 로그인 회원. */
    private long memberWithABasis(long member) {
        seedLoginMember(member, "b" + member + "@school.ac.kr", "막기경쟁" + member, "password1");
        session(member);
        return groupBuy().organizer(member).status("COMPLETED").quantities(24, 24).insert(jdbc);
    }

    @Test
    void blockRacingANewGroupBuyNeverLeavesAnOpenGroupBuyOfABlockedMember() throws Exception {
        session(OPERATOR);
        long deadlocksBefore = deadlocks();
        List<String> outcomes = new ArrayList<>();
        for (int i = 0; i < REPEAT; i++) {
            long member = 1000 + i;
            int n = i;
            long basis = memberWithABasis(member);
            List<Callable<Integer>> calls = List.of(() -> {
                Thread.sleep(ThreadLocalRandom.current().nextInt(3));
                return block(basis);
            }, () -> {
                Thread.sleep(ThreadLocalRandom.current().nextInt(3));
                return open(member, n);
            });
            List<Integer> s = Concurrent.all(calls);
            assertThat(s.get(0)).as("막기, 반복 %d", i).isEqualTo(204);
            assertThat(s.get(1)).as("개설, 반복 %d", i).isIn(201, 401);
            String status = jdbc.queryForObject("SELECT COALESCE(MAX(status), 'NONE') FROM group_buy WHERE organizer_id = ? "
                    + "AND id <> ?", String.class, member, basis);
            assertThat(status).as("반복 %d", i).isEqualTo(s.get(1) == 201 ? "REMOVED" : "NONE");
            outcomes.add(s.get(1) == 201 ? "opened-then-removed" : "blocked-then-open-401");
        }
        assertThat(blockedButOpen()).isZero();
        assertThat(deadlocks()).isEqualTo(deadlocksBefore);
        System.out.println("block/open outcomes: " + outcomes.stream().distinct().map(o -> o + "=" +
                outcomes.stream().filter(o::equals).count()).toList());
    }

    /** 개설이 회원 행을 공유 잠금으로 잡고 공구를 넣는 동안 온 막기는 기다렸다가, 그 새 공구까지 내린다(잠금 읽기). */
    @Test
    void aBlockArrivingWhileANewGroupBuyHoldsTheMemberRowRemovesIt() throws Exception {
        session(OPERATOR);
        long basis = memberWithABasis(40);
        long fresh;
        CompletableFuture<Integer> blocking;
        try (var c = dataSource.getConnection()) {
            c.setAutoCommit(false);
            c.createStatement().executeQuery("SELECT withdrawn_at FROM member WHERE id = 40 FOR SHARE").close();
            fresh = groupBuy().organizer(40).title("막 연 공구").insert(new org.springframework.jdbc.core.JdbcTemplate(
                    new org.springframework.jdbc.datasource.SingleConnectionDataSource(c, true)));
            blocking = CompletableFuture.supplyAsync(() -> call(() -> block(basis)));
            awaitLockWait(5000);
            c.commit();
        }
        assertThat(blocking.get()).isEqualTo(204);
        assertThat(jdbc.queryForObject("SELECT status FROM group_buy WHERE id = ?", String.class, fresh)).isEqualTo("REMOVED");
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM operator_action WHERE action = 'REMOVE' AND group_buy_id = ?",
                Integer.class, fresh)).isOne();
    }

    /** 막기가 회원 행을 잡고 있는 동안 온 새 개설은 기다렸다가, 막기가 커밋되면 401 이다(개설 쪽 lockShared). */
    @Test
    void aNewGroupBuyArrivingWhileABlockHoldsTheMemberRowWaitsAndIsRejected() throws Exception {
        seedLoginMember(41, "x41@school.ac.kr", "개설기다림", "password1");
        session(41);
        CompletableFuture<Integer> opening;
        try (var c = dataSource.getConnection()) {
            c.setAutoCommit(false);
            c.createStatement().executeQuery("SELECT id FROM member WHERE id = 41 FOR UPDATE").close();
            c.createStatement().executeUpdate("UPDATE member SET blocked_at = NOW(6) WHERE id = 41");
            opening = CompletableFuture.supplyAsync(() -> call(() -> open(41, 0)));
            awaitLockWait(5000);
            c.commit();
        }
        assertThat(opening.get()).isEqualTo(401);
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM group_buy WHERE organizer_id = 41", Integer.class)).isZero();
    }

    /** 같은 경쟁에서 새 참여도 lockShared 로 막힌다. */
    @Test
    void aJoinArrivingWhileABlockHoldsTheMemberRowWaitsAndIsRejected() throws Exception {
        long groupBuyId = groupBuy().quantities(100, 9).insert(jdbc);
        seedLoginMember(42, "x42@school.ac.kr", "참여기다림", "password1");
        session(42);
        CompletableFuture<Integer> joining;
        try (var c = dataSource.getConnection()) {
            c.setAutoCommit(false);
            c.createStatement().executeQuery("SELECT id FROM member WHERE id = 42 FOR UPDATE").close();
            c.createStatement().executeUpdate("UPDATE member SET blocked_at = NOW(6) WHERE id = 42");
            joining = CompletableFuture.supplyAsync(() -> call(() -> join(42, groupBuyId)));
            awaitLockWait(5000);
            c.commit();
        }
        assertThat(joining.get()).isEqualTo(401);
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM participation WHERE member_id = 42", Integer.class)).isZero();
    }

    /** 필터와 비밀번호 확인을 지난 탈퇴가 막기에 잡힌 회원 행을 기다렸다면, 막기가 커밋된 뒤 401 이다(막힌 회원은 풀린 뒤에만 탈퇴한다). */
    @Test
    void aWithdrawalArrivingWhileABlockHoldsTheMemberRowIsRejected() throws Exception {
        seedLoginMember(45, "x45@school.ac.kr", "탈퇴기다림", "password1");
        session(45);
        CompletableFuture<Integer> withdrawing;
        try (var c = dataSource.getConnection()) {
            c.setAutoCommit(false);
            c.createStatement().executeQuery("SELECT id FROM member WHERE id = 45 FOR UPDATE").close();
            c.createStatement().executeUpdate("UPDATE member SET blocked_at = NOW(6) WHERE id = 45");
            withdrawing = CompletableFuture.supplyAsync(() -> call(() -> mockMvc.perform(post("/api/auth/withdraw")
                    .cookie(new Cookie("camgong_session", "race-45")).contentType(MediaType.APPLICATION_JSON)
                    .content("{\"password\":\"password1\"}")).andReturn().getResponse().getStatus()));
            awaitLockWait(5000);
            c.commit();
        }
        assertThat(withdrawing.get()).isEqualTo(401);
        assertThat(jdbc.queryForObject("SELECT withdrawn_at IS NULL FROM member WHERE id = 45", Boolean.class)).isTrue();
    }

    /** 같은 회원을 두 번 동시에 막아도 기록은 한 줄이다: 둘 다 회원 행을 FOR UPDATE 로 잡고, 뒤에 온 쪽은 이미 막힘을 보고 끝낸다. */
    @Test
    void twoBlocksAtOnceLeaveOneRecord() throws Exception {
        session(OPERATOR);
        long basis = memberWithABasis(44);
        CompletableFuture<Integer> first;
        CompletableFuture<Integer> second;
        try (var c = dataSource.getConnection()) {
            c.setAutoCommit(false);
            c.createStatement().executeQuery("SELECT id FROM member WHERE id = 44 FOR UPDATE").close();
            first = CompletableFuture.supplyAsync(() -> call(() -> block(basis)));
            second = CompletableFuture.supplyAsync(() -> call(() -> block(basis)));
            awaitLockWaits(2, 5000);
            c.commit();
        }
        assertThat(first.get()).isEqualTo(204);
        assertThat(second.get()).isEqualTo(204);
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM operator_action WHERE action = 'BLOCK'", Integer.class)).isOne();
    }

    /** 막힌 뒤 남은 세션으로 보낸 새 개설과 새 참여는 401 이다. */
    @Test
    void afterBlockingNewGroupBuysAndJoinsAreUnauthenticated() throws Exception {
        session(OPERATOR);
        long basis = memberWithABasis(43);
        long other = groupBuy().quantities(100, 9).insert(jdbc);
        assertThat(block(basis)).isEqualTo(204);
        session(43);                                                  // 커밋 뒤 삭제에서 빠진 세션

        assertThat(open(43, 0)).isEqualTo(401);
        session(43);
        assertThat(join(43, other)).isEqualTo(401);
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM group_buy WHERE organizer_id = 43", Integer.class)).isOne();
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM participation WHERE member_id = 43", Integer.class)).isZero();
    }

    private static int call(Callable<Integer> c) {
        try {
            return c.call();
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }
}
