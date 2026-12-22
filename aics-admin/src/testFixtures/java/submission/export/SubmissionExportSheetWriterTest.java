package submission.export;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.LocalDateTime;
import java.util.List;

import org.apache.poi.ss.usermodel.Cell;
import org.apache.poi.ss.usermodel.Row;
import org.apache.poi.ss.usermodel.Sheet;
import org.apache.poi.ss.usermodel.Workbook;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import kgu.developers.admin.submission.export.SubmissionExportSheetWriter;
import kgu.developers.domain.milestone.domain.MilestoneType;
import kgu.developers.domain.submission.application.query.SectionArtifactMember;
import kgu.developers.domain.submission.application.query.SubmissionExportData;
import kgu.developers.domain.submission.domain.ArtifactType;
import kgu.developers.domain.submission.domain.SubmissionStatus;

class SubmissionExportSheetWriterTest {

    private static final String[] SUBMISSION_HEADERS = {
            "팀", "팀원", "단계", "마감 시각", "상태", "현재 버전", "첫 제출", "최신 제출", "최초 제출 지각 여부",
            "최신 제출자", "재제출 열린 시각", "재제출 연 사람", "발표 순서", "완료 시각", "완료 처리자",
            "최신 파일 수", "최신 파일 용량(byte)", "내보내기 유의사항"};
    private static final String[] VERSION_HEADERS = {
            "팀", "단계", "버전", "설명", "변경 메모", "제출자", "제출 시각", "지각 여부"};
    private static final String[] CONFIRMATION_HEADERS = {"팀", "단계", "팀원", "확인한 버전", "확인 시각"};
    private static final String[] ARTIFACT_HEADERS = {
            "팀", "단계", "버전", "요구 산출물", "종류", "파일명", "파일 용량(byte)", "링크·내용"};

    private static final SectionArtifactMember KIM = new SectionArtifactMember("20261234", "김철수");
    private static final SectionArtifactMember WITHDRAWN = new SectionArtifactMember("20261235", null);

    @Test
    @DisplayName("네 시트를 정해진 이름과 열 순서로 만든다")
    void write_WritesFourSheetsWithHeaders() throws Exception {
        try (Workbook workbook = write(data())) {
            assertThat(workbook.getNumberOfSheets()).isEqualTo(4);
            assertThat(headerOf(workbook.getSheet("제출 현황"))).containsExactly(SUBMISSION_HEADERS);
            assertThat(headerOf(workbook.getSheet("제출 버전 이력"))).containsExactly(VERSION_HEADERS);
            assertThat(headerOf(workbook.getSheet("팀원 확인"))).containsExactly(CONFIRMATION_HEADERS);
            assertThat(headerOf(workbook.getSheet("제출 산출물"))).containsExactly(ARTIFACT_HEADERS);
        }
    }

    @Test
    @DisplayName("제출된 단계는 상태·시각·제출자·파일 집계를 적고 학번과 이름을 함께 쓴다")
    void write_WritesSubmittedRow() throws Exception {
        try (Workbook workbook = write(data())) {
            Row row = workbook.getSheet("제출 현황").getRow(1);

            assertThat(row.getCell(0).getStringCellValue()).isEqualTo("1팀");
            assertThat(row.getCell(1).getStringCellValue()).isEqualTo("20261234 김철수, 20261235 (탈퇴한 사용자)");
            assertThat(row.getCell(2).getStringCellValue()).isEqualTo("최종 보고서");
            assertThat(row.getCell(3).getStringCellValue()).isEqualTo("2026-11-19 23:59");
            assertThat(row.getCell(4).getStringCellValue()).isEqualTo("SUBMITTED");
            assertThat(row.getCell(5).getNumericCellValue()).isEqualTo(2);
            assertThat(row.getCell(6).getStringCellValue()).isEqualTo("2026-11-18 09:00");
            assertThat(row.getCell(7).getStringCellValue()).isEqualTo("2026-11-20 09:00");
            assertThat(row.getCell(8).getStringCellValue()).isEqualTo("아니오");
            assertThat(row.getCell(9).getStringCellValue()).isEqualTo("20261234 김철수");
            assertThat(row.getCell(15).getNumericCellValue()).isEqualTo(1);
            assertThat(row.getCell(16).getNumericCellValue()).isEqualTo(1_000);
            assertThat(row.getCell(17).getStringCellValue()).isEqualTo("현재 버전 3의 제출 이력이 없어 파일을 제외함");
        }
    }

