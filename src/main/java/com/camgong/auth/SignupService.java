package com.camgong.auth;

import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Optional;

import org.springframework.context.ApplicationEventPublisher;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.camgong.common.ApiException;
import com.camgong.member.Member;
import com.camgong.member.MemberRepository;

@Service
public class SignupService {

    private static final int BCRYPT_MAX_BYTES = 72;
    private static final int MAX_EMAIL_KEY = 254;   // member.email_key / pending_signup.email_key 컬럼 길이
    private static final Duration WINDOW = Duration.ofHours(24);

    static {
        CommonPasswords.size();   // 017: 흔한 비밀번호 목록을 기동 때 읽는다. 없거나 비어 있으면 앱이 뜨지 않는다
    }

    private final JdbcClient jdbc;
    private final MemberRepository members;
    private final PasswordEncoder encoder;
    private final ApplicationEventPublisher events;
    private final Clock clock;
    private final AuthProperties props;
    private final SessionService sessions;
    private final SchoolDomains schools;
    private final Operator operator;
    private final MailQuota quota;
    private final SchoolNames schoolNames;

    public SignupService(JdbcClient jdbc, MemberRepository members, PasswordEncoder encoder,
            ApplicationEventPublisher events, Clock clock, AuthProperties props, SessionService sessions,
            SchoolDomains schools, Operator operator, MailQuota quota, SchoolNames schoolNames) {
        this.schoolNames = schoolNames;
        this.quota = quota;
        this.operator = operator;
        this.sessions = sessions;
        this.schools = schools;
        this.jdbc = jdbc;
        this.members = members;
        this.encoder = encoder;
        this.events = events;
        this.clock = clock;
        this.props = props;
    }

    /**
     * 가입 신청(research 결정 4·6·8, 변경 B2). 인증 전에는 회원을 만들지 않고 pending_signup 에 이메일과 토큰만 둔다.
     * 이름·비밀번호·동의는 받지 않는다 — 인증 링크를 누른 사람이 verify 에서 정한다(계정 선점 방지).
     */
    @Transactional
    public SignupResponse signup(SignupRequest r) {
        String emailKey = universityKey(r.email());
        if (members.existsByEmailKey(emailKey)) {
            throw new ApiException(HttpStatus.CONFLICT, "ALREADY_REGISTERED", "이미 가입된 이메일입니다.");
        }

        Instant now = Instant.now(clock);
        LocalDateTime at = utcTime(now);
        String token = Tokens.newToken();
        // 중복 키를 예외로 받으면 공유 잠금이 남아 동시 요청끼리 UPDATE 에서 교착한다. 중복이면 행 잠금을 잡고 0행을 돌려받는다.
        int inserted = jdbc.sql("""
                INSERT INTO pending_signup (email_key, email, token_hash, token_expires_at, last_sent_at,
                    window_started_at, sent_count, used_at, created_at)
                VALUES (:key, :email, :tokenHash, :expires, :now, :now, 1, NULL, :now)
                ON DUPLICATE KEY UPDATE id = id
                """)
                .param("key", emailKey)
                .param("email", emailKey)             // 저장·발송 주소는 정규화한 값 하나로 통일한다(아래 asciiOnly 주석)
                .param("now", at)
                .param("tokenHash", Tokens.sha256Hex(token))
                .param("expires", utcTime(now.plus(props.verifyTokenTtl())))
                .update();
        if (inserted == 0) {
            // 이미 신청이 있다: 한도 안이면 토큰만 새로 건다(이전 토큰은 token_hash 교체로 무효).
            if (refreshMailQuota(emailKey, token, now) == 0) {
                throw limited(emailKey, now, false);
            }
        }

        // 메일은 요청에 적힌 문자열이 아니라 DB 에 저장된 주소로 보낸다(키가 같아도 대소문자가 다른 문자열이 수신자가 되지 않게).
        String storedEmail = storedEmail(emailKey);
        consumeDailyQuota(now);
        events.publishEvent(new VerificationMailRequested(storedEmail, token));
        return SignupResponse.of(storedEmail, now.plus(props.mail().resendInterval()));
    }

