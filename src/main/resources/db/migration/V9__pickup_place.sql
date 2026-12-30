-- 수령 장소(선택, 자유 입력 50자 이하). 기존 공구는 NULL.
ALTER TABLE group_buy ADD COLUMN pickup_place VARCHAR(50) NULL;
