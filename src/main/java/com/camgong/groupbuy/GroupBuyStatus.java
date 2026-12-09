package com.camgong.groupbuy;

import java.util.Set;

/** REMOVED: 운영자가 내린 공구(015). 어느 상태에서든 간다. 상태를 바꾸는 쓰기는 모두 "OPEN 일 때만"이라 내린 공구는 저절로 막힌다. */
public enum GroupBuyStatus {
    OPEN, COMPLETED, CANCELLED, FAILED, REMOVED;

    /** 운영자가 아닌 모두에게 없는 공구와 같은 상태(015 plan 결정 2). 쿼리의 not in :hidden 에 넘긴다. */
    public static final Set<GroupBuyStatus> HIDDEN = Set.of(CANCELLED, REMOVED);

    /** 숨김 판정은 이것 하나로 한다. 목록·검색·상세·내 활동·참여·수정·취소·체크가 모두 쓴다. */
    public boolean isHidden() {
        return HIDDEN.contains(this);
    }
}
