package com.camgong.auth;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;

/** 017 US3 흔한 비밀번호(plan 결정 6·7). 가입 확인과 재설정 확인이 같이 쓰는 passwordProblem. */
class PasswordRulesTest {

    private static final String COMMON = "너무 흔한 비밀번호입니다. 다른 비밀번호를 입력해 주세요.";

    @Test
    void commonPasswordsAreRefusedIgnoringCase() {
        assertThat(SignupService.passwordProblem("password1")).contains(COMMON);
        assertThat(SignupService.passwordProblem("Password1")).contains(COMMON);
        assertThat(SignupService.passwordProblem("QWER1234")).contains(COMMON);
        assertThat(SignupService.passwordProblem("1q2w3e4r!")).contains(COMMON);
    }

    @Test
    void aPasswordOffTheListPasses() {
        assertThat(SignupService.passwordProblem("campus-pw-0417")).isEmpty();
        assertThat(SignupService.passwordProblem(" password1")).as("앞뒤 공백은 지우지 않는다").isEmpty();
    }

    @Test
    void theLengthRuleIsCheckedFirst() {
        assertThat(SignupService.passwordProblem("pass123")).contains("비밀번호는 8자 이상이어야 합니다.");
    }

    @Test
    void commentLinesAreNotPasswords() {
        // 파일의 # 줄(소문자로 바꾼 그대로)과 빈 문자열은 목록에 없다
        assertThat(CommonPasswords.contains("# seclists 라이선스:")).isFalse();
        assertThat(CommonPasswords.contains("#")).isFalse();
        assertThat(CommonPasswords.contains("")).isFalse();
        assertThat(CommonPasswords.size()).isGreaterThan(2000);
    }
}
