package com.camgong.auth;

import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.util.Locale;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * 흔한 비밀번호 목록(017 plan 결정 7, auth/common-passwords.txt). 처음 쓰일 때 한 번 읽어 소문자 집합으로 둔다(몇천 줄, 1MB 아래).
 * 파일이 없거나 비어 있으면 예외로 클래스 초기화를 실패시킨다: 조용히 검사 없이 돌지 않게. SignupService 가 기동 때 읽는다.
 */
final class CommonPasswords {

    private static final String PATH = "/auth/common-passwords.txt";
    private static final Set<String> LIST = load();

    private CommonPasswords() {
    }

    /** 소문자로 바꾼 비밀번호가 목록에 있는지. */
    static boolean contains(String lowercase) {
        return LIST.contains(lowercase);
    }

    static int size() {
        return LIST.size();
    }

    private static Set<String> load() {
        try (InputStream in = CommonPasswords.class.getResourceAsStream(PATH)) {
            if (in == null) {
                throw new IllegalStateException("흔한 비밀번호 목록이 없다: " + PATH);
            }
            Set<String> list = new String(in.readAllBytes(), StandardCharsets.UTF_8).lines()
                    .filter(l -> !l.isEmpty() && !l.startsWith("#"))
                    .map(l -> l.toLowerCase(Locale.ROOT))
                    .collect(Collectors.toUnmodifiableSet());
            if (list.isEmpty()) {
                throw new IllegalStateException("흔한 비밀번호 목록이 비어 있다: " + PATH);
            }
            return list;
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }
}
