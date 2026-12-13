-- 017 하루 메일 상한(plan 결정 1). 날짜(한국 시간)·종류마다 한 행이고, 조건부 UPSERT 한 문장으로 판정하고 센다.
-- 개인정보가 없는 행이라 탈퇴·1년 정리와 상관없다. 하루 2행씩 쌓이고 지우지 않는다.
CREATE TABLE mail_quota (
    day  DATE        NOT NULL,   -- 한국 시간 날짜
    kind VARCHAR(10) NOT NULL,   -- SIGNUP | RESET
    sent INT         NOT NULL,
    PRIMARY KEY (day, kind)
);
