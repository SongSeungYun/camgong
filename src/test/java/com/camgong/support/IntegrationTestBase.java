package com.camgong.support;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.Map;

import org.junit.jupiter.api.BeforeEach;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.context.annotation.Primary;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.RequestPostProcessor;
import org.testcontainers.mysql.MySQLContainer;

import com.camgong.auth.LoggingMailSender;
import org.testcontainers.utility.DockerImageName;

/** 모든 통합 테스트의 기반. 실제 MySQL 8.4 컨테이너(헌법 IV)와 조작 가능한 시계를 쓴다. */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
@Import(IntegrationTestBase.TestClockConfig.class)
public abstract class IntegrationTestBase {

    public static final Instant START = Instant.parse("2026-10-27T00:00:00Z");

    public static final long ORGANIZER = 1L;
    public static final long PARTICIPANT = 2L;
    public static final long OUTSIDER = 3L;
    /** 015 운영자(seedOperator). 시드 회원과 다른 학교다. 주소는 application-test.yml 의 camgong.operator.email 과 같다. */
    public static final long OPERATOR = 900L;
    public static final String OPERATOR_EMAIL = "operator@example.ac.kr";

    // 클래스마다 컨테이너를 다시 띄우지 않도록 JVM당 한 번만 시작한다. 종료는 Ryuk가 맡는다.
    // 컨텍스트마다 Hikari 풀(10개)을 따로 잡아, 기본 한도 151로는 18번째 컨텍스트에서 Too many connections가 난다.
    private static final MySQLContainer MYSQL = new MySQLContainer(DockerImageName.parse("mysql:8.4"))
            .withCommand("--max-connections=500");

    static {
        MYSQL.start();
    }

    @DynamicPropertySource
    static void datasource(DynamicPropertyRegistry registry) {
        // useAffectedRows=true: CreateGuard 영향 행 0/1/2 판정에 필요(docs/spikes.md #1)
        registry.add("spring.datasource.url", () -> MYSQL.getJdbcUrl() + "?useAffectedRows=true");
        registry.add("spring.datasource.username", MYSQL::getUsername);
        registry.add("spring.datasource.password", MYSQL::getPassword);
        registry.add("camgong.auth.bcrypt-cost", () -> 4); // 테스트 속도
        registry.add("camgong.mail.sender", () -> "logging"); // 실제 메일 대신 기록
        registry.add("camgong.auth.cleanup.enabled", () -> false); // 정리는 SessionCleanupIT 가 직접 호출
        registry.add("camgong.withdraw.ledger", LEDGER::toString);  // 010 탈퇴 장부. 테스트마다 비운다
    }

    /** JVM 하나에 장부 파일 하나. 모든 컨텍스트가 같이 쓰므로 테스트 앞뒤로 비운다(새 컨텍스트가 뜰 때 앞 테스트의 줄을 다시 적용하지 않게). */
    protected static final java.nio.file.Path LEDGER = createLedgerPath();

    private static java.nio.file.Path createLedgerPath() {
        try {
            return java.nio.file.Files.createTempDirectory("camgong-ledger").resolve("withdraw-ledger.tsv");
        } catch (java.io.IOException e) {
            throw new java.io.UncheckedIOException(e);
        }
    }

    @org.junit.jupiter.api.AfterEach
    void clearLedgerAfter() throws java.io.IOException {
        clearLedger();
    }

    protected static void clearLedger() throws java.io.IOException {
        java.nio.file.Files.writeString(LEDGER, "");
    }

    @Autowired
    protected MockMvc mockMvc;

    @Autowired
    protected JdbcTemplate jdbc;

    @Autowired
    protected MutableClock clock;

    @Autowired
    protected EventCollector events;

    @Autowired
    protected LoggingMailSender mail;

    @Autowired
    protected org.springframework.security.crypto.password.PasswordEncoder encoder;

