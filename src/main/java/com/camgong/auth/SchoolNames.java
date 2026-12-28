package com.camgong.auth;

import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.Map;
import java.util.Optional;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

/**
 * 학교 키 → 표시 이름(018 plan 결정 5). 기동할 때 school/schools.tsv(build.py 가 만든다)를 한 번 읽는다. 이름은 저장하지 않고 응답을 만들 때 찾는다.
 * 1·2열(키, 표시 이름)만 읽는다. 파일이 없거나 형식이 틀리면 기동이 실패한다.
 */
@Component
public class SchoolNames {

    private static final String FILE = "school/schools.tsv";

    private final Map<String, String> names = new HashMap<>();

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
}