    /**
     * 인증 링크 확인(research 결정 3·4·13, 변경 B2). 순서: ① 토큰 조회 → ② 본문 검증(오류면 400, 토큰은 소진되지 않는다)
     * → ③ used_at 조건부 UPDATE 선점 → ④ BCrypt 해시로 회원 INSERT → ⑤ 이름·이메일 충돌이면 예외로 롤백(used_at 도 되돌아가
     * 토큰이 유효한 채로 남는다 — 새 이름으로 다시 보낼 수 있다). 토큰을 한 번만 쓰게 하는 것이 핵심이라 ③ 을 ④ 보다 먼저 한다.
     */
    // ponytail: 인증 링크는 화면이 POST로 확인(메일 스캐너의 GET 미리 열기 방지)
    // ponytail: 가입 입력(이름·비밀번호·동의)은 인증 링크를 누른 사람만 정한다(계정 선점 방지, 변경 B2)
    // ponytail: BCrypt 동안 트랜잭션·커넥션을 쥔다. 필요하면 TransactionTemplate 으로 ③~⑤만 묶는다
    @Transactional
    public Authenticated verify(VerifyRequest r) {
        Instant now = Instant.now(clock);
        if (r.token() == null || r.token().isBlank()) {
            throw invalidToken();
        }
        PendingSignup p = findByToken(Tokens.sha256Hex(r.token())).orElseThrow(SignupService::invalidToken);
        if (p.usedAt() != null) {
            throw tokenUsed();
        }
        if (!p.tokenExpiresAt().isAfter(now)) {
            throw new ApiException(HttpStatus.GONE, "TOKEN_EXPIRED", "인증 링크가 만료되었습니다. 인증 메일을 다시 받아 주세요.");
        }
        // 학교는 확인 시점의 규칙으로 정한다. 신청 뒤 운영자가 추가 목록에서 뺐으면 토큰을 쓰지 않고 거부한다(009).
        String school = schools.schoolOf(p.emailKey()).orElseThrow(() -> new ApiException(HttpStatus.BAD_REQUEST,
                "Bad Request", "입력값이 올바르지 않습니다.",
                List.of(new ApiException.Field("token", "이 메일로는 더 이상 가입할 수 없습니다."))));

        String displayName = r.displayName() == null ? null : Keys.strip(r.displayName());
        validateSignupInput(r, displayName);
        String passwordHash = encoder.encode(r.password());

        // 동시에 같은 토큰이 와도 영향 행이 1인 쪽만 통과한다(useAffectedRows=true 전제).
        int claimed = jdbc.sql("UPDATE pending_signup SET used_at = :now WHERE id = :id AND used_at IS NULL "
                + "AND token_hash = :hash")   // 읽은 뒤 재발송으로 토큰이 바뀌었으면 옛 토큰으로 소진하지 못한다
                .param("now", LocalDateTime.ofInstant(now, ZoneOffset.UTC))
                .param("id", p.id())
                .param("hash", p.tokenHash())
                .update();
        if (claimed == 0) {
            throw tokenUsed();
        }

        Member member;
        try {
            member = members.saveAndFlush(new Member(displayName, p.email(), passwordHash, now, r.consentVersion(), r.termsVersion(), now, school));
        } catch (DataIntegrityViolationException e) {
            // 어느 UNIQUE 가 걸렸는지는 MySQL 오류 메시지의 키 이름으로 가른다. 던지면 used_at 도 롤백된다.
            // 메시지 앞쪽의 'Duplicate entry <값>' 에는 사용자 입력이 섞이므로 "for key" 뒤쪽만 본다.
            String message = String.valueOf(e.getMostSpecificCause().getMessage());
            String cause = message.substring(Math.max(0, message.lastIndexOf("for key")));
            if (cause.contains("display_name_key")) {
                throw new ApiException(HttpStatus.CONFLICT, "DISPLAY_NAME_TAKEN",
                        "이미 사용 중인 이름입니다. 다른 이름으로 다시 확인해 주세요.");
            }
            if (cause.contains("email_key")) {
                throw new ApiException(HttpStatus.CONFLICT, "ALREADY_REGISTERED", "이미 가입된 이메일입니다.");
            }
            throw e;
        }
        String sessionToken = sessions.issue(member.getId());
        return new Authenticated(new AuthResponse(MemberView.of(member, operator, schoolNames)), sessionToken);
    }

