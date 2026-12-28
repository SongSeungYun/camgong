package com.camgong.groupbuy.query;

import static com.camgong.support.GroupBuySeed.groupBuy;
import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.containsInAnyOrder;
import static org.hamcrest.Matchers.everyItem;
import static org.hamcrest.Matchers.hasSize;
import static org.hamcrest.Matchers.is;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.util.Map;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

import com.camgong.support.GroupBuyBodies;
import com.camgong.support.IntegrationTestBase;
import com.jayway.jsonpath.JsonPath;

import tools.jackson.databind.json.JsonMapper;

/** 009 US2: 학교 범위(목록·검색·상세·참여)와 비로그인 전국 목록. 기본 시드 회원 1~3 은 school.ac.kr 이다. */
class SchoolScopeIT extends IntegrationTestBase {

    private static final String OTHER = "other.ac.kr";
    private static final long OTHER_ORGANIZER = 10L;
    private static final long OTHER_MEMBER = 11L;
    private static final JsonMapper JSON = JsonMapper.builder().build();

    private long a1;
    private long a2;
    private long b1;
    private long b2;
    private long b3;

    @BeforeEach
    void twoSchools() {
        seedMember(OTHER_ORGANIZER, "다른학교개설", OTHER);
        seedMember(OTHER_MEMBER, "다른학교회원", OTHER);
        a1 = groupBuy().title("우리 햇반").insert(jdbc);
        a2 = groupBuy().title("우리 생수").category("DAILY").insert(jdbc);
        b1 = groupBuy().organizer(OTHER_ORGANIZER).title("저쪽 라면").insert(jdbc);
        b2 = groupBuy().organizer(OTHER_ORGANIZER).title("저쪽 휴지").category("DAILY").insert(jdbc);
        b3 = groupBuy().organizer(OTHER_ORGANIZER).title("저쪽 과자").insert(jdbc);
    }

    private ResultActions list(String query, long asMember) throws Exception {
        return mockMvc.perform(get("/api/groupbuys" + query).with(as(asMember)));
    }

    private ResultActions anonymous(String query) throws Exception {
        return mockMvc.perform(get("/api/groupbuys" + query));
    }

    private static Integer[] ids(long... values) {
        Integer[] out = new Integer[values.length];
        for (int i = 0; i < values.length; i++) {
            out[i] = (int) values[i];
        }
        return out;
    }

    // --- T006 ---

    @Test
    void aNewGroupBuyBelongsToTheOrganizersSchool() throws Exception {
        long mine = openGroupBuy();
        String location = mockMvc.perform(post("/api/groupbuys").with(as(OTHER_ORGANIZER))
                        .contentType(MediaType.APPLICATION_JSON).content(GroupBuyBodies.json(GroupBuyBodies.valid())))
                .andExpect(status().isCreated()).andReturn().getResponse().getHeader("Location");
        long theirs = Long.parseLong(location.substring(location.lastIndexOf('/') + 1));

        assertThat(jdbc.queryForObject("SELECT school FROM group_buy WHERE id = ?", String.class, mine)).isEqualTo(SCHOOL);
        assertThat(jdbc.queryForObject("SELECT school FROM group_buy WHERE id = ?", String.class, theirs)).isEqualTo(OTHER);
    }

    @Test
    void aSchoolInTheCreateBodyIsIgnored() throws Exception {
        long id = openGroupBuy(GroupBuyBodies.with(GroupBuyBodies.valid(), "school", OTHER));
        assertThat(jdbc.queryForObject("SELECT school FROM group_buy WHERE id = ?", String.class, id)).isEqualTo(SCHOOL);
    }

    // --- T007 ---

