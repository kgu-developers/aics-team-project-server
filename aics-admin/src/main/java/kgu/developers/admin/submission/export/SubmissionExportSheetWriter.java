package kgu.developers.admin.submission.export;

import static java.util.stream.Collectors.joining;

import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.List;

import org.apache.poi.ss.usermodel.Cell;
import org.apache.poi.ss.usermodel.CellStyle;
import org.apache.poi.ss.usermodel.Row;
import org.apache.poi.ss.usermodel.Sheet;
import org.apache.poi.ss.usermodel.Workbook;

import kgu.developers.domain.milestone.domain.MilestoneType;
import kgu.developers.domain.submission.application.query.SectionArtifactMember;
import kgu.developers.domain.submission.application.query.SubmissionExportData;

// 제출물(최종 보고서·발표 자료) 내보내기 시트를 통합문서에 쓴다. DB 조회와 분리해 두어
// 통합문서를 만드는 동안 트랜잭션과 커넥션을 붙잡지 않는다(SectionArtifactExcelWriter와 같은 이유).
public final class SubmissionExportSheetWriter {
    public static final String SUBMISSION_SHEET = "제출 현황";
    public static final String VERSION_SHEET = "제출 버전 이력";
    public static final String CONFIRMATION_SHEET = "팀원 확인";
    public static final String ARTIFACT_SHEET = "제출 산출물";

    static final String[] SUBMISSION_HEADERS = {
            "팀", "팀원", "단계", "마감 시각", "상태", "현재 버전", "첫 제출", "최신 제출", "최초 제출 지각 여부",
            "최신 제출자", "재제출 열린 시각", "재제출 연 사람", "발표 순서", "완료 시각", "완료 처리자",
            "최신 파일 수", "최신 파일 용량(byte)", "내보내기 유의사항"};
    static final String[] VERSION_HEADERS = {
            "팀", "단계", "버전", "설명", "변경 메모", "제출자", "제출 시각", "지각 여부"};
    static final String[] CONFIRMATION_HEADERS = {"팀", "단계", "팀원", "확인한 버전", "확인 시각"};
    static final String[] ARTIFACT_HEADERS = {
            "팀", "단계", "버전", "요구 산출물", "종류", "파일명", "파일 용량(byte)", "링크·내용"};

    private static final DateTimeFormatter TIME_FORMATTER = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm");
    // 팀명·이름·메모는 사용자가 입력한 값이라 =HYPERLINK(...)처럼 수식으로 읽힐 수 있는 문자로 시작할 수 있다.
    // 탭·줄바꿈으로 시작하는 값도 일부 프로그램에서 수식으로 취급되므로 함께 막는다.
    private static final String FORMULA_STARTERS = "=+-@\t\r";
    // 엑셀 셀 한 칸에 넣을 수 있는 글자 수 상한은 32,767자다. 넘으면 파일이 깨지므로 잘라 쓴다.
    static final int MAX_CELL_LENGTH = 32_767;
    private static final String TRUNCATED_SUFFIX = "…(잘림)";

    private SubmissionExportSheetWriter() {
    }

    public static void write(Workbook workbook, SubmissionExportData data) {
        CellStyle textStyle = workbook.createCellStyle();
        textStyle.setQuotePrefixed(true);

        writeSubmissionSheet(workbook.createSheet(SUBMISSION_SHEET), data.submissions(), textStyle);
        writeVersionSheet(workbook.createSheet(VERSION_SHEET), data.versions(), textStyle);
        writeConfirmationSheet(workbook.createSheet(CONFIRMATION_SHEET), data.confirmations(), textStyle);
        writeArtifactSheet(workbook.createSheet(ARTIFACT_SHEET), data.artifacts(), textStyle);
    }

    private static void writeSubmissionSheet(
            Sheet sheet,
            List<SubmissionExportData.SubmissionRow> rows,
            CellStyle textStyle
    ) {
        writeHeader(sheet, SUBMISSION_HEADERS);
        int rowNumber = 1;
        for (SubmissionExportData.SubmissionRow source : rows) {
            Row row = sheet.createRow(rowNumber++);
            writeText(row, 0, source.teamName(), textStyle);
            writeText(row, 1, members(source.members()), textStyle);
            writeText(row, 2, stageLabel(source.milestoneType(), source.milestoneTitle()), textStyle);
            writeText(row, 3, format(source.dueAt()), textStyle);
            writeText(row, 4, source.status().name(), textStyle);
            writeNumber(row, 5, source.currentVersion());
            writeText(row, 6, format(source.firstSubmittedAt()), textStyle);
            writeText(row, 7, format(source.latestSubmittedAt()), textStyle);
            writeText(row, 8, lateMark(source.late()), textStyle);
            writeText(row, 9, person(source.latestSubmitter()), textStyle);
            writeText(row, 10, format(source.reopenedAt()), textStyle);
            writeText(row, 11, person(source.reopenedBy()), textStyle);
            writeNumber(row, 12, source.presentationOrder());
            writeText(row, 13, format(source.completedAt()), textStyle);
            writeText(row, 14, person(source.completedBy()), textStyle);
            row.createCell(15).setCellValue(source.fileCount());
            row.createCell(16).setCellValue(source.totalFileSize());
            writeText(row, 17, source.note(), textStyle);
        }
    }

