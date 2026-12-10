package com.camgong.operator;

import java.util.List;

import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import com.camgong.auth.CurrentMember;
import com.camgong.auth.Keys;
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

    @PostMapping("/groupbuys/{id}/organizer/block")
    ResponseEntity<Void> block(CurrentMember me, @PathVariable Long id) {
        requireOperator(me);
        service.block(me.id(), id);
        return ResponseEntity.noContent().build();
    }

    @PostMapping("/groupbuys/{id}/organizer/unblock")
    ResponseEntity<Void> unblock(CurrentMember me, @PathVariable Long id) {
        requireOperator(me);
        service.unblock(me.id(), id);
        return ResponseEntity.noContent().build();
    }

    /** 이메일 값 검사(400)보다 운영자 확인(403)이 먼저다. 본문이 JSON 이 아니거나 형식이 틀린 요청은 그 전에 스프링이 400·415 로 거른다. */
    @PostMapping("/members/unblock")
    ResponseEntity<Void> unblockByEmail(CurrentMember me, @RequestBody(required = false) UnblockRequest request) {
        requireOperator(me);
        if (request == null || request.email() == null || Keys.isBlank(request.email())) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "Bad Request", "입력값이 올바르지 않습니다.",
                    List.of(new ApiException.Field("email", "이메일을 입력해 주세요.")));
        }
        service.unblockByEmail(me.id(), request.email());
        return ResponseEntity.noContent().build();
    }

    record UnblockRequest(String email) {
    }

    private static void requireOperator(CurrentMember me) {
        if (!me.operator()) {
            throw new ApiException(HttpStatus.FORBIDDEN, "OPERATOR_ONLY", "운영자만 할 수 있습니다.");
        }
    }
}
