package com.camgong.auth;

import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

/**
 * 메일 주소 → 학교 키(009 plan 결정 1, 018 plan 결정 4). 묶음을 먼저 보고, 아니면 ac.kr 규칙을 쓴다. 둘 다 아니면 대학 메일이 아니다.
 * 묶음은 저장소 손 관리 목록(school/school-overrides.tsv)과 운영 설정(extra-school-domains)을 합친 것이다. 운영 설정은 더하기만 한다.
 * 운영 설정 형식: {@code 키=도메인,도메인;키=도메인}. 키는 정해 둔 고정 학교 키라 순서와 무관하다.
 * 형식이 틀리거나, 키가 겹치거나, 서로 다른 묶음의 도메인이 같거나 한쪽이 다른 쪽의 하위 도메인이면 기동이 실패한다.
 * 파일과 운영 설정이 겹쳐도 같다. 메시지에 어느 쪽(파일 몇째 줄, 운영 설정)인지 적는다.
 */
@Component
public class SchoolDomains {

    /** member.school / group_buy.school 컬럼 길이. 키가 이보다 길면 가입 확인에서 저장하지 못한다. */
    private static final int MAX_LENGTH = 253;
    private static final Pattern DOMAIN = Pattern.compile("[a-z0-9-]+(\\.[a-z0-9-]+)+");
    private static final Pattern AC_KR = Pattern.compile("(?:[a-z0-9-]+\\.)*([a-z0-9-]+)\\.ac\\.kr");
    private static final String FILE = "school/school-overrides.tsv";
    private static final String SPEC = "camgong.auth.extra-school-domains";

    /** 묶음 하나. where 는 오류 메시지에 쓰는 출처(파일 줄, 운영 설정). */
    private record Group(String key, List<String> domains, String where) {}

    /** 묶음의 도메인 → 그 묶음. */
    private final Map<String, Group> grouped = new HashMap<>();

    @Autowired
    public SchoolDomains(AuthProperties props) {
        this(repositoryList(), props.extraSchoolDomains());
    }

    /** 파일 없이 운영 설정만(009 테스트). */
    SchoolDomains(String spec) {
        this("", spec);
    }

    /** file 은 손 관리 목록 내용, spec 은 운영 설정. */
    SchoolDomains(String file, String spec) {
        List<Group> groups = new ArrayList<>(parseFile(file));
        groups.addAll(parseSpec(spec));
        Map<String, Group> keys = new HashMap<>();
        for (Group g : groups) {
            Group prev = keys.putIfAbsent(g.key(), g);
            if (prev != null) {
                throw clash("같은 키가 두 묶음에 있다: " + g.key(), prev, g);
            }
            for (String domain : g.domains()) {
                Group owner = grouped.putIfAbsent(domain, g);
                if (owner != null && owner != g) {
                    throw clash("도메인이 두 묶음에 있다: " + domain, owner, g);
                }
            }
        }
        // 키가 다른 묶음의 도메인(이나 그 하위 도메인)이면 그 도메인 학생과 이 묶음 학생이 같은 학교 키를 받는다.
        for (Group g : groups) {
            for (String d = g.key(); d != null; d = parent(d)) {
                Group owner = grouped.get(d);
                if (owner != null && owner != g) {
                    throw clash("키 " + g.key() + " 가 다른 묶음(" + owner.key() + ")의 도메인 " + d + " 에 든다", owner, g);
                }
            }
        }
        // 다른 묶음의 도메인이 점 경계로 겹치면(skku.edu 와 g.skku.edu) 어느 학교인지가 순서에 달라진다.
        grouped.forEach((domain, g) -> {
            for (String d = parent(domain); d != null; d = parent(d)) {
                Group other = grouped.get(d);
                if (other != null && other != g) {
                    throw clash(domain + " 는 다른 묶음의 " + d + " 의 하위 도메인이다", other, g);
                }
            }
        });
    }

