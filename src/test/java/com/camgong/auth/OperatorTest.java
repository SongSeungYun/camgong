package com.camgong.auth;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.time.Instant;

import org.junit.jupiter.api.Test;

import com.camgong.member.Member;

/** 015 plan 결정 3: 운영자는 OPERATOR_EMAIL 의 회원 한 명. 판정은 이메일 키(Keys.normalize) 비교다. */
class OperatorTest {

    private static Member member(String email) {
        return new Member("회원", email, "hash", Instant.EPOCH, "v1", "v1", Instant.EPOCH, "example.ac.kr");
    }

    @Test
    void theConfiguredMemberIsTheOperatorEvenIfTheSettingDiffersOnlyInCaseAndSpaces() {
        assertThat(new Operator("  Operator@Example.AC.KR \t").is(member("operator@example.ac.kr"))).isTrue();
        assertThat(new Operator("operator@example.ac.kr").is(member("OPERATOR@example.ac.kr"))).isTrue();
    }

    @Test
    void anotherMemberIsNotTheOperator() {
        assertThat(new Operator("operator@example.ac.kr").is(member("someone@example.ac.kr"))).isFalse();
    }

    @Test
    void anEmptySettingMeansNoOperator() {
        assertThat(new Operator("").is(member("operator@example.ac.kr"))).isFalse();
        assertThat(new Operator("   ").is(member("operator@example.ac.kr"))).isFalse();
        assertThat(new Operator(null).is(member("operator@example.ac.kr"))).isFalse();
    }

    @Test
    void aWithdrawnOperatorIsNoLongerTheOperator() {
        Member withdrawn = mock(Member.class);
        when(withdrawn.getEmailKey()).thenReturn(null);       // 탈퇴하면 email_key 가 NULL(010)
        assertThat(new Operator("operator@example.ac.kr").is(withdrawn)).isFalse();
        assertThat(new Operator("").is(withdrawn)).as("빈 설정과 NULL 키가 같다고 보지 않는다").isFalse();
    }
}
