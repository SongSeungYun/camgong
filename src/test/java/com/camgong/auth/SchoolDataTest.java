package com.camgong.auth;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;

/** 018 plan 결정 7의 3: 저장소 학교 파일 두 개의 무결성(spec FR-012, SC-005). */
class SchoolDataTest {

    private static List<String[]> rows(String path) throws IOException {
        try (InputStream in = SchoolDataTest.class.getClassLoader().getResourceAsStream(path)) {
            assertThat(in).as(path).isNotNull();
            return new String(in.readAllBytes(), StandardCharsets.UTF_8).lines()
                    .filter(l -> !l.isBlank() && !l.startsWith("#"))
                    .map(l -> l.split("\t", -1)).toList();
        }
    }

    private final SchoolDomains domains = new SchoolDomains(SchoolDomains.repositoryList(), "");

    @Test
    void everyNamedKeyIsAKeyTheSchoolRuleCanProduce() throws IOException {
        // cs.snu.ac.kr·ac.kr 같은 키, 묶음 없는 ac.kr 밖 키, 묶음의 대표가 아닌 키는 아무도 받지 못하는 이름이 된다.
        for (String[] r : rows("school/schools.tsv")) {
            assertThat(domains.schoolOf("a@" + r[0])).as(r[0]).contains(r[0]);
        }
    }

    @Test
    void schoolsHaveFourColumnsUniqueKeysAndCleanDistinctNames() throws IOException {
        Map<String, String> keyByName = new HashMap<>();
        Map<String, String> seen = new HashMap<>();
        List<String[]> rows = rows("school/schools.tsv");
        assertThat(rows).hasSizeGreaterThan(300);
        for (String[] r : rows) {
            assertThat(r).as(String.join("|", r)).hasSize(4);
            assertThat(seen.put(r[0], r[1])).as("중복 키 " + r[0]).isNull();
            assertThat(r[1]).as(r[0]).isNotBlank().isEqualTo(r[1].strip());
            String other = keyByName.put(r[1], r[0]);
            assertThat(other).as("서로 다른 키의 같은 이름 " + r[1] + ": " + other + ", " + r[0]).isNull();
        }
    }

    @Test
    void overridesHaveSourcesStayShortAndTheirKeysAreNamed() throws IOException {
        List<String[]> overrides = rows("school/school-overrides.tsv");
        assertThat(overrides).hasSizeLessThanOrEqualTo(40);
        Map<String, String> names = new HashMap<>();
        for (String[] r : rows("school/schools.tsv")) {
            names.put(r[0], r[1]);
        }
        for (String[] r : overrides) {
            assertThat(r).as(r[0]).hasSize(4);
            assertThat(r[3]).as("출처 " + r[0]).isNotBlank();
            assertThat(names).as("대표 키 " + r[0]).containsKey(r[0]);
            if (!r[2].isEmpty()) {
                assertThat(names.get(r[0])).as("손 관리 이름 " + r[0]).isEqualTo(r[2]);
            }
        }
    }
}
