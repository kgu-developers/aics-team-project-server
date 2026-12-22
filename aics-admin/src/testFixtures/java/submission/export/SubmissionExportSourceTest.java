package submission.export;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;

import java.util.List;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.security.access.AccessDeniedException;

import kgu.developers.admin.submission.export.SubmissionExportSource;
import kgu.developers.admin.submission.export.SubmissionExportSource.ExportFileEntry;
import kgu.developers.domain.section.application.query.SectionQueryService;
import kgu.developers.domain.submission.application.query.SubmissionExportData;
import kgu.developers.domain.submission.application.query.SubmissionExportQueryService;

class SubmissionExportSourceTest {

    private SectionQueryService sectionQueryService;
    private SubmissionExportQueryService queryService;
    private SubmissionExportSource source;

    @BeforeEach
    void setUp() {
        sectionQueryService = mock(SectionQueryService.class);
        queryService = mock(SubmissionExportQueryService.class);
        source = new SubmissionExportSource(sectionQueryService, queryService);
    }

    @Test
    @DisplayName("담당 분반이 아니면 조회하지 않고 거부한다")
    void collect_RejectsSectionNotOwnedByProfessor() {
        given(sectionQueryService.isActiveSectionOwnedByProfessor(1L, "prof")).willReturn(false);

        assertThatThrownBy(() -> source.collect(1L, "prof")).isInstanceOf(AccessDeniedException.class);
        verify(queryService, never()).getSubmissionExport(1L);
    }

    @Test
    @DisplayName("담당 분반이면 제출물 데이터를 돌려준다")
    void collect_ReturnsDataForOwnedSection() {
        given(sectionQueryService.isActiveSectionOwnedByProfessor(1L, "prof")).willReturn(true);
        given(queryService.getSubmissionExport(1L)).willReturn(SubmissionExportData.EMPTY);

        assertThat(source.collect(1L, "prof")).isSameAs(SubmissionExportData.EMPTY);
    }

    @Test
    @DisplayName("ZIP 안 경로는 팀/단계/파일명이고 같은 이름은 번호로 구분한다")
    void fileEntries_BuildsUniquePathsPerFolder() {
        SubmissionExportData data = dataWithFiles(
                file("1팀", "최종 보고서", "report.pdf", "k1"),
                file("1팀", "최종 보고서", "report.pdf", "k2"),
                file("1팀", "발표 자료", "report.pdf", "k3"),
                file("2팀", "최종 보고서", "report.pdf", "k4"));

        List<ExportFileEntry> entries = source.fileEntries(data);

        assertThat(entries).extracting(ExportFileEntry::path).containsExactly(
                "1팀/최종 보고서/report.pdf",
                "1팀/최종 보고서/report-2.pdf",
                "1팀/발표 자료/report.pdf",
                "2팀/최종 보고서/report.pdf");
        assertThat(entries).extracting(ExportFileEntry::storageKey).containsExactly("k1", "k2", "k3", "k4");
    }

    @Test
    @DisplayName("팀명·단계·파일명에 경로 이동이 들어 있어도 ZIP 밖으로 나가는 경로가 만들어지지 않는다")
    void fileEntries_NeverEscapesZipRoot() {
        SubmissionExportData data = dataWithFiles(
                file("../../팀", "..", "../../evil.sh", "k1"),
                file(null, null, null, "k2"));

        List<ExportFileEntry> entries = source.fileEntries(data);

        assertThat(entries).extracting(ExportFileEntry::path)
                .containsExactly(".._.._팀/_/evil.sh", "_/_/file");
        assertThat(entries).allSatisfy(entry -> {
            assertThat(entry.path()).doesNotStartWith("/");
            assertThat(entry.path().split("/")).doesNotContain("..");
        });
    }

    @Test
    @DisplayName("정리한 이름이 같아지는 팀과 제목이 같은 단계는 폴더를 나눠 파일이 섞이지 않는다")
    void fileEntries_SeparatesFoldersById() {
        SubmissionExportData data = dataWithFiles(
                new SubmissionExportData.FileRow(1L, "A/B", 10L, "보고서 v1.0", "a.pdf", "k1", 10L),
                new SubmissionExportData.FileRow(1L, "A/B", 11L, "보고서 v1.0", "b.pdf", "k2", 10L),
                new SubmissionExportData.FileRow(2L, "A_B", 10L, "보고서 v1.0", "c.pdf", "k3", 10L),
                new SubmissionExportData.FileRow(1L, "A/B", 10L, "보고서 v1.0", "d.pdf", "k4", 10L));

        assertThat(source.fileEntries(data)).extracting(ExportFileEntry::path).containsExactly(
                "A_B/보고서 v1.0/a.pdf",
                "A_B/보고서 v1.0-2/b.pdf",
                "A_B-2/보고서 v1.0/c.pdf",
                "A_B/보고서 v1.0/d.pdf");
    }

    private static SubmissionExportData.FileRow file(String team, String milestone, String name, String key) {
        return new SubmissionExportData.FileRow(idOf(team), team, idOf(milestone), milestone, name, key, 10L);
    }

    // 같은 이름은 같은 팀·단계로 본다. 이름만 같은 서로 다른 팀·단계는 ID를 직접 넣어 만든다.
    private static Long idOf(String name) {
        return (long) java.util.Objects.hashCode(name);
    }

    private static SubmissionExportData dataWithFiles(SubmissionExportData.FileRow... files) {
        return new SubmissionExportData(List.of(), List.of(), List.of(), List.of(), List.of(files));
    }
}