    @Test
    void aMemberSeesOnlyTheirSchoolAndTheSchoolParameterIsIgnored() throws Exception {
        list("", PARTICIPANT).andExpect(status().isOk())
                .andExpect(jsonPath("$.items[*].id", containsInAnyOrder(ids(a1, a2))))
                .andExpect(jsonPath("$.items[*].school", everyItem(is(SCHOOL))));
        list("?school=" + OTHER, PARTICIPANT).andExpect(status().isOk())
                .andExpect(jsonPath("$.items[*].id", containsInAnyOrder(ids(a1, a2))));
        list("", OTHER_MEMBER).andExpect(status().isOk())
                .andExpect(jsonPath("$.items[*].id", containsInAnyOrder(ids(b1, b2, b3))))
                .andExpect(jsonPath("$.items[*].school", everyItem(is(OTHER))));
    }

    @Test
    void searchingForAnotherSchoolsWordFindsNothing() throws Exception {
        list("?q=라면", PARTICIPANT).andExpect(status().isOk()).andExpect(jsonPath("$.items", hasSize(0)));
        list("?q=라면", OTHER_MEMBER).andExpect(jsonPath("$.items[*].id", containsInAnyOrder(ids(b1))));
    }

    @Test
    void anonymousListIsNationwideWithTheSchoolOnEachCard() throws Exception {
        anonymous("").andExpect(status().isOk())
                .andExpect(jsonPath("$.items[*].id", containsInAnyOrder(ids(a1, a2, b1, b2, b3))));
        anonymous("?school=" + OTHER).andExpect(status().isOk())
                .andExpect(jsonPath("$.items[*].id", containsInAnyOrder(ids(b1, b2, b3))))
                .andExpect(jsonPath("$.items[*].school", everyItem(is(OTHER))));
        anonymous("?school=OTHER.AC.KR").andExpect(jsonPath("$.items[*].id", containsInAnyOrder(ids(b1, b2, b3))));
        anonymous("?school=nowhere.ac.kr").andExpect(status().isOk()).andExpect(jsonPath("$.items", hasSize(0)));
        anonymous("?school=").andExpect(jsonPath("$.items", hasSize(5)));
    }

    @Test
    void anInvalidOrExpiredSessionCookieGetsTheNationwideListNot401() throws Exception {
        mockMvc.perform(get("/api/groupbuys").cookie(new jakarta.servlet.http.Cookie("camgong_session", "forged")))
                .andExpect(status().isOk()).andExpect(jsonPath("$.items", hasSize(5)));
        list("", PARTICIPANT).andExpect(jsonPath("$.items", hasSize(2)));
        clock.advance(java.time.Duration.ofDays(15));   // as() 가 만든 세션이 14일 만료를 넘긴다
        // 시드 마감(7일)이 지나 PENDING_CLOSE 로 보인다. 만료된 세션은 비로그인이라 전국 5건이다(학교로 거르면 2건)
        mockMvc.perform(get("/api/groupbuys?status=PENDING_CLOSE").cookie(new jakarta.servlet.http.Cookie("camgong_session",
                "test-session-" + PARTICIPANT))).andExpect(status().isOk()).andExpect(jsonPath("$.items", hasSize(5)));
    }

