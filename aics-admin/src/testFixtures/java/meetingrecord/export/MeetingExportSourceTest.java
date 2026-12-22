package meetingrecord.export;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;

import java.time.LocalDateTime;
import java.util.List;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.security.access.AccessDeniedException;

import kgu.developers.admin.meetingrecord.export.MeetingExportSource;
import kgu.developers.admin.meetingrecord.export.MeetingExportSource.ExportDocument;
import kgu.developers.domain.meetingrecord.application.query.MeetingExportData;
import kgu.developers.domain.meetingrecord.application.query.MeetingExportQueryService;
import kgu.developers.domain.meetingrecord.domain.MeetingPhase;
import kgu.developers.domain.section.application.query.SectionQueryService;
import kgu.developers.domain.submission.application.query.SectionArtifactMember;

class MeetingExportSourceTest {

    private static final LocalDateTime AT = LocalDateTime.of(2026, 11, 10, 14, 5);
    private static final SectionArtifactMember KIM = new SectionArtifactMember("20261234", "김철수");

    private SectionQueryService sectionQueryService;
    private MeetingExportQueryService queryService;
    private MeetingExportSource source;

    @BeforeEach
    void setUp() {
        sectionQueryService = mock(SectionQueryService.class);
        queryService = mock(MeetingExportQueryService.class);
        source = new MeetingExportSource(sectionQueryService, queryService);
    }

    @Test
    @DisplayName("담당 분반이 아니면 조회하지 않고 거부한다")
    void collect_RejectsSectionNotOwnedByProfessor() {
        given(sectionQueryService.isActiveSectionOwnedByProfessor(1L, "prof")).willReturn(false);

        assertThatThrownBy(() -> source.collect(1L, "prof")).isInstanceOf(AccessDeniedException.class);
        verify(queryService, never()).getMeetingExport(1L);
    }

    @Test
    @DisplayName("담당 분반이면 회의록 데이터를 돌려준다")
    void collect_ReturnsDataForOwnedSection() {
        given(sectionQueryService.isActiveSectionOwnedByProfessor(1L, "prof")).willReturn(true);
        given(queryService.getMeetingExport(1L)).willReturn(MeetingExportData.EMPTY);

        assertThat(source.collect(1L, "prof")).isSameAs(MeetingExportData.EMPTY);
    }

    @Test
    @DisplayName("본문 파일은 팀명/회의록/일시_제목.pdf 경로에 회의록 한 건씩 짝지어진다")
    void documents_BuildsPathPerRecord() {
        MeetingExportData data = dataOf(record("1팀", "1차 회의", AT, "전체 본문"));

        List<ExportDocument> documents = source.documents(data);

        assertThat(documents).hasSize(1);
        assertThat(documents.get(0).path()).isEqualTo("1팀/회의록/2026-11-10_1405_1차 회의.pdf");
        assertThat(documents.get(0).record()).isSameAs(data.records().get(0));
    }

    @Test
    @DisplayName("renderPdf는 PDF 파일(%PDF 로 시작)을 만든다")
    void renderPdf_ProducesPdfBytes() {
        ExportDocument document = source.documents(dataOf(record("1팀", "1차 회의", AT, "본문"))).get(0);

        assertThat(new String(source.renderPdf(document), 0, 5, java.nio.charset.StandardCharsets.ISO_8859_1))
                .isEqualTo("%PDF-");
    }

    @Test
    @DisplayName("같은 팀에 일시와 제목이 같은 회의록이 있어도 서로 덮어쓰지 않는다")
    void contentFiles_AvoidsNameCollisions() {
        MeetingExportData data = dataOf(
                record("1팀", "정기 회의", AT, "첫째"),
                record("1팀", "정기 회의", AT, "둘째"),
                record("2팀", "정기 회의", AT, "다른 팀"));

        List<ExportDocument> files = source.documents(data);

        assertThat(files).extracting(ExportDocument::path).containsExactly(
                "1팀/회의록/2026-11-10_1405_정기 회의.pdf",
                "1팀/회의록/2026-11-10_1405_정기 회의-2.pdf",
                "2팀/회의록/2026-11-10_1405_정기 회의.pdf");
    }

