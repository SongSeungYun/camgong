package com.camgong.auth;

import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;

import com.camgong.common.ApiException;

/**
 * 하루 메일 상한(017 plan 결정 1~3). 날짜(한국 시간)·종류마다 mail_quota 한 행을 둔다. 판정과 증가는 조건부 UPSERT 한 문장이라
 * 동시에 와도 행 잠금 뒤에 조건을 다시 보므로 상한을 넘지 않는다. 호출자의 트랜잭션 안에서 마지막 쓰기로 부른다:
 * 뒤에서 예외가 나면 증가도 함께 되돌아가고, mail_quota 행을 늘 마지막에 잡아 다른 표와 잠금 순서가 꼬이지 않는다.
 */
@Component
class MailQuota {

    private static final Logger log = LoggerFactory.getLogger(MailQuota.class);
    private static final ZoneId KST = ZoneId.of("Asia/Seoul");

    enum Kind { SIGNUP, RESET }

    private final JdbcClient jdbc;
    private final AuthProperties props;
    /** 종류마다 마지막으로 경고한 날. 재시작하면 한 번 더 남을 수 있는데, 그래도 된다. */
    private final Map<Kind, LocalDate> warned = new ConcurrentHashMap<>();

    MailQuota(JdbcClient jdbc, AuthProperties props) {
        this.jdbc = jdbc;
        this.props = props;
    }

    /** 오늘 몫이 남았으면 하나 쓰고 true. 영향 행 1(새 행)·2(증가)면 보낸 것, 0(그대로)이면 상한이다(useAffectedRows=true 전제). */
    // -- ponytail: MySQL 전용 문법(ON DUPLICATE KEY UPDATE, IF)
    boolean tryConsume(Kind kind, Instant now) {
        if (cap(kind) <= 0) {
            return false;   // 상한 0(메일 끄기): 새 행 INSERT 가 sent=1 로 한 통을 내보내지 않게
        }
        return jdbc.sql("""
                INSERT INTO mail_quota (day, kind, sent) VALUES (:day, :kind, 1)
                ON DUPLICATE KEY UPDATE sent = IF(sent < :cap, sent + 1, sent)
                """)
                .param("day", day(now)).param("kind", kind.name()).param("cap", cap(kind))
                .update() > 0;
    }

    /** 오늘 몫이 다 찼는지 읽기만 한다. 메일이 나가지 않는 회원 아닌 주소의 재설정이 회원과 같은 답을 주려고 쓴다(011 노출 방지). */
    boolean exhausted(Kind kind, Instant now) {
        return jdbc.sql("SELECT sent FROM mail_quota WHERE day = :day AND kind = :kind")
                .param("day", day(now)).param("kind", kind.name())
                .query(Integer.class).optional().orElse(0) >= cap(kind);
    }

    /** 429 DAILY_MAIL_LIMIT. retryAt 은 다음 날 0시(KST). 그날 그 종류로 처음이면 WARN 을 남긴다(IP·주소는 넣지 않는다). */
    ApiException limitReached(Kind kind, Instant now) {
        LocalDate today = day(now);
        if (!today.equals(warned.put(kind, today))) {
            log.warn("하루 메일 상한 도달: kind={} cap={}", kind, cap(kind));
        }
        return new ApiException(HttpStatus.TOO_MANY_REQUESTS, "DAILY_MAIL_LIMIT",
                "오늘은 메일을 더 보낼 수 없습니다. 내일 다시 시도해 주세요.")
                .retryAt(today.plusDays(1).atStartOfDay(KST).toInstant(), now);
    }

    private int cap(Kind kind) {
        return kind == Kind.SIGNUP ? props.mail().signupDailyCap() : props.mail().resetDailyCap();
    }

    private static LocalDate day(Instant now) {
        return LocalDate.ofInstant(now, KST);
    }
}