    /**
     * 015 계약(막힌 회원의 세션은 다음 요청부터 없는 세션)·010 계약(탈퇴한 회원의 세션은 없는 세션): 공개 목록은 비로그인처럼 전국이고
     * {@code school} 을 쓴다. 상세는 401 이다. as() 는 세션 행을 다시 넣어 막기·탈퇴 커밋 뒤 삭제에서 빠진 세션과 같다.
     */
    @Test
    void aBlockedOrWithdrawnMembersSessionIsAnonymousForTheListAnd401ForTheDetail() throws Exception {
        long withdrawing = 12L;
        seedOperator();
        seedLoginMember(withdrawing, "w@school.ac.kr", "탈퇴자", "password1");
        long basis = groupBuy().organizer(PARTICIPANT).status("COMPLETED").quantities(24, 24).insert(jdbc);
        for (long member : new long[] { PARTICIPANT, withdrawing }) {
            list("?school=" + OTHER, member).andExpect(jsonPath("$.items[*].id", containsInAnyOrder(ids(a1, a2))));
        }

        mockMvc.perform(post("/api/operator/groupbuys/" + basis + "/organizer/block").with(as(OPERATOR)))
                .andExpect(status().isNoContent());
        mockMvc.perform(post("/api/auth/withdraw").with(as(withdrawing)).contentType(MediaType.APPLICATION_JSON)
                .content(GroupBuyBodies.json(Map.of("password", "password1")))).andExpect(status().isNoContent());

        for (long member : new long[] { PARTICIPANT, withdrawing }) {
            list("", member).andExpect(status().isOk())
                    .andExpect(jsonPath("$.items[*].id", containsInAnyOrder(ids(a1, a2, b1, b2, b3))));
            list("?school=" + OTHER, member).andExpect(status().isOk())
                    .andExpect(jsonPath("$.items[*].id", containsInAnyOrder(ids(b1, b2, b3))));
            mockMvc.perform(get("/api/groupbuys/" + a1).with(as(member))).andExpect(status().isUnauthorized())
                    .andExpect(jsonPath("$.title").value("UNAUTHENTICATED"));
        }
    }

    @Test
    void theAnonymousSchoolFilterIsAnExactKeyNotAPattern() throws Exception {
        for (String school : new String[] { "other", "ac.kr", "x.other.ac.kr", "%", "%.ac.kr", "other_ac.kr" }) {
            mockMvc.perform(get("/api/groupbuys").param("school", school)).andExpect(status().isOk())
                    .andExpect(jsonPath("$.items", hasSize(0)));
        }
        // 키처럼 앞뒤 공백(전각 포함)은 지운다
        mockMvc.perform(get("/api/groupbuys").param("school", "\u3000" + OTHER + " ")).andExpect(status().isOk())
                .andExpect(jsonPath("$.items[*].id", containsInAnyOrder(ids(b1, b2, b3))));
    }

    @Test
    void anonymousSchoolFilterCombinesWithCategoryWordsAndSort() throws Exception {
        anonymous("?school=" + OTHER + "&category=DAILY").andExpect(jsonPath("$.items[*].id", containsInAnyOrder(ids(b2))));
        anonymous("?school=" + OTHER + "&q=과자").andExpect(jsonPath("$.items[*].id", containsInAnyOrder(ids(b3))));
        anonymous("?school=" + SCHOOL + "&sort=deadline").andExpect(jsonPath("$.items[*].id", containsInAnyOrder(ids(a1, a2))));
    }

    @Test
    void pagingStaysInsideTheSchool() throws Exception {
        String body = anonymous("?school=" + OTHER + "&size=2").andExpect(jsonPath("$.items", hasSize(2)))
                .andReturn().getResponse().getContentAsString();
        String cursor = JsonPath.read(body, "$.nextCursor");
        anonymous("?school=" + OTHER + "&size=2&cursor=" + cursor).andExpect(status().isOk())
                .andExpect(jsonPath("$.items[*].id", containsInAnyOrder(ids(b1))))
                .andExpect(jsonPath("$.nextCursor").value((Object) null));

        String memberBody = list("?size=1", PARTICIPANT).andReturn().getResponse().getContentAsString();
        String memberCursor = JsonPath.read(memberBody, "$.nextCursor");
        list("?size=1&cursor=" + memberCursor, PARTICIPANT).andExpect(status().isOk())
                .andExpect(jsonPath("$.items[*].id", containsInAnyOrder(ids(a1))));
    }

    @Test
    void searchPagesInsideTheSchoolMatchTheNationwideOrder() throws Exception {
        // 두 학교 공구를 번갈아 열어 id 가 섞이게 한다. 로그인 검색을 2건씩 끝까지 넘긴 결과 = 내 학교 일치 공구의 id 역순
        java.util.List<Long> mine = new java.util.ArrayList<>(java.util.List.of(a1, a2));
        for (int i = 0; i < 7; i++) {
            mine.add(groupBuy().title("우리 공통 " + i).insert(jdbc));
            groupBuy().organizer(OTHER_ORGANIZER).title("저쪽 공통 " + i).insert(jdbc);
        }
        java.util.List<Long> expected = mine.stream().filter(id -> id > b3).sorted(java.util.Comparator.reverseOrder()).toList();
        assertThat(allPages("?q=" + "공통" + "&size=2")).containsExactlyElementsOf(expected);
    }

