package sectionannouncement.export;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verifyNoInteractions;

import java.time.Clock;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.stream.IntStream;

import org.apache.poi.ss.usermodel.Row;
import org.apache.poi.ss.usermodel.Workbook;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.security.access.AccessDeniedException;

import kgu.developers.admin.sectionannouncement.export.AnnouncementExportSource;
import kgu.developers.admin.sectionannouncement.export.AnnouncementExportSource.ExportFileEntry;
import kgu.developers.domain.section.application.query.SectionQueryService;
import kgu.developers.domain.sectionannouncement.application.query.AnnouncementExportData;
import kgu.developers.domain.sectionannouncement.application.query.AnnouncementExportData.AnnouncementRow;
import kgu.developers.domain.sectionannouncement.application.query.AnnouncementExportData.AttachmentRow;
import kgu.developers.domain.sectionannouncement.application.query.AnnouncementExportQueryService;

class AnnouncementExportTest {

    private static final LocalDateTime AT = LocalDateTime.of(2026, 11, 10, 14, 5);

    private final SectionQueryService sectionQueryService = mock(SectionQueryService.class);
    private final AnnouncementExportQueryService queryService = mock(AnnouncementExportQueryService.class);
    private final AnnouncementExportSource source = new AnnouncementExportSource(
            sectionQueryService, queryService,
            Clock.fixed(Instant.parse("2026-12-18T03:00:00Z"), ZoneOffset.ofHours(9)));

    @Test
    @DisplayName("담당 분반이 아니면 조회하지 않고 거부한다")
    void collect_RejectsSectionNotOwnedByProfessor() {
        assertThatThrownBy(() -> source.collect(1L, "prof")).isInstanceOf(AccessDeniedException.class);
        verifyNoInteractions(queryService);
    }

    @Test
    @DisplayName("담당 분반이면 서비스 시계의 현재 시각으로 조회한다")
    void collect_QueriesWithServiceTime() {
        given(sectionQueryService.isActiveSectionOwnedByProfessor(1L, "prof")).willReturn(true);
        given(queryService.getAnnouncementExport(1L, LocalDateTime.of(2026, 12, 18, 12, 0)))
                .willReturn(AnnouncementExportData.EMPTY);

        assertThat(source.collect(1L, "prof")).isSameAs(AnnouncementExportData.EMPTY);
    }

    @Test
    @DisplayName("공지 시트에 상태와 첨부 파일 이름까지 쓰고, 수식처럼 보이는 값은 문자열로 고정한다")
    void writeSheets_WritesRows() throws Exception {
        AnnouncementExportData data = data(
                row("=제목", "내용", AT, false, file("a.pdf"), file("b.pdf")),
                row("예약", "내용", AT, true));

        try (Workbook workbook = new XSSFWorkbook()) {
            source.writeSheets(workbook, data);

            Row header = workbook.getSheet("공지").getRow(0);
            assertThat(IntStream.range(0, header.getLastCellNum())
                    .mapToObj(i -> header.getCell(i).getStringCellValue()).toList())
                    .containsExactly("게시 시각", "상태", "제목", "내용", "첨부 파일", "작성 시각", "마지막 수정 시각");
            Row first = workbook.getSheet("공지").getRow(1);
            assertThat(first.getCell(0).getStringCellValue()).isEqualTo("2026-11-10 14:05");
            assertThat(first.getCell(1).getStringCellValue()).isEqualTo("게시됨");
            assertThat(first.getCell(2).getCellStyle().getQuotePrefixed()).isTrue();
            assertThat(first.getCell(3).getCellStyle().getQuotePrefixed()).isFalse();
            assertThat(first.getCell(4).getStringCellValue()).isEqualTo("a.pdf, b.pdf");
            Row second = workbook.getSheet("공지").getRow(2);
            assertThat(second.getCell(1).getStringCellValue()).isEqualTo("게시 예정");
        }
    }

