package meetingrecord.export;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.LocalDateTime;
import java.util.List;
import java.util.stream.IntStream;

import org.apache.poi.ss.usermodel.Row;
import org.apache.poi.ss.usermodel.Sheet;
import org.apache.poi.ss.usermodel.Workbook;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import kgu.developers.admin.meetingrecord.export.MeetingExportSheetWriter;
import kgu.developers.domain.meetingrecord.application.query.MeetingExportData;
import kgu.developers.domain.meetingrecord.domain.MeetingActionStatus;
import kgu.developers.domain.meetingrecord.domain.MeetingPhase;
import kgu.developers.domain.submission.application.query.SectionArtifactMember;

class MeetingExportSheetWriterTest {

    private static final String[] RECORD_HEADERS = {
            "회의록 ID", "팀", "단계", "제목", "회의 일시", "장소", "작성자", "참석자", "연결된 마일스톤",
            "수정 횟수", "본문", "작성 시각", "마지막 수정 시각"};
    private static final String[] ACTION_HEADERS = {
            "회의록 ID", "팀", "회의록", "담당자", "내용", "상태", "마감 시각", "작성 시각", "마지막 수정 시각"};
    private static final String[] EDIT_LOG_HEADERS = {"회의록 ID", "팀", "회의록", "수정자", "수정 사유", "수정 시각"};

    private static final SectionArtifactMember KIM = new SectionArtifactMember("20261234", "김철수");
    private static final SectionArtifactMember WITHDRAWN = new SectionArtifactMember("20261235", null);
    private static final LocalDateTime AT = LocalDateTime.of(2026, 11, 10, 14, 0);

    @Test
    @DisplayName("세 시트를 정해진 이름과 열 순서로 만든다")
    void write_WritesThreeSheetsWithHeaders() throws Exception {
        try (Workbook workbook = write(data())) {
            assertThat(workbook.getNumberOfSheets()).isEqualTo(3);
            assertThat(headerOf(workbook.getSheet("회의록"))).containsExactly(RECORD_HEADERS);
            assertThat(headerOf(workbook.getSheet("액션플랜"))).containsExactly(ACTION_HEADERS);
            assertThat(headerOf(workbook.getSheet("회의록 수정 로그"))).containsExactly(EDIT_LOG_HEADERS);
        }
    }

    @Test
    @DisplayName("회의록 줄에 단계·일시·작성자·참석자·연결 단계·수정 횟수·본문을 적는다")
    void write_WritesRecordRow() throws Exception {
        try (Workbook workbook = write(data())) {
            Row row = workbook.getSheet("회의록").getRow(1);

            assertThat(row.getCell(0).getNumericCellValue()).isEqualTo(7);
            assertThat(row.getCell(1).getStringCellValue()).isEqualTo("1팀");
            assertThat(workbook.getSheet("액션플랜").getRow(1).getCell(0).getNumericCellValue()).isEqualTo(7);
            assertThat(workbook.getSheet("회의록 수정 로그").getRow(1).getCell(0).getNumericCellValue()).isEqualTo(7);
            assertThat(row.getCell(2).getStringCellValue()).isEqualTo("중간점검");
            assertThat(row.getCell(3).getStringCellValue()).isEqualTo("1차 회의");
            assertThat(row.getCell(4).getStringCellValue()).isEqualTo("2026-11-10 14:00");
            assertThat(row.getCell(5).getStringCellValue()).isEqualTo("스터디룸");
            assertThat(row.getCell(6).getStringCellValue()).isEqualTo("20261234 김철수");
            assertThat(row.getCell(7).getStringCellValue()).isEqualTo("20261234 김철수, 20261235 (탈퇴한 사용자)");
            assertThat(row.getCell(8).getStringCellValue()).isEqualTo("제안서 제출, 중간점검");
            assertThat(row.getCell(9).getNumericCellValue()).isEqualTo(2);
            assertThat(row.getCell(10).getStringCellValue()).isEqualTo("회의 본문");
        }
    }

    @Test
    @DisplayName("액션플랜과 수정 로그 줄을 적고, 담당자가 없으면 비운다")
    void write_WritesActionAndEditLogRows() throws Exception {
        try (Workbook workbook = write(data())) {
            Row action = workbook.getSheet("액션플랜").getRow(1);
            assertThat(action.getCell(2).getStringCellValue()).isEqualTo("1차 회의");
            assertThat(action.getCell(3).getStringCellValue()).isEqualTo("20261235 (탈퇴한 사용자)");
            assertThat(action.getCell(5).getStringCellValue()).isEqualTo("IN_PROGRESS");
            assertThat(action.getCell(6).getStringCellValue()).isEqualTo("2026-11-13 14:00");
            assertThat(workbook.getSheet("액션플랜").getRow(2).getCell(3).getStringCellValue()).isEmpty();

            Row log = workbook.getSheet("회의록 수정 로그").getRow(1);
            assertThat(log.getCell(3).getStringCellValue()).isEqualTo("20261234 김철수");
            assertThat(log.getCell(4).getStringCellValue()).isEqualTo("참석자 표기 수정");
            assertThat(log.getCell(5).getStringCellValue()).isEqualTo("2026-11-10 19:00");
        }
    }