    @BeforeEach
    void resetState() throws java.io.IOException {
        clearLedger();
        currentJdbc = jdbc;
        currentClock = clock;
        clock.set(START);
        events.clear();
        mail.clear();
        jdbc.update("DELETE FROM login_session");
        jdbc.update("DELETE FROM pending_signup");
        jdbc.update("DELETE FROM login_attempt");
        jdbc.update("DELETE FROM participation");
        jdbc.update("DELETE FROM group_buy");
        jdbc.update("DELETE FROM notification");
        jdbc.update("DELETE FROM create_guard");
        jdbc.update("DELETE FROM password_reset");
        jdbc.update("DELETE FROM operator_action");
        jdbc.update("DELETE FROM mail_quota");
        jdbc.update("DELETE FROM member");
        seedMember(1, "개설자");
        seedMember(2, "참여자");
        seedMember(3, "외부인");
    }

    @org.springframework.beans.factory.annotation.Value("${spring.datasource.url}")
    private String datasourceUrl;

    private org.springframework.jdbc.core.JdbcTemplate rootJdbc() {
        // information_schema.processlist 는 PROCESS 권한이 필요해 Testcontainers MySQL 의 root(비밀번호 test)로 읽는다.
        return new org.springframework.jdbc.core.JdbcTemplate(
                new org.springframework.jdbc.datasource.DriverManagerDataSource(datasourceUrl, "root", "test"));
    }

    /**
     * 요청이 다른 트랜잭션이 쥔 락에서 **실제로 막혔다**는 것을 DB 상태로 확인한다(시간 추측 sleep 이 아니다):
     * performance_schema.data_lock_waits 에 대기 행이 보이면 누군가 락을 기다리는 중이다. 어떤 문장(FOR UPDATE, 조건부 UPDATE, 낙관적
     * 갱신)이 기다리는지에 관계없이 동작해서 수량 게이트 구현에 묶이지 않는다. 읽으려면 root(비밀번호 test)가 필요하다.
     * 다른 대기가 동시에 있으면 잘못 통과할 수 있으니 호출하는 테스트는 락 대기가 하나뿐인 상황에서만 쓴다. 못 찾으면 테스트를 실패시킨다.
     */
    protected void awaitLockWait(long timeoutMillis) throws InterruptedException {
        awaitLockWaits(1, timeoutMillis);
    }

    /** InnoDB 가 지금까지 찾은 교착 수(lock_deadlocks, 기본으로 켜진 지표). 앞뒤로 비교해 교착이 없었는지 본다. */
    protected long deadlocks() {
        return rootJdbc().queryForObject("SELECT `COUNT` FROM information_schema.INNODB_METRICS WHERE NAME = 'lock_deadlocks'",
                Long.class);
    }

    /** 대기 중인 잠금 요청이 n 개 이상 보일 때까지 기다린다(두 요청이 모두 막혔는지 볼 때). */
    protected void awaitLockWaits(int n, long timeoutMillis) throws InterruptedException {
        var root = rootJdbc();
        long deadline = System.currentTimeMillis() + timeoutMillis;
        while (System.currentTimeMillis() < deadline) {
            Long waits = root.queryForObject("SELECT COUNT(DISTINCT REQUESTING_ENGINE_TRANSACTION_ID) "
                    + "FROM performance_schema.data_lock_waits", Long.class);
            if (waits != null && waits >= n) {
                return;
            }
            Thread.sleep(20);
        }
        throw new IllegalStateException("요청이 락에서 막히지 않았다(performance_schema.data_lock_waits 가 비어 있다)");
    }

    /** 회원 id from..to 를 한꺼번에 시드한다(동시성 시험용 참여자). */
    protected void seedMembers(long from, long to) {
        for (long id = from; id <= to; id++) {
            seedMember(id, "회원" + id);
        }
    }

    /** 시드 회원들의 기본 학교. */
    public static final String SCHOOL = "school.ac.kr";

