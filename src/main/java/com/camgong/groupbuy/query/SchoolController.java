package com.camgong.groupbuy.query;

import java.util.List;

import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import com.camgong.auth.Keys;
import com.camgong.auth.SchoolNames;
import com.camgong.common.ApiException;
import com.camgong.groupbuy.GroupBuyRepository;
import com.camgong.groupbuy.GroupBuyStatus;

/** 학교 검색(009, 인증 불필요). 비로그인 목록의 학교 필터가 고를 학교 후보를 준다. 검색어는 학교 키, 표시 이름, 정식 이름에서 찾는다. */
@RestController
class SchoolController {

    private static final int MAX_RESULTS = 10;

    /** name 은 학교 이름 목록에 없는 키면 null(018). */
    record School(String school, String name) {
    }

    record Schools(List<School> items) {
    }

    private final GroupBuyRepository groupBuys;
    private final SchoolNames schoolNames;

    SchoolController(GroupBuyRepository groupBuys, SchoolNames schoolNames) {
        this.groupBuys = groupBuys;
        this.schoolNames = schoolNames;
    }

    // ponytail: 공구 행 전체의 학교 키를 훑고(DISTINCT) 자바에서 거른다. 공구가 아주 많아지면 학교 키 테이블을 따로 둔다.
    @GetMapping("/api/schools")
    Schools search(@RequestParam(required = false) String q) {
        String word = q == null ? "" : Keys.normalize(q);
        if (word.isEmpty() || Keys.length(word) > GroupBuyListQuery.MAX_QUERY_LENGTH) {
            throw GroupBuyListQuery.badRequest(List.of(new ApiException.Field("q", "검색어는 1~50자여야 합니다.")));
        }
        return new Schools(groupBuys.findSchools(GroupBuyStatus.HIDDEN).stream()
                .filter(key -> key.contains(word) || schoolNames.nameContains(key, word))
                .limit(MAX_RESULTS)
                .map(key -> new School(key, schoolNames.nameOf(key).orElse(null)))
                .toList());
    }
}
