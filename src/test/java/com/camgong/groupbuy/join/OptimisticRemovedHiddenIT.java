package com.camgong.groupbuy.join;

import org.springframework.test.context.TestPropertySource;

/** RemovedHiddenIT 를 optimistic 게이트로 한 번 더 돌린다. */
@TestPropertySource(properties = "camgong.quantity-gate=optimistic")
class OptimisticRemovedHiddenIT extends RemovedHiddenIT {
}