    private static void writeVersionSheet(
            Sheet sheet,
            List<SubmissionExportData.VersionRow> rows,
            CellStyle textStyle
    ) {
        writeHeader(sheet, VERSION_HEADERS);
        int rowNumber = 1;
        for (SubmissionExportData.VersionRow source : rows) {
            Row row = sheet.createRow(rowNumber++);
            writeText(row, 0, source.teamName(), textStyle);
            writeText(row, 1, source.milestoneTitle(), textStyle);
            row.createCell(2).setCellValue(source.version());
            writeText(row, 3, source.description(), textStyle);
            writeText(row, 4, source.changeNote(), textStyle);
            writeText(row, 5, person(source.submitter()), textStyle);
            writeText(row, 6, format(source.submittedAt()), textStyle);
            writeText(row, 7, lateMark(source.late()), textStyle);
        }
    }

    private static void writeConfirmationSheet(
            Sheet sheet,
            List<SubmissionExportData.ConfirmationRow> rows,
            CellStyle textStyle
    ) {
        writeHeader(sheet, CONFIRMATION_HEADERS);
        int rowNumber = 1;
        for (SubmissionExportData.ConfirmationRow source : rows) {
            Row row = sheet.createRow(rowNumber++);
            writeText(row, 0, source.teamName(), textStyle);
            writeText(row, 1, source.milestoneTitle(), textStyle);
            writeText(row, 2, person(source.member()), textStyle);
            row.createCell(3).setCellValue(source.version());
            writeText(row, 4, format(source.confirmedAt()), textStyle);
        }
    }

    private static void writeArtifactSheet(
            Sheet sheet,
            List<SubmissionExportData.ArtifactRow> rows,
            CellStyle textStyle
    ) {
        writeHeader(sheet, ARTIFACT_HEADERS);
        int rowNumber = 1;
        for (SubmissionExportData.ArtifactRow source : rows) {
            Row row = sheet.createRow(rowNumber++);
            writeText(row, 0, source.teamName(), textStyle);
            writeText(row, 1, source.milestoneTitle(), textStyle);
            row.createCell(2).setCellValue(source.version());
            writeText(row, 3, source.requirementLabel(), textStyle);
            writeText(row, 4, source.type().name(), textStyle);
            writeText(row, 5, source.fileName(), textStyle);
            if (source.fileSize() != null) {
                row.createCell(6).setCellValue(source.fileSize());
            }
            writeText(row, 7, source.value(), textStyle);
        }
    }

    private static void writeHeader(Sheet sheet, String[] headers) {
        Row header = sheet.createRow(0);
        for (int i = 0; i < headers.length; i++) {
            header.createCell(i).setCellValue(headers[i]);
        }
    }

    private static String members(List<SectionArtifactMember> members) {
        return members.stream()
                .map(SubmissionExportSheetWriter::person)
                .collect(joining(", "));
    }

    // 학번과 이름을 함께 적는다. 탈퇴해 이름이 없으면 "(탈퇴한 사용자)"로 대신한다.
    private static String person(SectionArtifactMember member) {
        if (member == null) {
            return "";
        }
        return member.studentNumber() + " " + member.displayName();
    }

    private static String stageLabel(MilestoneType type, String title) {
        String label = switch (type) {
            case PRESENTATION -> "발표 자료";
            case FINAL_REPORT -> "최종 보고서";
            default -> type.name();
        };
        return title == null || title.isBlank() || title.equals(label) ? label : label + " - " + title;
    }

    // 마감 시각이 없거나 제출 이력이 없어 지각 여부를 판단할 수 없으면 빈 값으로 둔다.
    private static String lateMark(Boolean late) {
        if (late == null) {
            return "";
        }
        return late ? "예" : "아니오";
    }

    private static String format(LocalDateTime time) {
        return time == null ? "" : time.format(TIME_FORMATTER);
    }

    private static void writeNumber(Row row, int column, Integer value) {
        if (value != null) {
            row.createCell(column).setCellValue(value);
        }
    }

    static void writeText(Row row, int column, String value, CellStyle textStyle) {
        Cell cell = row.createCell(column);
        String text = value == null ? "" : truncate(value);
        cell.setCellValue(text);
        if (!text.isEmpty() && FORMULA_STARTERS.indexOf(text.charAt(0)) >= 0) {
            cell.setCellStyle(textStyle);
        }
    }

    private static String truncate(String value) {
        if (value.length() <= MAX_CELL_LENGTH) {
            return value;
        }
        int end = MAX_CELL_LENGTH - TRUNCATED_SUFFIX.length();
        // 이모지처럼 두 글자가 한 쌍인 문자가 경계에 걸리면 반쪽만 남아 엑셀에서 깨지므로 한 칸 앞에서 끊는다.
        if (Character.isHighSurrogate(value.charAt(end - 1))) {
            end--;
        }
        return value.substring(0, end) + TRUNCATED_SUFFIX;
    }
}
