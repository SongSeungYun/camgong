package com.camgong.operator;

import java.time.Clock;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.UUID;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

import com.camgong.auth.Keys;
import com.camgong.common.ApiException;
import com.camgong.groupbuy.GroupBuy;
import com.camgong.groupbuy.GroupBuyEvents.GroupBuyRemoved;
import com.camgong.groupbuy.GroupBuyRepository;
import com.camgong.groupbuy.GroupBuyStatus;
import com.camgong.groupbuy.Participation;
import com.camgong.groupbuy.ParticipationRepository;

/** 운영 행동(015). 행동과 운영 기록은 같은 트랜잭션에 남는다(plan 결정 7). */
@Service
class OperatorService {

    private static final Logger log = LoggerFactory.getLogger(OperatorService.class);

    /**
     * 막을 회원의 OPEN 공구(마감 확정 대기 포함). 인덱스를 고정한다: 작은 테이블에서 한 회원이 대부분을 열었으면 옵티마이저가 PRIMARY 전체 훑기를,
     * 아니면 상태 인덱스를 고를 수 있고, REPEATABLE READ 에서 훑은 행마다 X 잠금이 걸려 다른 회원의 006 체크·마지막 수량 참여와 교착한다
     * (010 탈퇴의 설명 비우기와 같다). 고정하면 이 회원의 행과 그 뒤 간격만 잠근다. 테스트가 실행 계획(EXPLAIN)을 확인한다.
     */
    static final String OPEN_OF_ORGANIZER =
            "SELECT id FROM group_buy FORCE INDEX (idx_group_buy_organizer_id) WHERE organizer_id = :id AND status = 'OPEN' FOR UPDATE";

    private final GroupBuyRepository groupBuys;
    private final ParticipationRepository participations;
    private final ApplicationEventPublisher events;
    private final JdbcClient jdbc;
    private final Clock clock;
    private final TransactionTemplate tx;

    OperatorService(GroupBuyRepository groupBuys, ParticipationRepository participations, ApplicationEventPublisher events,
            JdbcClient jdbc, Clock clock, PlatformTransactionManager transactionManager) {
        this.groupBuys = groupBuys;
        this.participations = participations;
        this.events = events;
        this.jdbc = jdbc;
        this.clock = clock;
        this.tx = new TransactionTemplate(transactionManager);
    }

    /**
     * 내리기(plan 결정 4). 잠금 순서는 공구 X → 참여 X 로 001 취소와 같다. 마지막 수량 참여도 같은 공구 행을 FOR UPDATE 로 잡으므로 둘은 차례로
     * 처리된다: 참여가 먼저면 완료된 뒤 내려지고, 내리기가 먼저면 게이트가 숨김으로 404 를 준다.
     */
    @Transactional
    public void remove(Long operatorId, Long id) {
        GroupBuy g = groupBuys.findByIdForUpdate(id)                         // 학교·숨김과 상관없이 id 로 찾는다
                .orElseThrow(OperatorService::groupBuyNotFound);
        removeLocked(operatorId, g, Instant.now(clock));
    }

    /** 잠근 공구를 내린다. 이미 내렸으면 기록·알림 없이 끝낸다(멱등). */
    private void removeLocked(Long operatorId, GroupBuy g, Instant now) {
        if (g.getStatus() == GroupBuyStatus.REMOVED) {
            return;
        }
        boolean wasCancelled = g.getStatus() == GroupBuyStatus.CANCELLED;
        g.remove(now);

        List<Long> everyone = participations.findLockedByGroupBuyId(g.getId()).stream().map(Participation::getMemberId).toList();
        if (!wasCancelled && !everyone.isEmpty()) {                          // 취소 때 이미 알렸다
            events.publishEvent(new GroupBuyRemoved(UUID.randomUUID().toString(), g.getId(), g.getTitle(), everyone));
        }
        record(operatorId, "REMOVE", g.getId(), null, now);
    }

    /**
     * 막기(plan 결정 6). 잠금 순서는 회원 X → 공구 X → 참여 X 로 010 탈퇴와 같다. 새 개설·참여는 첫 문장에서 같은 회원 행을 FOR SHARE 로
     * 잡으므로(ActiveMember) 겹치면 차례로 처리된다: 막기가 먼저면 그쪽이 401, 개설이 먼저면 아래 잠금 읽기가 새 공구를 보고 함께 내린다.
     * 세션은 탈퇴처럼 커밋 뒤에 지운다. 실패해도 AuthFilter 가 막힌 회원의 세션을 받지 않는다.
     */
    public void block(Long operatorId, Long id) {
        Long blocked = tx.execute(s -> {
            long memberId = organizerOf(id);
            if (memberId == operatorId) {
                throw new ApiException(HttpStatus.CONFLICT, "CANNOT_BLOCK_SELF", "자기 자신은 막을 수 없습니다.");
            }
            MemberState m = lockMember(memberId);
            if (m.withdrawn()) {
                throw new ApiException(HttpStatus.CONFLICT, "ORGANIZER_WITHDRAWN", "탈퇴한 회원입니다.");
            }
            if (m.blocked()) {
                return null;                                                 // 멱등: 기록 없이 204
            }
            Instant now = Instant.now(clock);
            jdbc.sql("UPDATE member SET blocked_at = :now WHERE id = :id")
                    .param("now", LocalDateTime.ofInstant(now, ZoneOffset.UTC)).param("id", memberId).update();
            for (long groupBuyId : jdbc.sql(OPEN_OF_ORGANIZER).param("id", memberId).query(Long.class).list()) {
                removeLocked(operatorId, groupBuys.findByIdForUpdate(groupBuyId).orElseThrow(), now);   // 위에서 잠갔다
            }
            record(operatorId, "BLOCK", id, memberId, now);
            return memberId;
        });
        if (blocked != null) {
            try {
                jdbc.sql("DELETE FROM login_session WHERE member_id = :id").param("id", blocked).update();
            } catch (RuntimeException e) {
                log.warn("block-session-cleanup-failed memberId={} reason={}", blocked, e.getClass().getSimpleName());
            }
        }
    }