    /** 회원 PARTICIPANT 로 목록을 커서로 끝까지 넘기며 id 를 모은다. */
    private java.util.List<Long> allPages(String query) throws Exception {
        java.util.List<Long> seen = new java.util.ArrayList<>();
        String cursor = null;
        do {
            String body = list(query + (cursor == null ? "" : "&cursor=" + cursor), PARTICIPANT).andExpect(status().isOk())
                    .andReturn().getResponse().getContentAsString();
            java.util.List<Integer> ids = JsonPath.read(body, "$.items[*].id");
            ids.forEach(id -> seen.add(id.longValue()));
            cursor = JsonPath.read(body, "$.nextCursor");
        } while (cursor != null);
        return seen;
    }

    @Test
    void aSchoolScopedLatestListOrdersBySchoolFirstSoTheSchoolIndexIsUsed() throws Exception {
        // 결과 순서는 같지만, ORDER BY id 만 쓰면 검색어·커서가 붙은 쿼리가 PRIMARY 역방향으로 다른 학교 행까지 훑는다(관제탑 EXPLAIN).
        com.camgong.support.QueryCountInspector.reset();
        list("?q=" + "우리" + "&cursor="
                + PageCursor.latest(Long.MAX_VALUE).encode(), PARTICIPANT).andExpect(status().isOk());
        // Hibernate 는 select 목록에 있는 열을 위치로 쓴다: 10 = school, 1 = id
        assertThat(com.camgong.support.QueryCountInspector.statements()).anySatisfy(sql ->
                assertThat(sql).contains("gb1_0.school from group_buy").endsWith("order by 10 desc,1 desc limit ?"));

        com.camgong.support.QueryCountInspector.reset();
        anonymous("?q=" + "우리").andExpect(status().isOk());
        assertThat(com.camgong.support.QueryCountInspector.statements()).anySatisfy(sql ->
                assertThat(sql).contains("from group_buy").endsWith("order by 1 desc limit ?"));
    }

    @Test
    void deadlinePagesInsideTheSchoolCoverEveryGroupBuyOnce() throws Exception {
        // 두 학교 공구의 마감을 같게 맞춰 마감순 커서의 동점 처리까지 학교 안에서 도는지 본다
        for (int i = 0; i < 5; i++) {
            java.time.Instant deadline = START.plus(java.time.Duration.ofDays(1 + i % 2));
            groupBuy().title("우리 마감 " + i).deadline(deadline).insert(jdbc);
            groupBuy().organizer(OTHER_ORGANIZER).title("저쪽 마감 " + i).deadline(deadline).insert(jdbc);
        }
        java.util.List<Long> expected = jdbc.queryForList(
                "SELECT id FROM group_buy WHERE school = ? ORDER BY deadline, id", Long.class, SCHOOL);   // a1·a2 + 5건

        assertThat(expected).hasSize(7);
        assertThat(allPages("?sort=deadline&size=2")).containsExactlyElementsOf(expected);
    }

    @Test
    void schoolLongerThan253CharactersIs400() throws Exception {
        anonymous("?school=" + "a".repeat(254)).andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors[0].field").value("school"));
        list("?school=" + "a".repeat(254), PARTICIPANT).andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors[0].field").value("school"));
        anonymous("?school=" + "a".repeat(253)).andExpect(status().isOk()).andExpect(jsonPath("$.items", hasSize(0)));
    }

    // --- T008 ---

