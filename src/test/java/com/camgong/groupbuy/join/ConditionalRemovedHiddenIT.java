package com.camgong.groupbuy.join;

import org.springframework.test.context.TestPropertySource;

/** RemovedHiddenIT 를 conditional 게이트로 한 번 더 돌린다. */
@TestPropertySource(properties = "camgong.quantity-gate=conditional")
class ConditionalRemovedHiddenIT extends RemovedHiddenIT {
}