    @Test
    @DisplayName("미제출 줄은 버전·시각·지각을 비워 두고 파일 수는 0이다")
    void write_LeavesBlankForNotSubmitted() throws Exception {
        SubmissionExportData.SubmissionRow notSubmitted = new SubmissionExportData.SubmissionRow(
                "2팀", List.of(KIM), "발표 자료", MilestoneType.PRESENTATION, null,
                SubmissionStatus.NOT_SUBMITTED, null, null, null, null, null, null, null, null, null, null, 0, 0L, null);

        try (Workbook workbook = write(new SubmissionExportData(
                List.of(notSubmitted), List.of(), List.of(), List.of(), List.of()))) {
            Row row = workbook.getSheet("제출 현황").getRow(1);

            assertThat(row.getCell(2).getStringCellValue()).isEqualTo("발표 자료");
            assertThat(row.getCell(4).getStringCellValue()).isEqualTo("NOT_SUBMITTED");
            assertThat(row.getCell(5)).isNull();
            assertThat(row.getCell(6).getStringCellValue()).isEmpty();
            assertThat(row.getCell(8).getStringCellValue()).isEmpty();
            assertThat(row.getCell(12)).isNull();
            assertThat(row.getCell(15).getNumericCellValue()).isZero();
        }
    }

    @Test
    @DisplayName("버전 이력·팀원 확인·산출물 시트에 각 줄을 적는다")
    void write_WritesVersionConfirmationAndArtifactRows() throws Exception {
        try (Workbook workbook = write(data())) {
            Row version = workbook.getSheet("제출 버전 이력").getRow(1);
            assertThat(version.getCell(2).getNumericCellValue()).isEqualTo(1);
            assertThat(version.getCell(3).getStringCellValue()).isEqualTo("초안");
            assertThat(version.getCell(5).getStringCellValue()).isEqualTo("20261234 김철수");
            assertThat(version.getCell(7).getStringCellValue()).isEqualTo("예");

            Row confirmation = workbook.getSheet("팀원 확인").getRow(1);
            assertThat(confirmation.getCell(2).getStringCellValue()).isEqualTo("20261235 (탈퇴한 사용자)");
            assertThat(confirmation.getCell(4).getStringCellValue()).isEqualTo("2026-11-19 20:00");

            Row file = workbook.getSheet("제출 산출물").getRow(1);
            assertThat(file.getCell(4).getStringCellValue()).isEqualTo("FILE");
            assertThat(file.getCell(5).getStringCellValue()).isEqualTo("report.pdf");
            assertThat(file.getCell(6).getNumericCellValue()).isEqualTo(1_000);
            Row link = workbook.getSheet("제출 산출물").getRow(2);
            assertThat(link.getCell(3).getStringCellValue()).isEqualTo("발표 영상");
            assertThat(link.getCell(4).getStringCellValue()).isEqualTo("LINK");
            assertThat(link.getCell(6)).isNull();
            assertThat(link.getCell(7).getStringCellValue()).isEqualTo("https://youtu.be/abc");
        }
    }

    @Test
    @DisplayName("수식처럼 읽힐 수 있는 값은 문자열로 고정해 엑셀이 실행하지 않게 한다")
    void write_QuotePrefixesFormulaLikeValues() throws Exception {
        SubmissionExportData.VersionRow version = new SubmissionExportData.VersionRow(
                "=HYPERLINK(\"http://x\")", "단계", 1, "+1+1", "-2", KIM, LocalDateTime.of(2026, 11, 18, 9, 0), false);
        SubmissionExportData.ArtifactRow artifact = new SubmissionExportData.ArtifactRow(
                "@팀", "단계", 1, null, ArtifactType.TEXT, null, null, "\t=cmd");

        try (Workbook workbook = write(new SubmissionExportData(
                List.of(), List.of(version), List.of(), List.of(artifact), List.of()))) {
            Row versionRow = workbook.getSheet("제출 버전 이력").getRow(1);
            assertThat(versionRow.getCell(0).getStringCellValue()).startsWith("=HYPERLINK");
            assertThat(versionRow.getCell(0).getCellStyle().getQuotePrefixed()).isTrue();
            assertThat(versionRow.getCell(3).getCellStyle().getQuotePrefixed()).isTrue();
            assertThat(versionRow.getCell(4).getCellStyle().getQuotePrefixed()).isTrue();
            assertThat(versionRow.getCell(1).getCellStyle().getQuotePrefixed()).isFalse();

            Row artifactRow = workbook.getSheet("제출 산출물").getRow(1);
            assertThat(artifactRow.getCell(0).getCellStyle().getQuotePrefixed()).isTrue();
            assertThat(artifactRow.getCell(7).getCellStyle().getQuotePrefixed()).isTrue();
        }
    }

