package com.camgong.auth;

import java.time.Duration;
import java.util.List;

import org.springframework.boot.context.properties.ConfigurationProperties;

@ConfigurationProperties("camgong.auth")
public record AuthProperties(
        String extraSchoolDomains,
        Duration sessionTtl,
        Duration sessionTouchInterval,
        Duration verifyTokenTtl,
        Mail mail,
        Login login,
        boolean cookieSecure,
        int bcryptCost,
        String verifyLinkBaseUrl,
        List<String> allowedOrigins,
        String resetLinkBaseUrl,
        int ipHourlyLimit) {

    /** dailyLimit 은 주소마다의 24시간 한도, signupDailyCap·resetDailyCap 은 하루(KST) 전체 발송 상한(017). */
    public record Mail(Duration resendInterval, int dailyLimit, int signupDailyCap, int resetDailyCap) {}

    public record Login(int maxFailures, Duration lockDuration) {}
}
