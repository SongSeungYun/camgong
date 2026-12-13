package com.camgong.auth;

import java.net.InetAddress;
import java.net.UnknownHostException;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.HexFormat;
import java.util.concurrent.ConcurrentHashMap;

import org.springframework.http.HttpStatus;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import com.camgong.common.ApiException;

import jakarta.servlet.http.HttpServletRequest;

/**
 * IP 한도(017 plan 결정 4): 같은 IP 에서 가입 신청·재발송·재설정 요청을 합쳐 1시간 창에 ipHourlyLimit 번까지 받는다.
 * IP 는 이 맵의 키로만 쓴다. 로그, 예외 메시지, DB 어디에도 넣지 않는다(FR-006, 처리방침 38행). 재시작하면 집계가 사라진다.
 */
@Component
class IpRateLimiter {

    private static final Duration WINDOW = Duration.ofHours(1);

    private record Window(Instant start, int count) {}

    private final ConcurrentHashMap<String, Window> windows = new ConcurrentHashMap<>();
    private final Clock clock;
    private final int limit;

    IpRateLimiter(Clock clock, AuthProperties props) {
        this.clock = clock;
        this.limit = props.ipHourlyLimit();
    }

    /** 한도 안이면 하나 세고, 넘으면 429 TOO_MANY_REQUESTS(retryAt = 창 시작 + 1시간). 결과와 관계없이 센다. */
    void check(HttpServletRequest request) {
        Instant now = Instant.now(clock);
        boolean[] refused = { false };
        // compute 는 키마다 원자적이다: 같은 IP 의 동시 요청이 같은 창을 함께 읽고 둘 다 통과하지 않는다.
        Window w = windows.compute(key(clientIp(request)), (k, old) -> {
            if (old == null || !old.start().plus(WINDOW).isAfter(now)) {
                return new Window(now, 1);
            }
            if (old.count() < limit) {
                return new Window(old.start(), old.count() + 1);
            }
            refused[0] = true;
            return old;
        });
        if (refused[0]) {
            throw new ApiException(HttpStatus.TOO_MANY_REQUESTS, "TOO_MANY_REQUESTS",
                    "요청이 너무 많습니다. 잠시 뒤에 다시 시도해 주세요.").retryAt(w.start().plus(WINDOW), now);
        }
    }

    /**
     * 클라이언트 IP 는 X-Forwarded-For 의 마지막 값이다. Caddy(trusted_proxies 없음)가 요청자가 보낸 값을 버리고 실제 접속 IP 로
     * 다시 쓰고, 백엔드 포트는 밖에 열려 있지 않다(FR-005). 헤더가 없으면(로컬 개발) 접속 주소.
     */
    static String clientIp(HttpServletRequest request) {
        String forwarded = request.getHeader("X-Forwarded-For");
        if (forwarded == null || forwarded.isBlank()) {
            return request.getRemoteAddr();
        }
        return forwarded.substring(forwarded.lastIndexOf(',') + 1).strip();
    }

    /** IPv4 는 그대로, IPv6 는 앞 64비트(/64). 한 사람이 보통 /64 하나를 받아 주소를 바꿔 가며 한도를 피하거나 맵을 키우지 못하게 한다. */
    static String key(String ip) {
        // 콜론과 16진수만 있는 문자열만 해석한다: 다른 문자열을 InetAddress 에 주면 DNS 를 찾는다.
        if (ip.indexOf(':') < 0 || !ip.matches("[0-9A-Fa-f:.]+")) {
            return ip;
        }
        try {
            byte[] bytes = InetAddress.getByName(ip).getAddress();
            return bytes.length == 16 ? HexFormat.of().formatHex(bytes, 0, 8) + "::/64" : ip;
        } catch (UnknownHostException e) {
            return ip;
        }
    }

    /** 지난 창을 지운다. 맵은 최근 1시간에 온 IP 수만큼만 커진다. */
    @Scheduled(fixedDelayString = "PT1H", initialDelayString = "PT1H")
    void evictExpired() {
        Instant cut = Instant.now(clock).minus(WINDOW);
        windows.values().removeIf(w -> !w.start().isAfter(cut));
    }

    int size() {
        return windows.size();
    }

    /** 테스트가 시작할 때 비운다. */
    void clear() {
        windows.clear();
    }
}
