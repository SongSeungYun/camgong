package com.camgong.notification;

import java.time.OffsetDateTime;
import java.util.List;

/**
 * 알림 목록·읽음 응답의 항목. 제목·종류·바뀐 항목 이름·시각뿐이고 다른 회원의 정보(이름, 수량, 링크, 이메일)는 어디에도 없다.
 * linkable: 공구 상세로 이동할 수 있는지. 알림 종류가 아니라 지금 공구 상태로 정한다: 취소·내린(숨긴) 공구는 열 수 없어 false 다
 * (완료 알림을 받은 뒤 운영자가 내린 공구도 false).
 */
public record NotificationView(Long id, NotificationType type, Long groupBuyId, String groupBuyTitle,
        List<String> changedFields, OffsetDateTime createdAt, boolean read, boolean linkable) {
}
