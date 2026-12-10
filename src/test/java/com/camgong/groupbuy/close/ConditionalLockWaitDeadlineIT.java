package com.camgong.groupbuy.close;

import org.springframework.test.context.TestPropertySource;

/** LockWaitDeadlineIT 를 conditional 게이트로 한 번 더 돌린다(spec FR-009 는 방식과 무관하다). */
@TestPropertySource(properties = "camgong.quantity-gate=conditional")
class ConditionalLockWaitDeadlineIT extends LockWaitDeadlineIT {
}
