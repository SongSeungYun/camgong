package com.camgong.groupbuy.query;

import java.util.Comparator;
import java.util.List;
import java.util.Set;
import java.util.TreeSet;

import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import com.camgong.auth.Keys;
import com.camgong.auth.SchoolNames;
import com.camgong.common.ApiException;
import com.camgong.groupbuy.GroupBuyRepository;
import com.camgong.groupbuy.GroupBuyStatus;

/** 학교 검색(009, 인증 불필요). 비로그인 목록의 학교 필터가 고를 학교 후보를 준다. 검색어는 학교 키, 표시 이름, 정식 이름에서 찾고, 공구가 없는 학교도 나온다. */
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

    // ponytail: 이름 목록의 학교(약 400)와 공구 행의 학교 키(DISTINCT)를 합쳐 자바에서 거른다. 공구가 아주 많아지면 학교 키 테이블을 따로 둔다.
    @GetMapping("/api/schools")
    Schools search(@RequestParam(required = false) String q) {
        String word = q == null ? "" : Keys.normalize(q);
        if (word.isEmpty() || Keys.length(word) > GroupBuyListQuery.MAX_QUERY_LENGTH) {
            throw GroupBuyListQuery.badRequest(List.of(new ApiException.Field("q", "검색어는 1~50자여야 합니다.")));
        }
        // 공구가 없는 학교도 찾을 수 있어야 한다(고르면 빈 목록). 이름 목록에 없는 학교는 공구가 있을 때만 나온다.
        Set<String> keys = new TreeSet<>(schoolNames.keys());
        keys.addAll(groupBuys.findSchools(GroupBuyStatus.HIDDEN));
        return new Schools(keys.stream()
                .filter(key -> key.contains(word) || schoolNames.nameContains(key, word))
                .sorted(Comparator.comparingInt((String key) -> schoolNames.rank(key, word))) // 안정 정렬이라 같은 순위는 키 순서 그대로
                .limit(MAX_RESULTS)
                .map(key -> new School(key, schoolNames.nameOf(key).orElse(null)))
                .toList());
    }
}
