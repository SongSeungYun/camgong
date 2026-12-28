package com.camgong.auth;

import com.camgong.member.Member;

/**
 * 로그인한 본인에게 주는 회원 정보. 이메일은 두지 않는다. school 은 학교 키(009). operator 는 화면용이고 서버는 매번 다시 확인한다(015).
 * schoolName 은 학교 키의 표시 이름이고 목록에 없으면 null 이다(018). 저장하지 않고 응답을 만들 때 찾는다.
 */
public record MemberView(Long id, String displayName, String school, String schoolName, boolean operator) {

    public static MemberView of(Member m, Operator operator, SchoolNames names) {
        return new MemberView(m.getId(), m.getName(), m.getSchool(), names.nameOf(m.getSchool()).orElse(null), operator.is(m));
    }
}
