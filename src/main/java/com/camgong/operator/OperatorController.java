package com.camgong.operator;

import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import com.camgong.auth.CurrentMember;
import com.camgong.common.ApiException;

/** 운영 API(015). 모든 핸들러가 첫 줄에서 운영자인지 확인한다(plan 결정 3). 비로그인 401 과 Origin 403 은 필터가 먼저 준다. */
@RestController
@RequestMapping("/api/operator")
class OperatorController {

    private final OperatorService service;

    OperatorController(OperatorService service) {
        this.service = service;
    }

    @PostMapping("/groupbuys/{id}/remove")
    ResponseEntity<Void> remove(CurrentMember me, @PathVariable Long id) {
        requireOperator(me);
        service.remove(me.id(), id);
        return ResponseEntity.noContent().build();
    }

    private static void requireOperator(CurrentMember me) {
        if (!me.operator()) {
            throw new ApiException(HttpStatus.FORBIDDEN, "OPERATOR_ONLY", "운영자만 할 수 있습니다.");
        }
    }
}
