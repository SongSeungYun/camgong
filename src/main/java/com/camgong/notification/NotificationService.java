package com.camgong.notification;

import java.time.Clock;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.camgong.common.ApiException;
import com.camgong.groupbuy.GroupBuyStatus;
import com.camgong.groupbuy.query.GroupBuyListQuery;
import com.camgong.groupbuy.query.PageCursor;

/** 알림함. 모든 쿼리의 조건에 recipient_id = :me 가 들어간다(FR-007: 회원은 자기 알림만 본다). 공구 상태는 행마다 PK 조인으로 같이 읽는다(linkable). */
@Service
public class NotificationService {

    // ponytail: 응답 오프셋은 KST 고정(다른 응답과 같다).
    private static final ZoneOffset KST = ZoneOffset.ofHours(9);

    /** 공구가 지워졌으면(보관 기간 정리) status 가 null 이다. */
    private static final String SELECT = "SELECT n.id, n.type, n.group_buy_id, n.group_buy_title, n.changed_fields, n.created_at, n.read_at, "
            + "g.status FROM notification n LEFT JOIN group_buy g ON g.id = n.group_buy_id ";

    private static final RowMapper<NotificationView> VIEW = (rs, i) -> view(rs.getLong("id"), rs.getString("type"),
            rs.getLong("group_buy_id"), rs.getString("group_buy_title"), rs.getString("changed_fields"),
            rs.getObject("created_at", LocalDateTime.class), rs.getObject("read_at", LocalDateTime.class) != null, rs.getString("status"));

    public record Page(List<NotificationView> items, String nextCursor) {
    }

    private final JdbcClient jdbc;
    private final Clock clock;

    NotificationService(JdbcClient jdbc, Clock clock) {
        this.jdbc = jdbc;
        this.clock = clock;
    }

    /** 최근 순(id 역순) 키셋. size + 1 건을 읽어 다음 페이지 유무를 판정하고 전체 건수는 세지 않는다. */
    @Transactional(readOnly = true)
    public Page list(Long me, String cursor, String size) {
        List<ApiException.Field> errors = new ArrayList<>();
        int pageSize = GroupBuyListQuery.parseSize(size, errors);
        if (!errors.isEmpty()) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "Bad Request", "입력값이 올바르지 않습니다.", errors);
        }
        Long cursorId = cursor == null || cursor.isBlank() ? null : PageCursor.decode(cursor, GroupBuyListQuery.Sort.LATEST).id();
        List<NotificationView> rows = (cursorId == null
                ? jdbc.sql(SELECT + "WHERE n.recipient_id = :me ORDER BY n.id DESC LIMIT :limit")
                : jdbc.sql(SELECT + "WHERE n.recipient_id = :me AND n.id < :cursor ORDER BY n.id DESC LIMIT :limit").param("cursor", cursorId))
                .param("me", me).param("limit", pageSize + 1)
                .query(VIEW).list();
        boolean hasNext = rows.size() > pageSize;
        List<NotificationView> page = hasNext ? rows.subList(0, pageSize) : rows;
        return new Page(page, hasNext ? PageCursor.latest(page.get(page.size() - 1).id()).encode() : null);
    }

    @Transactional(readOnly = true)
    public long unreadCount(Long me) {
        return jdbc.sql("SELECT COUNT(*) FROM notification WHERE recipient_id = :me AND read_at IS NULL")
                .param("me", me).query(Long.class).single();
    }

    /**
     * 읽음 처리(멱등): 읽은 시각은 처음 한 번만 정한다(COALESCE). 영향 행이 0 이면 "없음 또는 남의 것"과 "이미 읽음"을 SELECT 로 가른다 —
     * 앞의 둘은 소유 여부를 알려주지 않으려 같은 404, 뒤는 200. useAffectedRows=true 에서 값이 안 바뀐 UPDATE 는 0 행이다.
     */
    @Transactional
    public NotificationView markRead(Long me, Long id) {
        jdbc.sql("UPDATE notification SET read_at = COALESCE(read_at, :now) WHERE id = :id AND recipient_id = :me")
                .param("now", LocalDateTime.ofInstant(Instant.now(clock), ZoneOffset.UTC)).param("id", id).param("me", me).update();
        // 접근 규칙: 내 알림이 아니면(없음 포함) 같은 404. 이 SELECT 가 트랜잭션의 첫 일관 읽기라(앞의 UPDATE 는 스냅샷을 만들지 않는다)
        // 동시 요청이 먼저 읽음 처리했어도 최신 값을 읽는다. 잠금 읽기는 필요 없다.
        return jdbc.sql(SELECT + "WHERE n.id = :id AND n.recipient_id = :me")
                .param("id", id).param("me", me)
                .query(VIEW).optional()
                .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "Not Found", "알림을 찾을 수 없습니다."));
    }

    private static NotificationView view(long id, String type, long groupBuyId, String title, String changedFields,
            LocalDateTime createdAt, boolean read, String groupBuyStatus) {
        NotificationType t = NotificationType.valueOf(type);
        List<String> fields = changedFields == null || changedFields.isEmpty() ? null : Arrays.asList(changedFields.split(","));
        return new NotificationView(id, t, groupBuyId, title, fields, createdAt.atOffset(ZoneOffset.UTC).withOffsetSameInstant(KST),
                read, groupBuyStatus != null && !GroupBuyStatus.valueOf(groupBuyStatus).isHidden());   // 숨긴(지운) 공구는 상세가 404
    }
}