    @Test
    @DisplayName("한 칸 상한(32,767자)을 넘는 글은 잘라 써서 파일이 깨지지 않게 한다")
    void write_TruncatesOversizedCell() throws Exception {
        SubmissionExportData.ArtifactRow artifact = new SubmissionExportData.ArtifactRow(
                "1팀", "단계", 1, null, ArtifactType.TEXT, null, null, "가".repeat(40_000));

        try (Workbook workbook = write(new SubmissionExportData(
                List.of(), List.of(), List.of(), List.of(artifact), List.of()))) {
            Cell cell = workbook.getSheet("제출 산출물").getRow(1).getCell(7);

            assertThat(cell.getStringCellValue()).hasSize(32_767).endsWith("…(잘림)");
        }
    }

    @Test
    @DisplayName("잘리는 경계에 이모지가 걸려도 반쪽만 남기지 않고 한 칸 앞에서 끊는다")
    void write_TruncationDoesNotSplitSurrogatePair() throws Exception {
        // 자르는 위치(32,762번째 글자) 바로 앞에 이모지의 앞 절반이 오도록 만든다.
        String text = "가".repeat(32_761) + "😀" + "나".repeat(100);
        SubmissionExportData.ArtifactRow artifact = new SubmissionExportData.ArtifactRow(
                "1팀", "단계", 1, null, ArtifactType.TEXT, null, null, text);

        try (Workbook workbook = write(new SubmissionExportData(
                List.of(), List.of(), List.of(), List.of(artifact), List.of()))) {
            String value = workbook.getSheet("제출 산출물").getRow(1).getCell(7).getStringCellValue();

            assertThat(value).isEqualTo("가".repeat(32_761) + "…(잘림)");
            assertThat(value.chars().noneMatch(c -> Character.isSurrogate((char) c))).isTrue();
        }
    }

    @Test
    @DisplayName("내보낼 값이 없어도 헤더만 있는 시트 네 개가 만들어진다")
    void write_EmptyDataKeepsHeaders() throws Exception {
        try (Workbook workbook = write(SubmissionExportData.EMPTY)) {
            assertThat(workbook.getNumberOfSheets()).isEqualTo(4);
            assertThat(workbook.getSheet("제출 현황").getLastRowNum()).isZero();
            assertThat(workbook.getSheet("제출 산출물").getLastRowNum()).isZero();
        }
    }

    private static Workbook write(SubmissionExportData data) {
        Workbook workbook = new XSSFWorkbook();
        SubmissionExportSheetWriter.write(workbook, data);
        return workbook;
    }

    private static List<String> headerOf(Sheet sheet) {
        Row header = sheet.getRow(0);
        return java.util.stream.IntStream.range(0, header.getLastCellNum())
                .mapToObj(i -> header.getCell(i).getStringCellValue())
                .toList();
    }

    private static SubmissionExportData data() {
        LocalDateTime due = LocalDateTime.of(2026, 11, 19, 23, 59);
        SubmissionExportData.SubmissionRow submission = new SubmissionExportData.SubmissionRow(
                "1팀", List.of(KIM, WITHDRAWN), "최종 보고서", MilestoneType.FINAL_REPORT, due,
                SubmissionStatus.SUBMITTED, 2, LocalDateTime.of(2026, 11, 18, 9, 0),
                LocalDateTime.of(2026, 11, 20, 9, 0), false, KIM, null, null, null, null, null, 1, 1_000L,
                "현재 버전 3의 제출 이력이 없어 파일을 제외함");
        SubmissionExportData.VersionRow version = new SubmissionExportData.VersionRow(
                "1팀", "최종 보고서", 1, "초안", null, KIM, LocalDateTime.of(2026, 11, 20, 0, 5), true);
        SubmissionExportData.ConfirmationRow confirmation = new SubmissionExportData.ConfirmationRow(
                "1팀", "최종 보고서", WITHDRAWN, 2, LocalDateTime.of(2026, 11, 19, 20, 0));
        SubmissionExportData.ArtifactRow file = new SubmissionExportData.ArtifactRow(
                "1팀", "최종 보고서", 2, null, ArtifactType.FILE, "report.pdf", 1_000L, null);
        SubmissionExportData.ArtifactRow link = new SubmissionExportData.ArtifactRow(
                "1팀", "최종 보고서", 2, "발표 영상", ArtifactType.LINK, null, null, "https://youtu.be/abc");
        return new SubmissionExportData(
                List.of(submission), List.of(version), List.of(confirmation), List.of(file, link), List.of());
    }
}