    /** 가입할 수 있는 주소의 이메일 키. 아니면 400 errors[email]. 재설정 요청(011)도 같은 규칙이다. */
    String universityKey(String email) {
        String emailKey = Keys.normalize(email);
        if (emailKey.length() > MAX_EMAIL_KEY || !asciiOnly(email) || schools.schoolOf(emailKey).isEmpty()) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "Bad Request", "입력값이 올바르지 않습니다.",
                    List.of(new ApiException.Field("email", "대학 메일로만 가입할 수 있습니다.")));
        }
        return emailKey;
    }

    /** 비밀번호 규칙(002)에 어긋나면 그 메시지. 재설정(011)도 같은 규칙이다. 순서: 비어 있음 → 8자 미만 → 72바이트 초과 → 흔한 비밀번호(017). */
    static Optional<String> passwordProblem(String password) {
        if (password == null || password.isBlank()) {
            return Optional.of("비밀번호를 입력해 주세요.");
        }
        if (password.length() < 8) {
            return Optional.of("비밀번호는 8자 이상이어야 합니다.");
        }
        if (password.getBytes(StandardCharsets.UTF_8).length > BCRYPT_MAX_BYTES) {
            // BCrypt 는 72바이트 뒤를 잘라 버리므로 글자 수가 아니라 바이트로 막는다.
            return Optional.of("비밀번호는 72바이트(영문 72자, 한글 24자) 이하여야 합니다.");
        }
        // 017: 흔한 비밀번호(대소문자 무시). 앞뒤 공백은 지우지 않는다(입력 그대로가 비밀번호다). 로그인은 검사하지 않는다(FR-010).
        if (CommonPasswords.contains(password.toLowerCase(Locale.ROOT))) {
            return Optional.of("너무 흔한 비밀번호입니다. 다른 비밀번호를 입력해 주세요.");
        }
        return Optional.empty();
    }

    /** 본문 검증 오류를 모아 400 으로 돌려준다. 토큰은 아직 소진되지 않았다. */
    private static void validateSignupInput(VerifyRequest r, String displayName) {
        List<ApiException.Field> errors = new ArrayList<>();
        if (displayName == null || displayName.isEmpty()) {
            errors.add(new ApiException.Field("displayName", "표시 이름을 입력해 주세요."));
        } else if (Keys.length(displayName) < 2 || Keys.length(displayName) > 20) {
            errors.add(new ApiException.Field("displayName", "표시 이름은 2~20자여야 합니다."));
        } else if (isReservedName(displayName)) {
            errors.add(new ApiException.Field("displayName", "쓸 수 없는 이름입니다."));
        } else if (Keys.hasInvisible(displayName)) {
            errors.add(new ApiException.Field("displayName", "보이지 않는 글자는 이름에 쓸 수 없습니다."));
        } else if (Keys.length(Keys.normalize(displayName)) > 20) {
            // 소문자 변환이 길이를 늘리는 글자(예: 'İ')는 이름 키 컬럼(20자)을 넘어 저장 오류가 되므로 미리 막는다.
            errors.add(new ApiException.Field("displayName", "사용할 수 없는 글자가 포함된 이름입니다."));
        }
        passwordProblem(r.password()).ifPresent(message -> errors.add(new ApiException.Field("password", message)));
        if (!Boolean.TRUE.equals(r.consent())) {
            errors.add(new ApiException.Field("consent", "개인정보 수집·이용에 동의해야 합니다."));
        }
        if (r.consentVersion() == null || r.consentVersion().isBlank() || r.consentVersion().length() > 20) {
            errors.add(new ApiException.Field("consentVersion", "동의 안내문 버전이 필요합니다."));
        }
        // 016: 이용약관 동의는 개인정보 동의와 따로 받는다. 버전은 화면이 보여 준 값을 그대로 받는다(지금 약관과 같은지 보지 않는다).
        if (!Boolean.TRUE.equals(r.termsConsent())) {
            errors.add(new ApiException.Field("termsConsent", "이용약관에 동의해야 합니다."));
        }
        if (r.termsVersion() == null || r.termsVersion().isBlank() || r.termsVersion().length() > 20) {
            errors.add(new ApiException.Field("termsVersion", "이용약관 버전이 필요합니다."));
        }
        if (!errors.isEmpty()) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "Bad Request", "입력값이 올바르지 않습니다.", errors);
        }
    }

    /**
     * "탈퇴한 회원"(010): 화면에서 같아 보이는 이름은 모두 사칭이다. NFC 로 모은 뒤(자모로 풀어 쓴 한글) 공백(유니코드·가운데 포함),
     * 보이지 않는 글자(Keys.isInvisible), 결합 표시(Mn: 변형 선택자, U+034F 등)를 모두 지우고 비교한다.
     * 결합 표시는 이 판정에서만 지운다: Keys.isInvisible 로 넓히면 "❤️" 같은 이름이 깨진다.
     */
    private static boolean isReservedName(String displayName) {
        return looks(displayName).equals(looks(Member.WITHDRAWN_NAME));
    }

    private static String looks(String value) {
        StringBuilder out = new StringBuilder();
        java.text.Normalizer.normalize(value, java.text.Normalizer.Form.NFC).codePoints()
                .filter(c -> !Keys.isSpace(c) && !Keys.isInvisible(c) && Character.getType(c) != Character.NON_SPACING_MARK)
                .forEach(out::appendCodePoint);
        // 걸러낸 뒤 한 번 더 합친다: 풀어 쓴 자모 사이에 결합 표시(U+034F 등)를 끼우면 앞의 NFC 가 음절을 못 합친 채 표시만 지워진다.
        return java.text.Normalizer.normalize(out, java.text.Normalizer.Form.NFC);
    }

    /** 인증 메일 재발송. 표시 이름·비밀번호는 그대로 두고 새 토큰만 건다. */
    @Transactional
    public SignupResponse resend(ResendRequest r) {
        String emailKey = Keys.normalize(r.email());
        if (emailKey.length() > MAX_EMAIL_KEY || !asciiOnly(r.email())) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "Bad Request", "입력값이 올바르지 않습니다.",
                    List.of(new ApiException.Field("email", "이메일 형식이 올바르지 않습니다.")));
        }
        Instant now = Instant.now(clock);
        String token = Tokens.newToken();
        if (refreshMailQuota(emailKey, token, now) == 0) {
            throw limited(emailKey, now, true);
        }
        String storedEmail = storedEmail(emailKey);
        consumeDailyQuota(now);
        events.publishEvent(new VerificationMailRequested(storedEmail, token));
        return SignupResponse.of(storedEmail, now.plus(props.mail().resendInterval()));
    }

    /**
     * 하루 가입 메일 상한(017). 트랜잭션의 마지막 쓰기다: 상한이면 던져서 방금 만든 신청 행과 주소 한도 갱신도 되돌린다
     * (메일을 못 보낸 신청이 "보낸 것"으로 남지 않게).
     */
    private void consumeDailyQuota(Instant now) {
        if (!quota.tryConsume(MailQuota.Kind.SIGNUP, now)) {
            throw quota.limitReached(MailQuota.Kind.SIGNUP, now);
        }
    }

    /** 저장된 신청 주소(원문). 한도 UPDATE 가 방금 이 행을 잡았으므로 잠금 읽기로 최신 값을 본다. */
    private String storedEmail(String emailKey) {
        return jdbc.sql("SELECT email FROM pending_signup WHERE email_key = :key FOR UPDATE")
                .param("key", emailKey).query(String.class).single();
    }

    /**
     * 메일 한도 판정과 갱신을 조건부 UPDATE 한 문장으로 한다(research 결정 6): 1분 간격과 24시간 5회를 WHERE 가
     * 판정하므로 동시에 와도 행 잠금 뒤에 조건을 다시 보는 한 건만 영향 행 1을 받는다(useAffectedRows=true 전제).
     * SET 은 왼쪽에서 오른쪽으로 평가되어, sent_count 가 바뀌기 전의 window_started_at 을 본다.
     */
    // -- ponytail: MySQL 전용 문법(IF, INTERVAL, SET 평가 순서)
    private int refreshMailQuota(String emailKey, String token, Instant now) {
        return jdbc.sql("""
                UPDATE pending_signup
                SET sent_count = IF(window_started_at <= :windowCut, 1, sent_count + 1),
                    window_started_at = IF(window_started_at <= :windowCut, :now, window_started_at),
                    last_sent_at = :now,
                    token_hash = :tokenHash,
                    token_expires_at = :expires
                WHERE email_key = :key AND used_at IS NULL
                  AND last_sent_at <= :gapCut
                  AND (window_started_at <= :windowCut OR sent_count < :limit)
                """)
                .param("key", emailKey)
                .param("now", utcTime(now))
                .param("windowCut", utcTime(now.minus(WINDOW)))
                .param("gapCut", utcTime(now.minus(props.mail().resendInterval())))
                .param("limit", props.mail().dailyLimit())
                .param("tokenHash", Tokens.sha256Hex(token))
                .param("expires", utcTime(now.plus(props.verifyTokenTtl())))
                .update();
    }

    /** UPDATE 가 0행일 때 이유를 가른다. 잠금 읽기라서 동시에 커밋된 최신 행을 본다. */
    private ApiException limited(String emailKey, Instant now, boolean resend) {
        var row = jdbc.sql("SELECT last_sent_at, window_started_at, sent_count, used_at FROM pending_signup "
                + "WHERE email_key = :key FOR UPDATE")
                .param("key", emailKey)
                .query((rs, i) -> new Object[] { utc(rs.getObject("last_sent_at", LocalDateTime.class)),
                        utc(rs.getObject("window_started_at", LocalDateTime.class)), rs.getInt("sent_count"),
                        rs.getObject("used_at", LocalDateTime.class) })
                .optional();
        if (row.isEmpty() || row.get()[3] != null) {
            // 없음과 이미 인증됨을 구분하지 않는다(가입 여부 노출 방지).
            return resend ? new ApiException(HttpStatus.NOT_FOUND, "NOT_FOUND", "인증 대기 중인 신청이 없습니다.")
                    : new ApiException(HttpStatus.CONFLICT, "ALREADY_REGISTERED", "이미 가입된 이메일입니다.");
        }
        Instant lastSent = (Instant) row.get()[0];
        Instant windowStart = (Instant) row.get()[1];
        int sentCount = (Integer) row.get()[2];
        Instant retryAt = lastSent.plus(props.mail().resendInterval());
        if (sentCount >= props.mail().dailyLimit() && windowStart.plus(WINDOW).isAfter(retryAt)) {
            retryAt = windowStart.plus(WINDOW);
        }
        return new ApiException(HttpStatus.TOO_MANY_REQUESTS, "TOO_MANY_REQUESTS",
                "인증 메일을 너무 자주 요청했습니다. 잠시 뒤에 다시 시도해 주세요.").retryAt(retryAt, now);
    }

    /**
     * 이메일은 ASCII(공백·제어문자 제외)만 받는다. 정규화한 키가 아니라 입력 원문을 검사한다 — 켈빈 기호는 소문자 변환 뒤에 ASCII 가 된다. 소문자 변환이 같은 키를 만드는 다른 글자(켈빈 기호 K 등)를 허용하면,
     * 공격자가 그 문자열로 먼저 신청해 저장된 주소를 굳히고 진짜 주소의 사용자에게 메일이 가지 못하게 막을 수 있다.
     */
    private static boolean asciiOnly(String value) {
        return value.chars().allMatch(c -> c > 0x20 && c < 0x7f);
    }

    private static LocalDateTime utcTime(Instant t) {
        return LocalDateTime.ofInstant(t, ZoneOffset.UTC);
    }

    private Optional<PendingSignup> findByToken(String tokenHash) {
        return jdbc.sql("SELECT * FROM pending_signup WHERE token_hash = :hash")
                .param("hash", tokenHash)
                .query((rs, i) -> new PendingSignup(rs.getLong("id"), rs.getString("email_key"), rs.getString("email"),
                        rs.getString("token_hash"), utc(rs.getObject("token_expires_at", LocalDateTime.class)),
                        utc(rs.getObject("last_sent_at", LocalDateTime.class)),
                        utc(rs.getObject("window_started_at", LocalDateTime.class)), rs.getInt("sent_count"),
                        utc(rs.getObject("used_at", LocalDateTime.class)),
                        utc(rs.getObject("created_at", LocalDateTime.class))))
                .optional();
    }

    private static Instant utc(LocalDateTime t) {
        return t == null ? null : t.toInstant(ZoneOffset.UTC);
    }

    private static ApiException invalidToken() {
        return new ApiException(HttpStatus.BAD_REQUEST, "INVALID_TOKEN", "알 수 없는 인증 링크입니다.");
    }

    private static ApiException tokenUsed() {
        return new ApiException(HttpStatus.CONFLICT, "TOKEN_USED", "이미 사용된 인증 링크입니다.");
    }
}
