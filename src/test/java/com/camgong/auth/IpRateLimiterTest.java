package com.camgong.auth;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.Duration;
import java.time.Instant;

import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletRequest;

import com.camgong.common.ApiException;
import com.camgong.support.MutableClock;

/** 017 US2 IP 한도(plan 결정 4). 한도 5, 고정 시계. */
class IpRateLimiterTest {

    private static final Instant T = Instant.parse("2026-10-27T00:00:00Z");

    private final MutableClock clock = new MutableClock(T);
    private final IpRateLimiter limiter = new IpRateLimiter(clock, new AuthProperties(null, null, null, null, null, null,
            true, 4, null, null, null, 5));

    private static MockHttpServletRequest from(String remoteAddr, String forwardedFor) {
        MockHttpServletRequest r = new MockHttpServletRequest();
        r.setRemoteAddr(remoteAddr);
        if (forwardedFor != null) {
            r.addHeader("X-Forwarded-For", forwardedFor);
        }
        return r;
    }

    private void passes(String ip, int times) {
        for (int i = 0; i < times; i++) {
            limiter.check(from("10.0.0.1", ip));
        }
    }

    @Test
    void fivePassAndTheSixthIsRefusedUntilAnHourAfterTheWindowStarted() {
        passes("192.0.2.1", 1);
        clock.advance(Duration.ofMinutes(10));
        passes("192.0.2.1", 4);

        assertThatThrownBy(() -> limiter.check(from("10.0.0.1", "192.0.2.1")))
                .isInstanceOfSatisfying(ApiException.class, e -> {
                    assertThat(e.getStatus().value()).isEqualTo(429);
                    assertThat(e.getTitle()).isEqualTo("TOO_MANY_REQUESTS");
                    assertThat(e.getRetryAt().toInstant()).isEqualTo(T.plus(Duration.ofHours(1)));
                    assertThat(e.getMessage()).doesNotContain("192.0.2.1");
                });
    }

    @Test
    void aNewWindowStartsAnHourLater() {
        passes("192.0.2.1", 5);
        clock.advance(Duration.ofHours(1));

        passes("192.0.2.1", 5);
        assertThatThrownBy(() -> limiter.check(from("10.0.0.1", "192.0.2.1"))).isInstanceOf(ApiException.class);
    }

    @Test
    void differentAddressesAreCountedSeparately() {
        passes("192.0.2.1", 5);

        passes("192.0.2.2", 5);
    }

    @Test
    void ipv6AddressesInTheSameSlash64ShareACount() {
        passes("2001:db8:1:2::1", 3);
        passes("2001:db8:1:2:ffff:ffff:ffff:ffff", 2);

        assertThatThrownBy(() -> limiter.check(from("10.0.0.1", "2001:db8:1:2:abcd::9"))).isInstanceOf(ApiException.class);
        passes("2001:db8:1:3::1", 5);
    }

    @Test
    void theClientIsTheLastForwardedValueAndRemoteAddrWithoutTheHeader() {
        assertThat(IpRateLimiter.clientIp(from("10.0.0.1", "203.0.113.9, 192.0.2.1"))).isEqualTo("192.0.2.1");
        assertThat(IpRateLimiter.clientIp(from("10.0.0.1", "192.0.2.1"))).isEqualTo("192.0.2.1");
        assertThat(IpRateLimiter.clientIp(from("10.0.0.1", null))).isEqualTo("10.0.0.1");

        // 요청자가 앞에 끼운 값이 바뀌어도 같은 키로 센다
        for (int i = 0; i < 5; i++) {
            limiter.check(from("10.0.0.1", "198.51.100." + i + ", 192.0.2.1"));
        }
        assertThatThrownBy(() -> limiter.check(from("10.0.0.1", "spoofed, 192.0.2.1"))).isInstanceOf(ApiException.class);
    }

    @Test
    void ipv6KeysAreTheFirst64Bits() {
        assertThat(IpRateLimiter.key("2001:db8:1:2::1")).isEqualTo(IpRateLimiter.key("2001:0db8:0001:0002:ffff::"));
        assertThat(IpRateLimiter.key("2001:db8:1:2::1")).isNotEqualTo(IpRateLimiter.key("2001:db8:1:3::1"));
        assertThat(IpRateLimiter.key("192.0.2.1")).isEqualTo("192.0.2.1");
    }

    @Test
    void evictingDropsWindowsOlderThanAnHour() {
        passes("192.0.2.1", 1);
        clock.advance(Duration.ofMinutes(30));
        passes("192.0.2.2", 1);
        clock.advance(Duration.ofMinutes(30));

        limiter.evictExpired();
        assertThat(limiter.size()).isEqualTo(1);

        clock.advance(Duration.ofMinutes(30));
        limiter.evictExpired();
        assertThat(limiter.size()).isZero();
    }
}