    @Test
    @DisplayName("팀명·제목에 경로 이동이 들어 있어도 ZIP 밖으로 나가는 경로가 만들어지지 않는다")
    void contentFiles_NeverEscapesZipRoot() {
        MeetingExportData data = dataOf(
                record("../../팀", "../../evil", AT, "본문"),
                record(null, null, null, "본문"));

        List<ExportDocument> files = source.documents(data);

        assertThat(files).allSatisfy(file -> {
            assertThat(file.path()).doesNotStartWith("/");
            assertThat(file.path().split("/")).doesNotContain("..");
            assertThat(file.path().split("/")).hasSize(3);
        });
        assertThat(files.get(1).path()).isEqualTo("_/회의록/일시미정.pdf");
    }

    @Test
    @DisplayName("제목이 아주 길면 파일 이름에는 앞 60자만 쓴다")
    void contentFiles_ShortensLongTitleInFileName() {
        String title = "가".repeat(200);

        List<ExportDocument> files = source.documents(dataOf(record("1팀", title, AT, "본문")));

        assertThat(files.get(0).path()).isEqualTo("1팀/회의록/2026-11-10_1405_" + "가".repeat(60) + ".pdf");
    }

    @Test
    @DisplayName("제목 60자 경계에 이모지가 걸려도 반쪽을 남기지 않아 ZIP 항목으로 만들 수 있다")
    void documents_ShorteningDoesNotSplitSurrogatePair() throws Exception {
        String title = "가".repeat(59) + "😀" + "나".repeat(10);

        List<ExportDocument> files = source.documents(dataOf(record("1팀", title, AT, "본문")));

        assertThat(files.get(0).path()).isEqualTo("1팀/회의록/2026-11-10_1405_" + "가".repeat(59) + ".pdf");
        try (java.util.zip.ZipOutputStream zip = new java.util.zip.ZipOutputStream(
                new java.io.ByteArrayOutputStream())) {
            zip.putNextEntry(new java.util.zip.ZipEntry(files.get(0).path()));
            zip.closeEntry();
        }
    }

    @Test
    @DisplayName("정리한 이름이 같아지는 팀은 폴더를 나눠 회의록이 섞이지 않는다")
    void documents_SeparatesTeamFoldersById() {
        MeetingExportData data = dataOf(
                record("A/B", "회의", AT, "본문"),
                record("A_B", "회의", AT, "본문"),
                record("A/B", "회의", AT, "본문"));

        assertThat(source.documents(data)).extracting(ExportDocument::path).containsExactly(
                "A_B/회의록/2026-11-10_1405_회의.pdf",
                "A_B-2/회의록/2026-11-10_1405_회의.pdf",
                "A_B/회의록/2026-11-10_1405_회의-2.pdf");
    }

    @Test
    @DisplayName("PDF에는 그 회의록의 액션플랜만 짝지어진다")
    void documents_PairsActionsByRecordId() {
        MeetingExportData.ActionRow mine = action(1L, "내 것");
        MeetingExportData data = new MeetingExportData(
                List.of(record("1팀", "회의", AT, "본문")), List.of(mine, action(2L, "다른 회의")), List.of());

        assertThat(source.documents(data).get(0).actions()).containsExactly(mine);
    }

    private static MeetingExportData.ActionRow action(Long recordId, String content) {
        return new MeetingExportData.ActionRow(recordId, "1팀", "회의", KIM, content, null, null, AT, AT);
    }

    private static MeetingExportData.RecordRow record(String team, String title, LocalDateTime at, String content) {
        return new MeetingExportData.RecordRow(
                1L, (long) java.util.Objects.hashCode(team), team, title, MeetingPhase.PROPOSAL, at, "스터디룸", KIM, List.of(KIM), List.of(), 0, content, at, at);
    }

    private static MeetingExportData dataOf(MeetingExportData.RecordRow... records) {
        return new MeetingExportData(List.of(records), List.of(), List.of());
    }
}