    /** classpath 의 손 관리 목록. 없으면 기동이 실패한다. */
    static String repositoryList() {
        try (InputStream in = SchoolDomains.class.getClassLoader().getResourceAsStream(FILE)) {
            if (in == null) {
                throw new IllegalStateException("학교 손 관리 목록이 없다: " + FILE);
            }
            return new String(in.readAllBytes(), StandardCharsets.UTF_8);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    /** 탭 네 열: 학교 키, 도메인(쉼표), 표시 이름(SchoolNames 몫이라 여기선 안 본다), 출처. # 줄과 빈 줄은 건너뛴다. */
    private static List<Group> parseFile(String file) {
        List<Group> groups = new ArrayList<>();
        String[] lines = file.split("\n", -1);
        for (int i = 0; i < lines.length; i++) {
            String line = lines[i];
            if (line.isBlank() || line.startsWith("#")) {
                continue;
            }
            String where = FILE + " " + (i + 1) + "행";
            String[] cols = line.split("\t", -1);
            if (cols.length != 4) {
                throw new IllegalArgumentException(where + ": 열이 4개가 아니다(" + cols.length + ")");
            }
            if (Keys.strip(cols[3]).isEmpty()) {
                throw new IllegalArgumentException(where + ": 출처가 비었다");
            }
            groups.add(group(cols[0], cols[1], where));
        }
        return groups;
    }

    private static List<Group> parseSpec(String spec) {
        List<Group> groups = new ArrayList<>();
        if (spec == null || spec.isBlank()) {
            return groups;
        }
        for (String g : spec.split(";", -1)) {
            int eq = g.indexOf('=');
            if (eq < 0) {
                throw new IllegalArgumentException(SPEC + ": '키=도메인,…' 형식이 아니다: '" + g + "'");
            }
            groups.add(group(g.substring(0, eq), g.substring(eq + 1), SPEC));
        }
        return groups;
    }

    private static Group group(String key, String domains, String where) {
        List<String> list = new ArrayList<>();
        for (String raw : domains.split(",", -1)) {
            String d = domain(raw, where);
            if (d.equals("ac.kr")) {
                throw new IllegalArgumentException(where + ": ac.kr 자체는 묶을 수 없다(모든 ac.kr 학교가 한 학교가 된다)");
            }
            list.add(d);
        }
        return new Group(domain(key, where), list, where);
    }

    private static String domain(String raw, String where) {
        String d = Keys.normalize(raw);
        if (!DOMAIN.matcher(d).matches() || d.length() > MAX_LENGTH) {
            throw new IllegalArgumentException(where + ": 도메인 형식이 아니다: '" + raw + "'");
        }
        return d;
    }

    private static IllegalArgumentException clash(String why, Group a, Group b) {
        String where = a.where().equals(b.where()) ? a.where() : a.where() + ", " + b.where();
        return new IllegalArgumentException(where + ": " + why);
    }

    /** 왼쪽 라벨을 뗀 상위 도메인. 점이 없는 마지막 라벨(edu, kr)이면 null. */
    private static String parent(String domain) {
        String p = domain.substring(domain.indexOf('.') + 1);
        return p.indexOf('.') > 0 ? p : null;
    }

    /** 대학 메일이면 학교 키, 아니면 empty. 앞뒤 공백·대소문자는 무시한다. @ 가 정확히 하나여야 한다. */
    public Optional<String> schoolOf(String email) {
        String key = Keys.normalize(email);
        int at = key.indexOf('@');
        if (at <= 0 || key.lastIndexOf('@') != at) {
            return Optional.empty();
        }
        String domain = key.substring(at + 1);
        if (!DOMAIN.matcher(domain).matches()) {
            return Optional.empty();
        }
        // 묶음: 도메인 자신부터 왼쪽 라벨을 하나씩 떼며 찾는다(점 경계). 묶음끼리는 겹치지 않으므로 맞는 묶음은 하나뿐이다.
        for (String d = domain; d != null; d = parent(d)) {
            Group g = grouped.get(d);
            if (g != null) {
                return Optional.of(g.key());
            }
        }
        Matcher m = AC_KR.matcher(domain);
        return m.matches() ? Optional.of(m.group(1) + ".ac.kr") : Optional.empty();
    }
}
