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
import org.springframework.transaction.annotation.Transactional;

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

    private final GroupBuyRepository groupBuys;
    private final ParticipationRepository participations;
    private final ApplicationEventPublisher events;
    private final JdbcClient jdbc;
    private final Clock clock;

    OperatorService(GroupBuyRepository groupBuys, ParticipationRepository participations, ApplicationEventPublisher events,
            JdbcClient jdbc, Clock clock) {
        this.groupBuys = groupBuys;
        this.participations = participations;
        this.events = events;
        this.jdbc = jdbc;
        this.clock = clock;
    }

    /**
     * 내리기(plan 결정 4). 잠금 순서는 공구 X → 참여 X 로 001 취소와 같다. 마지막 수량 참여도 같은 공구 행을 FOR UPDATE 로 잡으므로 둘은 차례로
     * 처리된다: 참여가 먼저면 완료된 뒤 내려지고, 내리기가 먼저면 게이트가 숨김으로 404 를 준다.
     */
    @Transactional
    public void remove(Long operatorId, Long id) {
        GroupBuy g = groupBuys.findByIdForUpdate(id)                         // 학교·숨김과 상관없이 id 로 찾는다
                .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "Not Found", "공구를 찾을 수 없습니다."));
        if (g.getStatus() == GroupBuyStatus.REMOVED) {
            return;                                                          // 멱등: 기록·알림 없이 204
        }
        Instant now = Instant.now(clock);
        boolean wasCancelled = g.getStatus() == GroupBuyStatus.CANCELLED;
        g.remove(now);

        List<Long> everyone = participations.findLockedByGroupBuyId(id).stream().map(Participation::getMemberId).toList();
        if (!wasCancelled && !everyone.isEmpty()) {                          // 취소 때 이미 알렸다
            events.publishEvent(new GroupBuyRemoved(UUID.randomUUID().toString(), id, g.getTitle(), everyone));
        }
        record(operatorId, "REMOVE", id, null, now);
    }

    private void record(Long operatorId, String action, Long groupBuyId, Long memberId, Instant now) {
        jdbc.sql("INSERT INTO operator_action (created_at, operator_id, action, group_buy_id, member_id) "
                + "VALUES (:now, :operatorId, :action, :groupBuyId, :memberId)")
                .param("now", LocalDateTime.ofInstant(now, ZoneOffset.UTC)).param("operatorId", operatorId)
                .param("action", action).param("groupBuyId", groupBuyId).param("memberId", memberId).update();
        log.info("operator-action action={} groupBuyId={} memberId={} operatorId={}", action, groupBuyId, memberId, operatorId);
    }
}
