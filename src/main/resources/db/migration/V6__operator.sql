-- 015 운영자 기능(plan 결정 6·7). 막힌 회원은 blocked_at 이 찍힌다(풀면 NULL).
ALTER TABLE member ADD COLUMN blocked_at DATETIME(6) NULL;

-- 운영 기록(공구 내리기·막기·풀기). FK 를 두지 않는다: 012 정리가 공구와 탈퇴 회원 행을 지울 때 걸리지 않고, 대상이 지워진 뒤에도 1년 남는다.
CREATE TABLE operator_action (
    id            BIGINT      NOT NULL AUTO_INCREMENT PRIMARY KEY,
    created_at    DATETIME(6) NOT NULL,
    operator_id   BIGINT      NOT NULL,
    action        VARCHAR(10) NOT NULL,
    group_buy_id  BIGINT      NULL,
    member_id     BIGINT      NULL,
    KEY idx_operator_action_created_at (created_at)
);