    /** 상세의 "개설자 풀기". 탈퇴한 개설자는 막혀 있지 않으므로 아무것도 바꾸지 않는다. */
    @Transactional
    public void unblock(Long operatorId, Long id) {
        long memberId = organizerOf(id);
        unblockLocked(operatorId, memberId, lockMember(memberId), id);
    }

    /**
     * 이메일로 풀기. 로그인과 같은 정규화로 찾는다. 탈퇴 회원은 email_key 가 NULL 이라 없는 것으로 나온다. 잠금 읽기는 찾은 id 로만 한다
     * (없는 키의 잠금 읽기는 이메일 인덱스 간격을 잠가 가입을 막는다, 011 재설정과 같다).
     */
    @Transactional
    public void unblockByEmail(Long operatorId, String email) {
        String key = Keys.normalize(email);
        long memberId = jdbc.sql("SELECT id FROM member WHERE email_key = :key").param("key", key).query(Long.class).optional()
                .orElseThrow(OperatorService::memberNotFound);
        MemberState m = jdbc.sql("SELECT withdrawn_at IS NOT NULL AS withdrawn, blocked_at IS NOT NULL AS blocked FROM member "
                        + "WHERE id = :id AND email_key = :key FOR UPDATE")
                .param("id", memberId).param("key", key)
                .query((rs, i) -> new MemberState(rs.getBoolean("withdrawn"), rs.getBoolean("blocked"))).optional()
                .orElseThrow(OperatorService::memberNotFound);           // 그 사이 탈퇴했다
        unblockLocked(operatorId, memberId, m, null);
    }

    private void unblockLocked(Long operatorId, long memberId, MemberState m, Long groupBuyId) {
        if (!m.blocked()) {
            return;                                                          // 멱등: 기록 없이 204
        }
        Instant now = Instant.now(clock);
        jdbc.sql("UPDATE member SET blocked_at = NULL WHERE id = :id").param("id", memberId).update();
        record(operatorId, "UNBLOCK", groupBuyId, memberId, now);           // 내린 공구는 그대로 둔다
    }

    private record MemberState(boolean withdrawn, boolean blocked) {
    }

    /** 공구의 개설자 id. 엔티티를 읽지 않는다: 같은 트랜잭션의 잠금 읽기가 낡은 버전과 부딪치지 않게. */
    private long organizerOf(Long groupBuyId) {
        return jdbc.sql("SELECT organizer_id FROM group_buy WHERE id = :id").param("id", groupBuyId).query(Long.class).optional()
                .orElseThrow(OperatorService::groupBuyNotFound);
    }

    private MemberState lockMember(long memberId) {
        return jdbc.sql("SELECT withdrawn_at IS NOT NULL AS withdrawn, blocked_at IS NOT NULL AS blocked FROM member "
                        + "WHERE id = :id FOR UPDATE")
                .param("id", memberId)
                .query((rs, i) -> new MemberState(rs.getBoolean("withdrawn"), rs.getBoolean("blocked"))).single();
    }

    private static ApiException groupBuyNotFound() {
        return new ApiException(HttpStatus.NOT_FOUND, "Not Found", "공구를 찾을 수 없습니다.");
    }

    private static ApiException memberNotFound() {
        return new ApiException(HttpStatus.NOT_FOUND, "MEMBER_NOT_FOUND", "회원을 찾을 수 없습니다.");
    }

    private void record(Long operatorId, String action, Long groupBuyId, Long memberId, Instant now) {
        jdbc.sql("INSERT INTO operator_action (created_at, operator_id, action, group_buy_id, member_id) "
                + "VALUES (:now, :operatorId, :action, :groupBuyId, :memberId)")
                .param("now", LocalDateTime.ofInstant(now, ZoneOffset.UTC)).param("operatorId", operatorId)
                .param("action", action).param("groupBuyId", groupBuyId).param("memberId", memberId).update();
        log.info("operator-action action={} groupBuyId={} memberId={} operatorId={}", action, groupBuyId, memberId, operatorId);
    }
}
