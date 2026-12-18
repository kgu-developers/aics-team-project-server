package teammessage.export;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;

import java.time.LocalDateTime;
import java.util.Arrays;
import java.util.List;
import java.util.stream.IntStream;

import org.apache.poi.ss.usermodel.Row;
import org.apache.poi.ss.usermodel.Sheet;
import org.apache.poi.ss.usermodel.Workbook;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.security.access.AccessDeniedException;

import kgu.developers.admin.teammessage.export.MessageExportSource;
import kgu.developers.domain.section.application.query.SectionQueryService;
import kgu.developers.domain.submission.application.query.SectionArtifactMember;
import kgu.developers.domain.teammessage.application.query.MessageExportData;
import kgu.developers.domain.teammessage.application.query.MessageExportQueryService;
import kgu.developers.domain.teammessage.domain.TeamMessageRelatedType;

class MessageExportTest {

    private static final LocalDateTime AT = LocalDateTime.of(2026, 11, 10, 14, 5);
    private static final SectionArtifactMember PROF = new SectionArtifactMember("prof", "이교수");

    private final SectionQueryService sectionQueryService = mock(SectionQueryService.class);
    private final MessageExportQueryService queryService = mock(MessageExportQueryService.class);
    private final MessageExportSource source = new MessageExportSource(sectionQueryService, queryService);

    @Test
    @DisplayName("담당 분반이 아니면 조회하지 않고 거부한다")
    void collect_RejectsSectionNotOwnedByProfessor() {
        given(sectionQueryService.isActiveSectionOwnedByProfessor(1L, "prof")).willReturn(false);

        assertThatThrownBy(() -> source.collect(1L, "prof")).isInstanceOf(AccessDeniedException.class);
        verify(queryService, never()).getMessageExport(1L);
    }

    @Test
    @DisplayName("담당 분반이면 쪽지 데이터를 돌려준다")
    void collect_ReturnsDataForOwnedSection() {
        given(sectionQueryService.isActiveSectionOwnedByProfessor(1L, "prof")).willReturn(true);
        given(queryService.getMessageExport(1L)).willReturn(MessageExportData.EMPTY);

        assertThat(source.collect(1L, "prof")).isSameAs(MessageExportData.EMPTY);
    }

    @Test
    @DisplayName("쪽지·일괄 발송 시트를 정해진 열 순서로 쓴다")
    void writeSheets_WritesRows() throws Exception {
        MessageExportData data = new MessageExportData(
                List.of(new MessageExportData.MessageRow(
                        "1팀", AT, PROF, true, TeamMessageRelatedType.MID_REPORT, "보완해 주세요", true, true)),
                List.of(new MessageExportData.BroadcastRow(AT, PROF, "전체 안내", List.of("1팀", "2팀"))));

        try (Workbook workbook = write(data)) {
            assertThat(workbook.getNumberOfSheets()).isEqualTo(2);
            assertThat(cells(workbook.getSheet("쪽지"), 0))
                    .containsExactly("팀", "보낸 시각", "보낸 사람", "구분", "관련 항목", "내용", "중요 표시", "일괄 발송");
            assertThat(cells(workbook.getSheet("쪽지"), 1)).containsExactly(
                    "1팀", "2026-11-10 14:05", "prof 이교수", "교수", "중간 보고서", "보완해 주세요", "O", "O");

            Row broadcast = workbook.getSheet("일괄 발송").getRow(1);
            assertThat(broadcast.getCell(2).getStringCellValue()).isEqualTo("전체 안내");
            assertThat(broadcast.getCell(3).getNumericCellValue()).isEqualTo(2);
            assertThat(broadcast.getCell(4).getStringCellValue()).isEqualTo("1팀, 2팀");
        }
    }

    @Test
    @DisplayName("수식처럼 읽힐 수 있는 내용은 문자열로 고정하고, 학생의 일반 쪽지는 표시 칸을 비운다")
    void writeSheets_GuardsFormulaAndLeavesFlagsBlank() throws Exception {
        MessageExportData data = new MessageExportData(
                List.of(new MessageExportData.MessageRow(
                        "1팀", AT, null, false, TeamMessageRelatedType.GENERAL, "=1+1", false, false)),
                List.of());

        try (Workbook workbook = write(data)) {
            Row row = workbook.getSheet("쪽지").getRow(1);
            assertThat(row.getCell(5).getCellStyle().getQuotePrefixed()).isTrue();
            assertThat(row.getCell(0).getCellStyle().getQuotePrefixed()).isFalse();
            assertThat(row.getCell(2).getStringCellValue()).isEmpty();
            assertThat(row.getCell(3).getStringCellValue()).isEqualTo("학생");
            assertThat(row.getCell(6).getStringCellValue()).isEmpty();
            assertThat(row.getCell(7).getStringCellValue()).isEmpty();
        }
    }

    @Test
    @DisplayName("모든 관련 항목에 한글 이름이 있다")
    void writeSheets_LabelsEveryRelatedType() throws Exception {
        List<MessageExportData.MessageRow> rows = Arrays.stream(TeamMessageRelatedType.values())
                .map(type -> new MessageExportData.MessageRow("1팀", AT, PROF, true, type, "글", false, false))
                .toList();

        try (Workbook workbook = write(new MessageExportData(rows, List.of()))) {
            Sheet sheet = workbook.getSheet("쪽지");
            assertThat(IntStream.rangeClosed(1, rows.size())
                    .mapToObj(i -> sheet.getRow(i).getCell(4).getStringCellValue())
                    .toList())
                    .containsExactly("제안서", "회의", "중간 보고서", "최종 제출", "검토", "질문", "일반");
        }
    }

    @Test
    @DisplayName("한 칸 상한(32,767자)을 넘는 내용은 잘라 쓴다")
    void writeSheets_TruncatesOversizedMessage() throws Exception {
        MessageExportData data = new MessageExportData(
                List.of(new MessageExportData.MessageRow(
                        "1팀", AT, PROF, true, TeamMessageRelatedType.GENERAL, "가".repeat(40_000), false, false)),
                List.of());

        try (Workbook workbook = write(data)) {
            assertThat(workbook.getSheet("쪽지").getRow(1).getCell(5).getStringCellValue())
                    .hasSize(32_767).endsWith("…(잘림)");
        }
    }

    private Workbook write(MessageExportData data) {
        Workbook workbook = new XSSFWorkbook();
        source.writeSheets(workbook, data);
        return workbook;
    }

    private static List<String> cells(Sheet sheet, int rowNumber) {
        Row row = sheet.getRow(rowNumber);
        return IntStream.range(0, row.getLastCellNum())
                .mapToObj(i -> row.getCell(i).getStringCellValue())
                .toList();
    }
}
