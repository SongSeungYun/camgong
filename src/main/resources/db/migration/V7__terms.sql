-- 016 이용약관(plan 결정 2). 가입 때 동의한 약관 버전. 동의 시각은 consent_at 과 같다(같은 verify 요청). 016 전 가입 회원은 NULL 이다.
ALTER TABLE member ADD COLUMN terms_version VARCHAR(20) NULL;
