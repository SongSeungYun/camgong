package com.camgong.auth;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;

import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.mail.SimpleMailMessage;
import org.springframework.mail.javamail.JavaMailSender;

/** 002 인증 메일·011 재설정 메일: 받는 사람, 제목, 본문의 링크. 보내는 주소는 spring.mail.username 이 있을 때만 넣는다. */
class SmtpMailSenderTest {

    private static final String TO = "student@school.ac.kr";
    private static final String FROM = "noreply@camgong.example";

    private static SimpleMailMessage sent(JavaMailSender mailSender) {
        ArgumentCaptor<SimpleMailMessage> message = ArgumentCaptor.forClass(SimpleMailMessage.class);
        verify(mailSender).send(message.capture());
        return message.getValue();
    }

    @Test
    void theVerificationMailGoesToTheMemberWithTheLinkInTheText() {
        JavaMailSender mailSender = mock(JavaMailSender.class);
        new SmtpMailSender(mailSender, FROM).sendVerification(TO, "https://camgong.example/verify?token=abc");

        SimpleMailMessage m = sent(mailSender);
        assertThat(m.getTo()).containsExactly(TO);
        assertThat(m.getFrom()).isEqualTo(FROM);
        assertThat(m.getSubject()).isEqualTo("[캠공] 이메일 인증을 완료해 주세요");
        assertThat(m.getText()).contains("24시간").endsWith("\n\nhttps://camgong.example/verify?token=abc");
    }

    @Test
    void theResetMailGoesToTheMemberWithTheLinkInTheText() {
        JavaMailSender mailSender = mock(JavaMailSender.class);
        new SmtpMailSender(mailSender, FROM).sendPasswordReset(TO, "https://camgong.example/password-reset?token=xyz");

        SimpleMailMessage m = sent(mailSender);
        assertThat(m.getTo()).containsExactly(TO);
        assertThat(m.getFrom()).isEqualTo(FROM);
        assertThat(m.getSubject()).isEqualTo("[캠공] 비밀번호 재설정");
        assertThat(m.getText()).contains("1시간", "\n\nhttps://camgong.example/password-reset?token=xyz\n\n", "요청하지 않았다면");
    }

    @Test
    void withoutAMailUsernameNoFromIsSet() {
        JavaMailSender mailSender = mock(JavaMailSender.class);
        new SmtpMailSender(mailSender, "").sendVerification(TO, "https://camgong.example/verify?token=abc");

        assertThat(sent(mailSender).getFrom()).isNull();
    }
}