    /** 시드 회원: 이메일 m{id}@school.ac.kr(학교 school.ac.kr), 비밀번호 해시는 로그인할 수 없는 더미. */
    protected void seedMember(long id, String name) {
        seedMember(id, name, SCHOOL);
    }

    /** 다른 학교 시드 회원: 이메일 m{id}@{school}. */
    protected void seedMember(long id, String name, String school) {
        jdbc.update("INSERT INTO member (id, name, display_name_key, email, email_key, password_hash, "
                + "consent_at, consent_version, created_at, school) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?)",
                id, name, name.toLowerCase(), "m" + id + "@" + school, "m" + id + "@" + school,
                "$2a$04$dummydummydummydummydummydummydummydummydummydummydummy", LocalDateTime.ofInstant(START, ZoneOffset.UTC),
                "v1", LocalDateTime.ofInstant(START, ZoneOffset.UTC), school);
    }

    /** 실제 비밀번호로 로그인할 수 있는 회원. 이메일 키는 소문자 정규화 값이고 학교는 이메일 도메인 그대로다. */
    protected void seedLoginMember(long id, String email, String name, String password) {
        String key = email.trim().toLowerCase();
        jdbc.update("INSERT INTO member (id, name, display_name_key, email, email_key, password_hash, "
                + "consent_at, consent_version, created_at, school) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?)",
                id, name, name.toLowerCase(), email, key, encoder.encode(password),
                LocalDateTime.ofInstant(START, ZoneOffset.UTC), "v1", LocalDateTime.ofInstant(START, ZoneOffset.UTC),
                key.substring(key.indexOf('@') + 1));
    }

    /**
     * INSERT 하고 그 행의 AUTO_INCREMENT id 를 같은 문장의 생성 키로 돌려준다. INSERT 뒤 따로 SELECT LAST_INSERT_ID() 를 부르면 풀에서 다른
     * 커넥션을 받을 수 있어(다른 스레드가 커넥션을 쓰는 동시성 테스트) 0 이나 다른 행의 id 가 나온다(LAST_INSERT_ID 는 커넥션마다 따로다).
     */
    protected static long insertReturningId(JdbcTemplate jdbc, String sql, Object... args) {
        org.springframework.jdbc.support.KeyHolder key = new org.springframework.jdbc.support.GeneratedKeyHolder();
        jdbc.update(c -> {
            java.sql.PreparedStatement ps = c.prepareStatement(sql, java.sql.Statement.RETURN_GENERATED_KEYS);
            new org.springframework.jdbc.core.ArgumentPreparedStatementSetter(args).setValues(ps);
            return ps;
        }, key);
        return key.getKey().longValue();
    }

    /** 운영자 회원(015). 비밀번호 password1 로 로그인할 수 있다. */
    protected void seedOperator() {
        seedLoginMember(OPERATOR, OPERATOR_EMAIL, "운영자", "password1");
    }

    /** 개설자(1)가 기본 본문으로 공구를 열고 id 를 돌려준다. 같은 본문은 10초 가드에 걸리므로 테스트당 한 번만 쓴다. */
    protected long openGroupBuy() throws Exception {
        return openGroupBuy(GroupBuyBodies.valid());
    }

    protected long openGroupBuy(Map<String, Object> body) throws Exception {
        String location = mockMvc.perform(post("/api/groupbuys").with(as(ORGANIZER))
                        .contentType(MediaType.APPLICATION_JSON).content(GroupBuyBodies.json(body)))
                .andExpect(status().isCreated())
                .andReturn().getResponse().getHeader("Location");
        return Long.parseLong(location.substring(location.lastIndexOf('/') + 1));
    }

