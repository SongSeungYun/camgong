package com.camgong.groupbuy.join;

import java.time.Instant;

/**
 * 확보 수량을 늘리거나 줄이는 관문. group_buy 행(상태·마감·가격·수량)만 책임지고, 참여 행과 이벤트는 건드리지 않는다.
 * 호출자의 트랜잭션 안에서 실행된다. 구현체 4개(비관적, 조건부 UPDATE, 낙관적, 락 없음)는 같은 계약을 다른 동시성 전략으로 지킨다.
 */
public interface QuantityGate {

    /**
     * 마감은 처리하는 순간의 시각으로 판정한다(spec FR-009, 방식과 무관). pessimistic·conditional·optimistic 은 공구 행 락을 **받은 뒤**
     * 시계를 다시 읽어({@link #processingTime}) 판정한다. 락을 기다리는 동안 마감이 지났으면 지금 기준으로 거부하고, 이미 쓴 갱신은
     * 거부를 받은 호출자의 트랜잭션 롤백으로 되돌아간다. none(벤치마크 대조군)만 시작 시각({@code now})으로 본다.
     *
     * @param delta 늘릴 양(참여 +q, 수량 변경 새−기존, 취소 −기존)
     * @param expectedUnitPrice 사용자가 본 개당 가격. 취소는 null(가격을 보지 않는다)
     */
    GateResult reserve(long groupBuyId, int delta, Integer expectedUnitPrice, Instant now);

    /** 락을 받은 뒤의 처리 시각. 도착 시각 이후에 시계가 거꾸로 가는 일은 없으므로 더 늦은 쪽을 쓴다. */
    static Instant processingTime(java.time.Clock clock, Instant requestedAt) {
        Instant now = Instant.now(clock);
        return now.isBefore(requestedAt) ? requestedAt : now;
    }
}