    /** 응답 본문에서 요청마다 다른 instance(경로)만 빼고 비교한다. */
    private Map<?, ?> problem(ResultActions r) throws Exception {
        Map<?, ?> body = JSON.readValue(r.andReturn().getResponse().getContentAsString(), Map.class);
        body.remove("instance");
        return body;
    }

    private void sameAsMissing(String method, String pathTemplate, String body) throws Exception {
        long missing = 999_999L;
        ResultActions other = mockMvc.perform(request(method, pathTemplate.formatted(b1), body).with(as(PARTICIPANT)))
                .andExpect(status().isNotFound());
        ResultActions none = mockMvc.perform(request(method, pathTemplate.formatted(missing), body).with(as(PARTICIPANT)))
                .andExpect(status().isNotFound());
        assertThat(problem(other)).isEqualTo(problem(none));
    }

    private static MockHttpServletRequestBuilder request(String method, String path, String body) {
        MockHttpServletRequestBuilder b = switch (method) {
            case "GET" -> get(path);
            case "POST" -> post(path);
            case "PUT" -> put(path);
            case "DELETE" -> delete(path);
            default -> throw new IllegalArgumentException(method);
        };
        return body == null ? b : b.contentType(MediaType.APPLICATION_JSON).content(body);
    }

    @Test
    void anotherSchoolsGroupBuyLooksExactlyLikeAMissingOne() throws Exception {
        String join = "{\"quantity\":1,\"expectedUnitPrice\":1200}";
        sameAsMissing("GET", "/api/groupbuys/%d", null);
        sameAsMissing("POST", "/api/groupbuys/%d/participations", join);
        sameAsMissing("PUT", "/api/groupbuys/%d/participations/me", join);
        sameAsMissing("DELETE", "/api/groupbuys/%d/participations/me", null);

        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM participation", Integer.class)).isZero();
        assertThat(jdbc.queryForObject("SELECT secured_quantity FROM group_buy WHERE id = ?", Integer.class, b1)).isEqualTo(9);
    }

    @Test
    void organizerOnlyPathsStay403ForAnotherSchoolsMember() throws Exception {
        // spec US2: 수정·취소·체크표는 개설자만 쓰는 경로라 다른 학교 회원에게도 기존 403 이다(404 는 상세·참여만, FR-007)
        updateAs(OTHER_MEMBER, a1, GroupBuyBodies.valid()).andExpect(status().isForbidden());
        cancelAs(OTHER_MEMBER, a1).andExpect(status().isForbidden());
        mockMvc.perform(get("/api/groupbuys/" + a1 + "/check-sheet").with(as(OTHER_MEMBER))).andExpect(status().isForbidden());
        mockMvc.perform(put("/api/groupbuys/" + a1 + "/participations/" + PARTICIPANT + "/payment").with(as(OTHER_MEMBER))
                .contentType(MediaType.APPLICATION_JSON).content("{\"confirmed\":true}")).andExpect(status().isForbidden());

        assertThat(jdbc.queryForObject("SELECT status FROM group_buy WHERE id = ?", String.class, a1)).isEqualTo("OPEN");
        assertThat(jdbc.queryForObject("SELECT title FROM group_buy WHERE id = ?", String.class, a1)).isEqualTo("우리 햇반");
    }

    @Test
    void sameSchoolStillWorks() throws Exception {
        mockMvc.perform(get("/api/groupbuys/" + b1).with(as(OTHER_MEMBER))).andExpect(status().isOk())
                .andExpect(jsonPath("$.school").value(OTHER));
        mockMvc.perform(post("/api/groupbuys/" + b1 + "/participations").with(as(OTHER_MEMBER))
                .contentType(MediaType.APPLICATION_JSON).content("{\"quantity\":1,\"expectedUnitPrice\":1200}"))
                .andExpect(status().isCreated());
        mockMvc.perform(get("/api/groupbuys/" + a1).with(as(PARTICIPANT))).andExpect(status().isOk())
                .andExpect(jsonPath("$.school").value(SCHOOL));
    }
}
