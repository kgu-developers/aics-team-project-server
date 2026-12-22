package submission.application;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.HashSet;
import java.util.Set;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import kgu.developers.admin.submission.application.ZipEntryNames;

class ZipEntryNamesTest {

    @Test
    @DisplayName("파일명에서 상위 폴더 이동과 경로를 지우고 마지막 이름만 남긴다")
    void sanitizeFileName_RemovesPathTraversal() {
        assertThat(ZipEntryNames.sanitizeFileName("../../etc/passwd")).isEqualTo("passwd");
        assertThat(ZipEntryNames.sanitizeFileName("..\\foo.pdf")).isEqualTo("foo.pdf");
        assertThat(ZipEntryNames.sanitizeFileName("a/b/c.txt")).isEqualTo("c.txt");
    }

    @Test
    @DisplayName("파일명이 비었거나 점뿐이거나 제어문자뿐이면 기본 이름을 쓴다")
    void sanitizeFileName_FallsBackForUnusableNames() {
        assertThat(ZipEntryNames.sanitizeFileName(null)).isEqualTo("file");
        assertThat(ZipEntryNames.sanitizeFileName("  ")).isEqualTo("file");
        assertThat(ZipEntryNames.sanitizeFileName("..")).isEqualTo("file");
        assertThat(ZipEntryNames.sanitizeFileName("\u0000\u0001")).isEqualTo("file");
        assertThat(ZipEntryNames.sanitizeFileName("a/..")).isEqualTo("file");
    }

    @Test
    @DisplayName("폴더 이름은 구분자를 밑줄로 바꿔 한 칸으로 만든다")
    void sanitizeFolderName_KeepsSingleSegment() {
        assertThat(ZipEntryNames.sanitizeFolderName("1팀")).isEqualTo("1팀");
        assertThat(ZipEntryNames.sanitizeFolderName("../1팀")).isEqualTo(".._1팀");
        assertThat(ZipEntryNames.sanitizeFolderName("a\\b/c")).isEqualTo("a_b_c");
    }

    @Test
    @DisplayName("폴더 이름이 비었거나 점뿐이면 밑줄로 대신한다")
    void sanitizeFolderName_FallsBackForUnusableNames() {
        assertThat(ZipEntryNames.sanitizeFolderName(null)).isEqualTo("_");
        assertThat(ZipEntryNames.sanitizeFolderName(" ")).isEqualTo("_");
        assertThat(ZipEntryNames.sanitizeFolderName("..")).isEqualTo("_");
        assertThat(ZipEntryNames.sanitizeFolderName(".")).isEqualTo("_");
    }

    @Test
    @DisplayName("같은 이름이 있으면 확장자 앞에 번호를 붙여 구분한다")
    void uniqueName_AddsSuffixBeforeExtension() {
        Set<String> used = new HashSet<>();

        assertThat(ZipEntryNames.uniqueName(used, "report.pdf")).isEqualTo("report.pdf");
        assertThat(ZipEntryNames.uniqueName(used, "report.pdf")).isEqualTo("report-2.pdf");
        assertThat(ZipEntryNames.uniqueName(used, "report.pdf")).isEqualTo("report-3.pdf");
        assertThat(ZipEntryNames.uniqueName(used, "noext")).isEqualTo("noext");
        assertThat(ZipEntryNames.uniqueName(used, "noext")).isEqualTo("noext-2");
    }
}
