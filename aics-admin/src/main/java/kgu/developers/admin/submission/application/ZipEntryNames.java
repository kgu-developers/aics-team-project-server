package kgu.developers.admin.submission.application;

import java.util.Set;

// ZIP 안에 들어갈 파일·폴더 이름을 안전하게 만든다. 제출물 한 건 다운로드와 분반 내보내기가 같은 규칙을 쓴다.
public final class ZipEntryNames {
    private static final String CONTROL_CHARACTERS = "[\\x00-\\x1F\\x7F]";

    private ZipEntryNames() {
    }

    // DB에 저장된 원본 파일명은 업로드 시점에 클라이언트가 임의로 지정한 값이라 신뢰할 수 없다.
    // "../../etc/passwd"나 "..\\foo" 같은 값을 그대로 ZipEntry 이름에 쓰면, 압축 해제 환경에
    // 따라 지정한 폴더 밖에 파일을 쓰는 zip slip(경로 이탈) 공격이 될 수 있다(sunzx0428 PR #138
    // 리뷰 09-06). 경로 구분자를 전부 슬래시로 통일한 뒤 마지막 구성요소만 남기면 "../"류
    // 상위 디렉터리 이동은 전부 사라지고, 남은 이름에서 제어문자까지 제거한다.
    public static String sanitizeFileName(String fileName) {
        if (fileName == null) {
            return "file";
        }
        String normalized = fileName.replace('\\', '/');
        int lastSlash = normalized.lastIndexOf('/');
        String baseName = lastSlash >= 0 ? normalized.substring(lastSlash + 1) : normalized;
        baseName = baseName.replaceAll(CONTROL_CHARACTERS, "").strip();
        if (baseName.isBlank() || baseName.equals(".") || baseName.equals("..")) {
            return "file";
        }
        return baseName;
    }

    // 팀명·단계 이름은 폴더 한 칸이어야 하므로 경로 구분자를 밑줄로 바꾼다. 이름 자체가 ".."이거나
    // 비면 폴더를 만들 수 없어 "_"로 대신한다.
    public static String sanitizeFolderName(String folderName) {
        if (folderName == null) {
            return "_";
        }
        String cleaned = folderName.replace('\\', '/').replace('/', '_')
                .replaceAll(CONTROL_CHARACTERS, "").strip();
        if (cleaned.isBlank() || cleaned.equals(".") || cleaned.equals("..")) {
            return "_";
        }
        return cleaned;
    }

    // 폴더 이름이 겹치면 뒤에 번호를 붙인다. 폴더에는 확장자가 없으므로 "v1.0" 같은 점 앞에 번호를 끼우지 않는다.
    public static String uniqueFolderName(Set<String> usedNames, String folderName) {
        String base = sanitizeFolderName(folderName);
        String candidate = base;
        int suffix = 2;
        while (!usedNames.add(candidate)) {
            candidate = base + "-" + suffix++;
        }
        return candidate;
    }

    public static String uniqueName(Set<String> usedNames, String name) {
        if (usedNames.add(name)) {
            return name;
        }
        int dot = name.lastIndexOf('.');
        String base = dot > 0 ? name.substring(0, dot) : name;
        String extension = dot > 0 ? name.substring(dot) : "";
        String candidate;
        int suffix = 2;
        do {
            candidate = base + "-" + suffix++ + extension;
        } while (!usedNames.add(candidate));
        return candidate;
    }
}