    @Test
    @DisplayName("한 칸 상한(32,767자)을 넘는 본문은 '내용(이어서)' 열에 나눠 적어 하나도 버리지 않는다")
    void writeSheets_SplitsOversizedContentWithoutLoss() throws Exception {
        // 상한 경계에 이모지(두 글자 한 쌍)가 걸리도록 만든다.
        String longText = "가".repeat(32_766) + "😀" + "나".repeat(40_000) + "끝";

        try (Workbook workbook = new XSSFWorkbook()) {
            source.writeSheets(workbook, data(
                    row("짧은", "글", AT, false), row("긴", longText, AT, false)));

            Row header = workbook.getSheet("공지").getRow(0);
            assertThat(header.getCell(7).getStringCellValue()).isEqualTo("내용(이어서)");
            assertThat(header.getCell(8).getStringCellValue()).isEqualTo("내용(이어서)");
            Row row = workbook.getSheet("공지").getRow(2);
            assertThat(row.getCell(3).getStringCellValue()).isEqualTo("가".repeat(32_766));
            assertThat(row.getCell(3).getStringCellValue()
                    + row.getCell(7).getStringCellValue()
                    + row.getCell(8).getStringCellValue()).isEqualTo(longText);
            assertThat(workbook.getSheet("공지").getRow(1).getCell(7)).isNull();
        }
    }

    @Test
    @DisplayName("첨부 파일 경로는 공지/게시일_제목/파일명이고, 첨부 없는 공지는 만들지 않는다")
    void fileEntries_BuildsPaths() {
        AnnouncementExportData data = data(
                row("안내", "내용", AT, false, file("a.pdf")),
                row("첨부 없음", "내용", AT, false));

        assertThat(source.fileEntries(data))
                .containsExactly(new ExportFileEntry("공지/2026-11-10_안내/a.pdf", "key-a.pdf", 10L));
    }

    @Test
    @DisplayName("같은 날 같은 제목의 공지, 같은 이름의 파일이 서로 덮어쓰지 않는다")
    void fileEntries_AvoidsNameCollisions() {
        AnnouncementExportData data = data(
                row("안내", "내용", AT, false, file("a.pdf"), file("a.pdf")),
                row("안내", "내용", AT, false, file("a.pdf")));

        assertThat(source.fileEntries(data)).extracting(ExportFileEntry::path).containsExactly(
                "공지/2026-11-10_안내/a.pdf",
                "공지/2026-11-10_안내/a-2.pdf",
                "공지/2026-11-10_안내-2/a.pdf");
    }

    @Test
    @DisplayName("제목 60자 경계에 이모지가 걸려도 반쪽을 남기지 않아 ZIP 항목으로 만들 수 있다")
    void fileEntries_ShorteningDoesNotSplitSurrogatePair() throws Exception {
        String title = "가".repeat(59) + "😀" + "나".repeat(10);
        AnnouncementRow announcement = row(title, "본문", AT, false, new AttachmentRow("a.pdf", "key-a", 10L));

        List<ExportFileEntry> entries = source.fileEntries(data(announcement));

        assertThat(entries.get(0).path()).isEqualTo("공지/2026-11-10_" + "가".repeat(59) + "/a.pdf");
        try (java.util.zip.ZipOutputStream zip = new java.util.zip.ZipOutputStream(
                new java.io.ByteArrayOutputStream())) {
            zip.putNextEntry(new java.util.zip.ZipEntry(entries.get(0).path()));
            zip.closeEntry();
        }
    }

    @Test
    @DisplayName("제목·파일명에 경로 이동이 있어도 ZIP 밖으로 나가지 않고, 긴 제목은 60자만 쓴다")
    void fileEntries_NeverEscapesZipRoot() {
        List<ExportFileEntry> entries = source.fileEntries(data(
                row("../../evil", "내용", AT, false, file("../../x.sh")),
                row("가".repeat(200), "내용", AT, false, file("a.pdf"))));

        assertThat(entries.get(0).path().split("/")).hasSize(3).doesNotContain("..");
        assertThat(entries.get(1).path()).isEqualTo("공지/2026-11-10_" + "가".repeat(60) + "/a.pdf");
    }

    private static AttachmentRow file(String name) {
        return new AttachmentRow(name, "key-" + name, 10L);
    }

    private static AnnouncementRow row(String title, String content, LocalDateTime at, boolean scheduled,
                                       AttachmentRow... files) {
        return new AnnouncementRow(title, content, at, scheduled, at, at, List.of(files));
    }

    private static AnnouncementExportData data(AnnouncementRow... rows) {
        return new AnnouncementExportData(List.of(rows));
    }
}
