package com.camgong.auth;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

/** 018 plan 결정 5, 7의 2: 학교 키 → 표시 이름(school/schools.tsv). */
class SchoolNamesTest {

    private final SchoolNames names = new SchoolNames();
    private final SchoolDomains domains = new SchoolDomains(SchoolDomains.repositoryList(), "");

    private String nameForEmail(String email) {
        return domains.schoolOf(email).flatMap(names::nameOf).orElse(null);
    }

    @ParameterizedTest
    @CsvSource({
            "khu.ac.kr, 경희대",
            "snu.ac.kr, 서울대",
            "korea.ac.kr, 고려대",
            "yonsei.ac.kr, 연세대",
            "skku.edu, 성균관대",
            "ewha.ac.kr, 이화여대",
            "konkuk.ac.kr, 건국대",
            "kku.ac.kr, 건국대 글로컬",
            "dongguk.edu, 동국대",
            "dongguk.ac.kr, 동국대 WISE",
            "kopo.ac.kr, 폴리텍",
            "kongju.ac.kr, 공주대",                 // 앞의 국립을 뗀다
            "kdischool.ac.kr, 한국개발연구원국제정책대학원대학교"})   // 대학원대학교는 정식 이름
    void knownKeysHaveTheirDisplayName(String school, String name) {
        assertThat(names.nameOf(school)).contains(name);
    }

    @ParameterizedTest
    @CsvSource({
            "knsu.ac.kr, 한체대",
            "kumoh.ac.kr, 금오공대",
            "kaist.ac.kr, KAIST",
            "postech.ac.kr, 포스텍",
            "koreatech.ac.kr, 코리아텍",
            "karts.ac.kr, 한예종",
            "knou.ac.kr, 방송대",
            "inhatc.ac.kr, 인하공전"})
    void theExceptionTableWinsOverTheRules(String school, String name) {
        assertThat(names.nameOf(school)).contains(name);
    }

    /** spec Edge Cases: 앞 글자만 보면 다른 학교로 읽히는 키. 가입 메일 → 학교 키 → 이름까지 본다. */
    @ParameterizedTest
    @CsvSource({
            "a@jeju.ac.kr, 제주국제대", "a@jejunu.ac.kr, 제주대", "a@cju.ac.kr, 청주대",
            "a@kcu.ac, 숭실사이버대", "a@koreacu.ac.kr, 고려사이버대",
            "a@knu.ac.kr, 경북대", "a@kangwon.ac.kr, 강원대", "a@kongju.ac.kr, 공주대",
            "a@cnu.ac.kr, 충남대", "a@cwnu.ac.kr, 창원대", "a@cbnu.ac.kr, 충북대",
            "a@kmu.ac.kr, 계명대", "a@kookmin.ac.kr, 국민대", "a@kmou.ac.kr, 한국해양대",
            "a@sch.ac.kr, 순천향대", "a@scnu.ac.kr, 순천대",
            "a@du.ac.kr, 동서울대", "a@dsu.ac.kr, 동신대", "a@dongseo.ac.kr, 동서대",
            "a@g.skku.edu, 성균관대", "a@soongsil.ac.kr, 숭실대", "a@ssu.ac.kr, 숭실대", "a@sm.ac.kr, 숙명여대",
            "a@gwnu.ac.kr, 강원대", "a@ewhain.net, 이화여대", "a@sangmyung.kr, 상명대", "a@handong.edu, 한동대",
            "a@cs.snu.ac.kr, 서울대"})
    void confusableKeysGetTheRightSchool(String email, String name) {
        assertThat(nameForEmail(email)).isEqualTo(name);
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "seonam.ac.kr",       // 폐교(서남대)
            "aumc.ac.kr",         // 대학병원
            "ekgu.ac.kr",         // 원격교육원
            "school.ac.kr",       // 목록에 없는 키(테스트 회원)
            "kcu.ac.kr"})         // 강서대의 옛 KC대 도메인: KESS 홈페이지가 아니라 이름이 없다(옛 별칭은 묶지 않는다)
    void keysWithoutANameAreEmpty(String school) {
        assertThat(names.nameOf(school)).isEmpty();
    }

    @Test
    void readsOnlyTheFirstTwoColumnsAndSkipsCommentsAndBlankLines() {
        SchoolNames small = new SchoolNames("# 머리\n\na.ac.kr\t에이대\t에이대학교\t대학교\nb.edu\t비대\t\t손\n");
        assertThat(small.nameOf("a.ac.kr")).contains("에이대");
        assertThat(small.nameOf("b.edu")).contains("비대");
        assertThat(small.nameOf("c.ac.kr")).isEmpty();
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "a.ac.kr\t에이대\t에이대학교",               // 열 3개
            "a.ac.kr\t\t에이대학교\t대학교",             // 이름 빈칸
            "a.ac.kr\t 에이대\t에이대학교\t대학교",        // 앞뒤 공백
            "\t에이대\t에이대학교\t대학교",               // 키 빈칸
            "a.ac.kr\t에이대\tx\ty\na.ac.kr\t에이\tx\ty"})  // 같은 키 두 줄
    void malformedFilesFailAtStartup(String file) {
        assertThatThrownBy(() -> new SchoolNames(file)).isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("schools.tsv");
    }
}