    @Test
    @DisplayName("수식처럼 읽힐 수 있는 팀명·제목·본문·사유는 문자열로 고정한다")
    void write_QuotePrefixesFormulaLikeValues() throws Exception {
        MeetingExportData.RecordRow record = new MeetingExportData.RecordRow(
                7L, 1L, "=HYPERLINK(\"http://x\")", "+제목", MeetingPhase.FINAL, AT, "-장소", KIM, List.of(), List.of(),
                0, "@본문", AT, AT);
        MeetingExportData.ActionRow action = new MeetingExportData.ActionRow(
                7L, "1팀", "회의", KIM, "\t=cmd", MeetingActionStatus.TODO, null, AT, AT);
        MeetingExportData.EditLogRow log = new MeetingExportData.EditLogRow(7L, "1팀", "회의", KIM, "=1+1", AT);

        try (Workbook workbook = write(new MeetingExportData(List.of(record), List.of(action), List.of(log)))) {
            Row row = workbook.getSheet("회의록").getRow(1);
            assertThat(row.getCell(1).getCellStyle().getQuotePrefixed()).isTrue();
            assertThat(row.getCell(3).getCellStyle().getQuotePrefixed()).isTrue();
            assertThat(row.getCell(5).getCellStyle().getQuotePrefixed()).isTrue();
            assertThat(row.getCell(10).getCellStyle().getQuotePrefixed()).isTrue();
            assertThat(row.getCell(2).getCellStyle().getQuotePrefixed()).isFalse();
            assertThat(workbook.getSheet("액션플랜").getRow(1).getCell(4).getCellStyle().getQuotePrefixed()).isTrue();
            assertThat(workbook.getSheet("회의록 수정 로그").getRow(1).getCell(4).getCellStyle().getQuotePrefixed())
                    .isTrue();
        }
    }

    @Test
    @DisplayName("한 칸 상한(32,767자)을 넘는 본문은 잘라 쓰고 전체는 PDF 파일을 보라고 알린다")
    void write_TruncatesOversizedContent() throws Exception {
        MeetingExportData.RecordRow record = new MeetingExportData.RecordRow(
                7L, 1L, "1팀", "긴 회의", MeetingPhase.PROPOSAL, AT, null, KIM, List.of(), List.of(),
                0, "가".repeat(40_000), AT, AT);

        try (Workbook workbook = write(new MeetingExportData(List.of(record), List.of(), List.of()))) {
            String cell = workbook.getSheet("회의록").getRow(1).getCell(10).getStringCellValue();

            assertThat(cell).hasSize(32_767).endsWith("…(잘림, 전체는 PDF 파일 참고)");
        }
    }

    @Test
    @DisplayName("잘리는 경계에 이모지가 걸려도 반쪽만 남기지 않고 한 칸 앞에서 끊는다")
    void write_TruncationDoesNotSplitSurrogatePair() throws Exception {
        String suffix = "…(잘림, 전체는 PDF 파일 참고)";
        int end = 32_767 - suffix.length();
        // 자르는 위치 바로 앞에 이모지의 앞 절반이 오도록 만든다.
        String content = "가".repeat(end - 1) + "😀" + "나".repeat(100);
        MeetingExportData.RecordRow record = new MeetingExportData.RecordRow(
                7L, 1L, "1팀", "긴 회의", MeetingPhase.PROPOSAL, AT, null, KIM, List.of(), List.of(),
                0, content, AT, AT);

        try (Workbook workbook = write(new MeetingExportData(List.of(record), List.of(), List.of()))) {
            String cell = workbook.getSheet("회의록").getRow(1).getCell(10).getStringCellValue();

            assertThat(cell).isEqualTo("가".repeat(end - 1) + suffix);
            assertThat(cell.chars().noneMatch(c -> Character.isSurrogate((char) c))).isTrue();
        }
    }

    @Test
    @DisplayName("내보낼 값이 없어도 헤더만 있는 시트 세 개가 만들어진다")
    void write_EmptyDataKeepsHeaders() throws Exception {
        try (Workbook workbook = write(MeetingExportData.EMPTY)) {
            assertThat(workbook.getNumberOfSheets()).isEqualTo(3);
            assertThat(workbook.getSheet("회의록").getLastRowNum()).isZero();
            assertThat(workbook.getSheet("액션플랜").getLastRowNum()).isZero();
        }
    }

    private static Workbook write(MeetingExportData data) {
        Workbook workbook = new XSSFWorkbook();
        MeetingExportSheetWriter.write(workbook, data);
        return workbook;
    }

    private static List<String> headerOf(Sheet sheet) {
        Row header = sheet.getRow(0);
        return IntStream.range(0, header.getLastCellNum())
                .mapToObj(i -> header.getCell(i).getStringCellValue())
                .toList();
    }

    private static MeetingExportData data() {
        MeetingExportData.RecordRow record = new MeetingExportData.RecordRow(
                7L, 1L, "1팀", "1차 회의", MeetingPhase.MID_CHECK, AT, "스터디룸", KIM, List.of(KIM, WITHDRAWN),
                List.of("제안서 제출", "중간점검"), 2, "회의 본문", AT, AT.plusHours(5));
        MeetingExportData.ActionRow action = new MeetingExportData.ActionRow(
                7L, "1팀", "1차 회의", WITHDRAWN, "API 정리", MeetingActionStatus.IN_PROGRESS,
                AT.plusDays(3), AT, AT);
        MeetingExportData.ActionRow noAssignee = new MeetingExportData.ActionRow(
                7L, "1팀", "1차 회의", null, "담당 미정", MeetingActionStatus.TODO, null, AT, AT);
        MeetingExportData.EditLogRow log = new MeetingExportData.EditLogRow(
                7L, "1팀", "1차 회의", KIM, "참석자 표기 수정", AT.plusHours(5));
        return new MeetingExportData(List.of(record), List.of(action, noAssignee), List.of(log));
    }
}
