package com.camgong.auth;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

/** 009 plan 결정 1: 학교 키 판정과 추가 목록 설정 형식. */
class SchoolDomainsTest {

    private final SchoolDomains acKrOnly = new SchoolDomains("");
    private final SchoolDomains withExtra = new SchoolDomains("skku.edu=skku.edu,g.skku.edu;sogang.ac.kr=sogang.ac.kr,sg.ac.kr");

    @ParameterizedTest
    @CsvSource({
            "kim@snu.ac.kr, snu.ac.kr",
            "lee@cs.snu.ac.kr, snu.ac.kr",
            "a@x.y.korea.ac.kr, korea.ac.kr",
            "'  Kim@SNU.AC.KR ', snu.ac.kr",
            "a@my-univ.ac.kr, my-univ.ac.kr"})
    void acKrDomainsAreSchoolsByTheirLabelBeforeAcKr(String email, String school) {
        assertThat(acKrOnly.schoolOf(email)).contains(school);
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "a@ac.kr", "a@fakeac.kr", "a@stanford.edu", "a@gmail.com", "a@snu.ac.kr.evil.com",
            "a@.ac.kr", "a@snu..ac.kr", "a@b@snu.ac.kr", "@snu.ac.kr", "snu.ac.kr", "a@snu.ac.kr.", "a@sn_u.ac.kr",
            "a@한국.ac.kr", "a@ｓｎｕ.ac.kr"})                     // 아스키가 아닌 도메인(퓨니코드 변환·NFKC 정규화를 하지 않는다)
    void otherDomainsAreNotSchools(String email) {
        assertThat(acKrOnly.schoolOf(email)).isEmpty();
        assertThat(withExtra.schoolOf(email)).isEmpty();
    }

    @ParameterizedTest
    @CsvSource({
            "a@skku.edu, skku.edu",
            "a@g.skku.edu, skku.edu",
            "a@mail.g.skku.edu, skku.edu",
            "a@G.SKKU.EDU, skku.edu"})
    void groupedDomainsAndTheirSubdomainsShareTheGroupsKey(String email, String school) {
        assertThat(withExtra.schoolOf(email)).contains(school);
        assertThat(acKrOnly.schoolOf(email)).isEmpty();
    }

    /**
     * 지금 동작 고정(018 FR-015). 규칙은 ac.kr 바로 앞 라벨만 보고 DNS 라벨 규칙(하이픈 위치, 63자)은 따지지 않는다.
     * DNS에 있을 수 없는 도메인은 인증 메일을 받지 못해 가입이 끝나지 않으므로 그대로 둔다.
     */
    @ParameterizedTest
    @CsvSource({
            "a@-snu.ac.kr, -snu.ac.kr",
            "a@snu-.ac.kr, snu-.ac.kr",
            "a@ac.kr.ac.kr, kr.ac.kr",
            "a@snu.ac.kr.ac.kr, kr.ac.kr",
            "a@xn--3e0b707e.ac.kr, xn--3e0b707e.ac.kr"})
    void theAcKrRuleTakesTheLabelBeforeTheLastAcKrWithoutDnsLabelChecks(String email, String school) {
        assertThat(acKrOnly.schoolOf(email)).contains(school);
    }

    @Test
    void labelsLongerThanDnsAllowsStillBecomeKeys() {
        String label = "a".repeat(64);
        assertThat(acKrOnly.schoolOf("x@" + label + ".ac.kr")).contains(label + ".ac.kr");
    }

    @Test
    void groupsWinOverTheAcKrRule() {
        // sg.ac.kr 은 ac.kr 규칙이면 sg.ac.kr 이지만, 묶음이 먼저라 sogang.ac.kr 이다
        assertThat(withExtra.schoolOf("a@sg.ac.kr")).contains("sogang.ac.kr");
        assertThat(withExtra.schoolOf("a@cs.sg.ac.kr")).contains("sogang.ac.kr");
        assertThat(acKrOnly.schoolOf("a@sg.ac.kr")).contains("sg.ac.kr");
    }

    @Test
    void groupMatchingIsOnDotBoundaries() {
        assertThat(withExtra.schoolOf("a@xskku.edu")).isEmpty();
        assertThat(withExtra.schoolOf("a@skku.edu.evil.com")).isEmpty();
    }

    /** 부모 따라가기 전에 도메인 모양부터 본다. 없으면 잘못된 라벨이 붙어도 묶음 키를 받는다. */
    @ParameterizedTest
    @ValueSource(strings = { "a@.skku.edu", "a@x_y.g.skku.edu" })
    void malformedLabelsInFrontOfAGroupDomainAreNotSchools(String email) {
        assertThat(withExtra.schoolOf(email)).isEmpty();
    }

    @Test
    void theKeyIsWhatTheOperatorWroteWhateverTheOrder() {
        SchoolDomains reordered = new SchoolDomains("skku.edu=g.skku.edu,skku.edu;sogang.ac.kr=sg.ac.kr,sogang.ac.kr");
        assertThat(reordered.schoolOf("a@skku.edu")).contains("skku.edu");
        assertThat(reordered.schoolOf("a@g.skku.edu")).contains("skku.edu");
        // 키가 묶음의 도메인 가운데 하나일 필요는 없다
        assertThat(new SchoolDomains("hanyang.ac.kr=hanyang.ac.kr,hy.edu").schoolOf("a@hy.edu")).contains("hanyang.ac.kr");
        // 같은 묶음 안에서는 하위 도메인을 함께 적어도 된다
        assertThat(new SchoolDomains("u.edu=u.edu,mail.u.edu").schoolOf("a@x.mail.u.edu")).contains("u.edu");
    }

    @Test
    void blankOrMissingConfigMeansAcKrOnlyAndSpacesAroundEntriesAreIgnored() {
        assertThat(new SchoolDomains((String) null).schoolOf("a@skku.edu")).isEmpty();
        assertThat(new SchoolDomains("   ").schoolOf("a@snu.ac.kr")).contains("snu.ac.kr");
        assertThat(new SchoolDomains(" SKKU.edu = SKKU.edu , g.skku.edu ; b.edu=b.edu ").schoolOf("a@g.skku.edu"))
                .contains("skku.edu");
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "skku.edu=skku.edu,,g.skku.edu",          // 빈 도메인
            "skku.edu=skku.edu, ",
            "skku.edu=",
            "=skku.edu",                              // 빈 키
            "skku.edu=skku.edu;",                     // 빈 묶음
            ";skku.edu=skku.edu",
            "skku.edu,g.skku.edu",                    // 키 없음(옛 형식)
            "a.edu=a.edu;a.edu=b.edu",                // 같은 키가 두 묶음
            "a.edu=a.edu,x.edu;b.edu=X.EDU",          // 다른 묶음에 같은 도메인
            "skku.edu=skku.edu;g.edu=g.skku.edu",     // 다른 묶음의 하위 도메인
            "g.edu=mail.g.skku.edu;skku.edu=skku.edu",
            "a@skku.edu=a@skku.edu",                  // 도메인 형식이 아님
            "skku=skku.edu",
            "skku.edu=skku",
            "skku.edu=skku.edu.",
            "skku.edu=sk ku.edu",
            "x.edu=ac.kr",                            // 모든 ac.kr 학교가 한 묶음이 된다
            "x.edu=AC.KR",
            "a.edu=x.edu;x.edu=y.edu",                // 키가 다른 묶음의 도메인
            "a.edu=x.edu;m.x.edu=y.edu"})             // 키가 다른 묶음 도메인의 하위 도메인
    void malformedConfigFailsAtStartup(String spec) {
        assertThatThrownBy(() -> new SchoolDomains(spec)).isInstanceOf(IllegalArgumentException.class);
    }

    // --- 018: 저장소 손 관리 목록(school/school-overrides.tsv) + 운영 설정 ---

    private static final String FILE = SchoolDomains.repositoryList();
    private final SchoolDomains repo = new SchoolDomains(FILE, "");

    @ParameterizedTest
    @CsvSource({
            "a@g.skku.edu, skku.edu",
            "a@skku.edu, skku.edu",
            "a@soongsil.ac.kr, ssu.ac.kr",
            "a@ssu.ac.kr, ssu.ac.kr",
            "a@sm.ac.kr, sookmyung.ac.kr",
            "a@sookmyung.ac.kr, sookmyung.ac.kr",
            "a@gwnu.ac.kr, kangwon.ac.kr",
            "a@kangnung.ac.kr, kangnung.ac.kr",     // 근거가 DNS 뿐이라 묶지 않았다(2026-12-24 조사)
            "a@gntech.ac.kr, gntech.ac.kr",
            "a@keimyung.ac.kr, keimyung.ac.kr",
            "a@cbu.ac.kr, cbu.ac.kr",
            "a@jnue.ac.kr, jnue.ac.kr",
            "a@gs.cwnu.ac.kr, changwon.ac.kr",
            "a@s.scnu.ac.kr, sunchon.ac.kr",
            "a@stu.kmu.ac.kr, kmu.ac.kr",
            "a@ewhain.net, ewha.ac.kr",
            "a@handong.edu, handong.edu",
            "a@sangmyung.kr, smu.ac.kr",
            "a@kcu.ac, kcu.ac",
            "a@dgu.ac.kr, dongguk.edu",
            "a@pukyong.ac.kr, pknu.ac.kr",
            "a@ynu.ac.kr, yu.ac.kr",
            "a@cbnu.ac.kr, chungbuk.ac.kr",
            "a@kku.ac.kr, kku.ac.kr",
            "a@konkuk.ac.kr, konkuk.ac.kr",
            "a@dongguk.ac.kr, dongguk.ac.kr",
            "a@khu.ac.kr, khu.ac.kr",
            "a@kcu.ac.kr, kcu.ac.kr",
            "a@cs.snu.ac.kr, snu.ac.kr"})
    void theRepositoryListDecidesTheSchoolBeforeTheAcKrRule(String email, String school) {
        assertThat(repo.schoolOf(email)).contains(school);
    }

    @ParameterizedTest
    @ValueSource(strings = { "a@gmail.com", "a@xskku.edu", "a@skku.edu.evil.com", "a@ewhain.net.evil.com", "a@kcu.ac.evil",
            "a@x_y.soongsil.ac.kr", "a@.sm.ac.kr" })     // 잘못된 라벨이 묶음 도메인 앞에 붙은 주소
    void theRepositoryListOnlyMatchesOnDotBoundaries(String email) {
        assertThat(repo.schoolOf(email)).isEmpty();
    }

    @Test
    void operatorGroupsThatDoNotOverlapTheFileAreAdded() {
        SchoolDomains both = new SchoolDomains(FILE, "sogang.ac.kr=sogang.ac.kr,sg.ac.kr");
        assertThat(both.schoolOf("a@sg.ac.kr")).contains("sogang.ac.kr");
        assertThat(both.schoolOf("a@g.skku.edu")).contains("skku.edu");
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "skku.edu=skku.edu",                     // 키가 파일 키와 같다
            "x.edu=ewhain.net",                      // 도메인이 파일 묶음의 도메인과 같다
            "x.edu=g.skku.edu",                      // 파일 묶음의 하위 도메인
            "x.edu=mail.soongsil.ac.kr",
            "x.edu=edu.kcu.ac,kcu.ac",
            "soongsil.ac.kr=foo.edu",                // 키가 파일 묶음의 도메인
            "g.skku.edu=foo.edu",                    // 키가 파일 묶음 도메인의 하위 도메인
            "x.edu=x.edu;ssu.ac.kr=ssu.ac.kr"})
    void operatorGroupsThatOverlapTheFileFailAtStartupNamingBothSides(String spec) {
        assertThatThrownBy(() -> new SchoolDomains(FILE, spec)).isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("school-overrides.tsv").hasMessageContaining("행")
                .hasMessageContaining("extra-school-domains");
    }

    @Test
    void anOperatorDomainThatIsTheParentOfAFileDomainFails() {
        SchoolDomains file = new SchoolDomains("a.example.edu\ta.example.edu\t\t출처\n", "");
        assertThat(file.schoolOf("a@x.a.example.edu")).contains("a.example.edu");
        assertThatThrownBy(() -> new SchoolDomains("a.example.edu\ta.example.edu\t\t출처\n", "e.edu=example.edu"))
                .isInstanceOf(IllegalArgumentException.class).hasMessageContaining("1행");
    }

    @Test
    void fileErrorsNameTheLineNumberCountingCommentsAndBlankLines() {
        String file = "# 머리\n\nskku.edu\tskku.edu\t\t출처\nx.edu\tx.edu\t\t\n";
        assertThatThrownBy(() -> new SchoolDomains(file, "")).isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("school-overrides.tsv").hasMessageContaining("4행").hasMessageContaining("출처");
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "x.edu\tx.edu\t\t",                          // 출처 빈칸
            "x.edu\tx.edu\t\t  ",
            "x.edu\tx.edu\t출처",                         // 열 3개
            "x.edu\tx.edu\t\t출처\t더",                   // 열 5개
            "x.edu x.edu  출처",                          // 탭이 아니다
            "x.edu\tx.edu,,y.edu\t\t출처",               // 빈 도메인
            "x.edu\t\t\t출처",
            "x\tx.edu\t\t출처",                           // 키 형식
            "x.edu\tac.kr\t\t출처",                       // ac.kr 자체
            "x.edu\tx.edu\t\t출처\nx.edu\ty.edu\t\t출처",  // 같은 키 두 줄
            "x.edu\tx.edu\t\t출처\ny.edu\tx.edu\t\t출처",  // 같은 도메인 두 줄
            "x.edu\tx.edu\t\t출처\ny.edu\tm.x.edu\t\t출처", // 다른 줄의 하위 도메인
            "x.edu\ty.edu\t\t출처\ny.edu\tz.edu\t\t출처"})  // 키가 다른 줄의 도메인
    void malformedFileFailsAtStartup(String file) {
        assertThatThrownBy(() -> new SchoolDomains(file, "")).isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("school-overrides.tsv");
    }

    @Test
    void aKeyThatIsNotOneOfItsDomainsStillCannotBeUsedTwice() {
        // 키가 도메인이 아니면 도메인·키 검사로는 안 걸린다. 두 묶음이 한 학교로 조용히 합쳐지지 않게 키 중복만으로도 실패한다.
        assertThatThrownBy(() -> new SchoolDomains("h.edu=a.edu;h.edu=b.edu")).isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("같은 키");
        assertThatThrownBy(() -> new SchoolDomains("h.edu\ta.edu\t\t출처\n", "h.edu=b.edu"))
                .isInstanceOf(IllegalArgumentException.class).hasMessageContaining("1행").hasMessageContaining("같은 키");
    }

    @Test
    void anEmptyFileMeansNoGroups() {
        assertThat(new SchoolDomains("# 머리만\n", "").schoolOf("a@skku.edu")).isEmpty();
    }

    @Test
    void theRepositoryListIsWhatTheSpringBeanUses() {
        var props = new AuthProperties("sogang.ac.kr=sogang.ac.kr,sg.ac.kr", null, null, null, null, null, true, 4, null,
                null, null, 20);
        SchoolDomains bean = new SchoolDomains(props);
        assertThat(bean.schoolOf("a@g.skku.edu")).contains("skku.edu");
        assertThat(bean.schoolOf("a@sg.ac.kr")).contains("sogang.ac.kr");
    }

    @Test
    void keysAndDomainsLongerThanTheSchoolColumnFailAtStartup() {
        String longest = "a".repeat(249) + ".edu";                 // 253자: 컬럼에 들어간다
        String tooLong = "a".repeat(250) + ".edu";                 // 254자
        assertThat(new SchoolDomains(longest + "=" + longest).schoolOf("x@" + longest)).contains(longest);
        assertThatThrownBy(() -> new SchoolDomains(tooLong + "=b.edu")).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new SchoolDomains("b.edu=" + tooLong)).isInstanceOf(IllegalArgumentException.class);
    }
}
