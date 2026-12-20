package com.toadzip.backend.correction.apply.domain;

import com.toadzip.backend.datachange.exception.AdminDataInvalidException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Objects;

/**
 * 추출 자료가 미확인으로 남긴 경로들. 미확인 경로와 겹치는 입력 경로(같은 경로이거나 한쪽이 다른 쪽의 하위 경로)는 적용할 수 없다.
 * 경로는 {@code $.}로 시작해도 되고, null 항목은 아무 경로도 가리키지 않지만 미확인 항목이 있다는 표시로는 센다.
 */
final class UnresolvedPaths {

    private final List<String> paths;

    public UnresolvedPaths(List<String> paths) {
        this.paths = Collections.unmodifiableList(new ArrayList<>(paths));
    }

    /** 추출 자료가 미확인으로 남긴 항목이 없는지. */
    public boolean isEmpty() {
        return paths.isEmpty();
    }

    public boolean covers(String path) {
        return paths.stream().filter(Objects::nonNull).map(unresolved -> unresolved.replaceFirst("^\\$\\.?", ""))
                .anyMatch(unresolved -> overlaps(path, unresolved));
    }

    /** 미확인 경로와 겹치면 reason으로 거절한다. */
    public void verifyResolved(String path, String reason) {
        if (covers(path)) {
            throw new AdminDataInvalidException(reason);
        }
    }

    private static boolean overlaps(String path, String unresolved) {
        return path.equals(unresolved) || path.startsWith(unresolved + ".") || path.startsWith(unresolved + "[")
                || unresolved.startsWith(path + ".") || unresolved.startsWith(path + "[");
    }
}
