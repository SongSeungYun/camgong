package com.camgong.auth;

import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

/**
 * 학교 키 → 표시 이름(018 plan 결정 5). 기동할 때 school/schools.tsv(build.py 가 만든다)를 한 번 읽는다. 이름은 저장하지 않고 응답을 만들 때 찾는다.
 * 1~3열(키, 표시 이름, 정식 이름)을 읽는다(정식 이름은 학교 검색용). 파일이 없거나 형식이 틀리면 기동이 실패한다.
 */
@Component
public class SchoolNames {

    private static final String FILE = "school/schools.tsv";

    private final Map<String, String> names = new HashMap<>();
    private final Map<String, String> formalNames = new HashMap<>();

    @Autowired
    public SchoolNames() {
        this(read());
    }

    SchoolNames(String file) {
        String[] lines = file.split("\n", -1);
        for (int i = 0; i < lines.length; i++) {
            if (lines[i].isBlank() || lines[i].startsWith("#")) {
                continue;
            }
            String[] cols = lines[i].split("\t", -1);
            String where = FILE + " " + (i + 1) + "행";
            if (cols.length != 4 || cols[0].isEmpty() || cols[1].isBlank() || !cols[1].equals(Keys.strip(cols[1]))) {
                throw new IllegalArgumentException(where + ": '키, 표시 이름, 정식 이름, 학교종류' 네 열이 아니거나 이름이 비었다");
            }
            if (names.put(cols[0], cols[1]) != null) {
                throw new IllegalArgumentException(where + ": 같은 키가 두 줄에 있다: " + cols[0]);
            }
            formalNames.put(cols[0], cols[2]);
        }
    }

    private static String read() {
        try (InputStream in = SchoolNames.class.getClassLoader().getResourceAsStream(FILE)) {
            if (in == null) {
                throw new IllegalStateException("학교 이름 목록이 없다: " + FILE);
            }
            return new String(in.readAllBytes(), StandardCharsets.UTF_8);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    /** 목록에 있는 학교 키면 표시 이름, 없으면 empty. */
    public Optional<String> nameOf(String school) {
        return Optional.ofNullable(names.get(school));
    }

    /** 이름 목록의 학교 키 전부. */
    public Set<String> keys() {
        return names.keySet();
    }

    /** 학교 검색(비로그인 목록): 표시 이름이나 정식 이름에 검색어가 들어 있으면 true. word 는 Keys.normalize 를 거친 값. */
    public boolean nameContains(String school, String word) {
        return contains(names.get(school), word) || contains(formalNames.get(school), word);
    }

    /** 검색 결과 순서: 0 = 키나 이름이 검색어와 같음, 1 = 키나 이름이 검색어로 시작, 2 = 그 밖(들어 있기만 함). word 는 Keys.normalize 를 거친 값. */
    public int rank(String school, String word) {
        String[] candidates = { school, names.get(school), formalNames.get(school) };
        int best = 2;
        for (String c : candidates) {
            if (c == null) {
                continue;
            }
            String lower = c.toLowerCase(Locale.ROOT);
            best = Math.min(best, lower.equals(word) ? 0 : lower.startsWith(word) ? 1 : 2);
        }
        return best;
    }

    private static boolean contains(String name, String word) {
        return name != null && name.toLowerCase(Locale.ROOT).contains(word);
    }
}