    /** 참여 기능이 없으므로 참여 행과 확보 수량을 SQL 로 함께 맞춘다. */
    protected void seedParticipant(long groupBuyId, long memberId, int quantity) {
        jdbc.update("INSERT INTO participation (group_buy_id, member_id, quantity, created_at) VALUES (?, ?, ?, ?)",
                groupBuyId, memberId, quantity, LocalDateTime.ofInstant(clock.instant(), ZoneOffset.UTC));
        jdbc.update("UPDATE group_buy SET secured_quantity = secured_quantity + ? WHERE id = ?", quantity, groupBuyId);
    }

    protected ResultActions updateAs(long memberId, long groupBuyId, Map<String, Object> body) throws Exception {
        return mockMvc.perform(put("/api/groupbuys/" + groupBuyId).with(as(memberId))
                .contentType(MediaType.APPLICATION_JSON).content(GroupBuyBodies.json(body)));
    }

    protected ResultActions cancelAs(long memberId, long groupBuyId) throws Exception {
        return mockMvc.perform(post("/api/groupbuys/" + groupBuyId + "/cancel").with(as(memberId)));
    }

    /** 015 운영자 내리기. */
    protected ResultActions removeAs(long memberId, long groupBuyId) throws Exception {
        return mockMvc.perform(post("/api/operator/groupbuys/" + groupBuyId + "/remove").with(as(memberId)));
    }

    // as() 는 정적이라 현재 테스트의 jdbc·시계를 정적 필드로 들고 있다. 모든 테스트가 같은 DB 컨테이너를 쓴다.
    private static volatile JdbcTemplate currentJdbc;
    private static volatile MutableClock currentClock;

    /**
     * 요청자 인증은 이 헬퍼 한 곳으로만 한다. 회원의 login_session 행을 요청 시점에 만들거나 사용 시각을 갱신하고
     * 세션 쿠키를 붙인다(요청마다 새 세션처럼 다뤄 시계를 멀리 움직이는 테스트에서도 만료되지 않는다).
     * 없는 회원이면 세션 행 없이 쿠키만 붙어 비로그인으로 처리된다.
     */
    protected static RequestPostProcessor as(long memberId) {
        return request -> {
            String raw = "test-session-" + memberId;
            JdbcTemplate jdbc = currentJdbc;
            Integer exists = jdbc.queryForObject("SELECT COUNT(*) FROM member WHERE id = ?", Integer.class, memberId);
            if (exists != null && exists > 0) {
                LocalDateTime now = LocalDateTime.ofInstant(currentClock.instant(), ZoneOffset.UTC);
                jdbc.update("INSERT INTO login_session (token_hash, member_id, created_at, last_used_at) "
                        + "VALUES (?, ?, ?, ?) AS new ON DUPLICATE KEY UPDATE last_used_at = new.last_used_at",
                        sha256Hex(raw), memberId, now, now);
            }
            request.setCookies(new jakarta.servlet.http.Cookie("camgong_session", raw));
            return request;
        };
    }

    private static String sha256Hex(String raw) {
        try {
            return java.util.HexFormat.of().formatHex(java.security.MessageDigest.getInstance("SHA-256")
                    .digest(raw.getBytes(java.nio.charset.StandardCharsets.UTF_8)));
        } catch (java.security.NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }

    @TestConfiguration(proxyBeanMethods = false)
    static class TestClockConfig {

        @Bean
        @Primary
        MutableClock mutableClock() {
            return new MutableClock(START);
        }

        /** 메일 리스너의 발송을 요청 스레드에서 돌려 테스트가 발송 시점을 기다리지 않게 한다. */
        @Bean
        org.springframework.core.task.SyncTaskExecutor mailExecutor() {
            return new org.springframework.core.task.SyncTaskExecutor();
        }

        /** 쿼리 수 테스트용: JdbcClient/JdbcTemplate 문장까지 센다(JdbcStatementCounter). */
        @Bean
        static JdbcStatementCounter jdbcStatementCounter() {
            return new JdbcStatementCounter();
        }

        @Bean
        EventCollector eventCollector() {
            return new EventCollector();
        }
    }
}
