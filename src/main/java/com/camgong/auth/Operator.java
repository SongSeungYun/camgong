package com.camgong.auth;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import com.camgong.member.Member;

/**
 * 운영자(015 plan 결정 3): 서버 설정 camgong.operator.email(OPERATOR_EMAIL)의 회원 한 명. 비어 있으면 운영자가 없다.
 * 이메일 키로 비교하므로 탈퇴하면(email_key NULL) 저절로 운영자가 아니다. 설정을 바꾸고 재시작하면 다음 요청부터 바뀐다.
 */
@Component
public class Operator {

    /** 설정의 이메일 키. 비어 있으면 null. */
    private final String emailKey;

    Operator(@Value("${camgong.operator.email:}") String email) {
        this.emailKey = email == null || Keys.isBlank(email) ? null : Keys.normalize(email);
    }

    public boolean is(Member m) {
        return emailKey != null && emailKey.equals(m.getEmailKey());
    }
}
