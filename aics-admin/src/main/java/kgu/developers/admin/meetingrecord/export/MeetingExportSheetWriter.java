package kgu.developers.admin.meetingrecord.export;

import static java.util.stream.Collectors.joining;

import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.List;

import org.apache.poi.ss.usermodel.Cell;
import org.apache.poi.ss.usermodel.CellStyle;
import org.apache.poi.ss.usermodel.Row;
import org.apache.poi.ss.usermodel.Sheet;
import org.apache.poi.ss.usermodel.Workbook;

import kgu.developers.domain.meetingrecord.application.query.MeetingExportData;
import kgu.developers.domain.meetingrecord.domain.MeetingPhase;
import kgu.developers.domain.submission.application.query.SectionArtifactMember;

// 회의록·액션플랜·수정 로그 내보내기 시트를 통합문서에 쓴다. DB 조회와 분리해 두어
// 통합문서를 만드는 동안 트랜잭션과 커넥션을 붙잡지 않는다(SectionArtifactExcelWriter와 같은 이유).
public final class MeetingExportSheetWriter {
    public static final String RECORD_SHEET = "회의록";
    public static final String ACTION_SHEET = "액션플랜";
    public static final String EDIT_LOG_SHEET = "회의록 수정 로그";

    static final String[] RECORD_HEADERS = {
            "회의록 ID", "팀", "단계", "제목", "회의 일시", "장소", "작성자", "참석자", "연결된 마일스톤",
            "수정 횟수", "본문", "작성 시각", "마지막 수정 시각"};
    static final String[] ACTION_HEADERS = {
            "회의록 ID", "팀", "회의록", "담당자", "내용", "상태", "마감 시각", "작성 시각", "마지막 수정 시각"};
    static final String[] EDIT_LOG_HEADERS = {"회의록 ID", "팀", "회의록", "수정자", "수정 사유", "수정 시각"};

    private static final DateTimeFormatter TIME_FORMATTER = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm");
    // 팀명·이름·본문은 사용자가 입력한 값이라 =HYPERLINK(...)처럼 수식으로 읽힐 수 있는 문자로 시작할 수 있다.
    // 탭·줄바꿈으로 시작하는 값도 일부 프로그램에서 수식으로 취급되므로 함께 막는다.
    private static final String FORMULA_STARTERS = "=+-@\t\r";
    // 엑셀 셀 한 칸에 넣을 수 있는 글자 수 상한은 32,767자다. 넘으면 파일이 깨지므로 잘라 쓴다.
    // 잘리지 않은 전체 본문은 ZIP의 PDF 파일에 들어간다.
    static final int MAX_CELL_LENGTH = 32_767;
    private static final String TRUNCATED_SUFFIX = "…(잘림, 전체는 PDF 파일 참고)";

    private MeetingExportSheetWriter() {
    }

    public static void write(Workbook workbook, MeetingExportData data) {
        CellStyle textStyle = workbook.createCellStyle();
        textStyle.setQuotePrefixed(true);

        writeRecordSheet(workbook.createSheet(RECORD_SHEET), data.records(), textStyle);
        writeActionSheet(workbook.createSheet(ACTION_SHEET), data.actions(), textStyle);
        writeEditLogSheet(workbook.createSheet(EDIT_LOG_SHEET), data.editLogs(), textStyle);
    }

    private static void writeRecordSheet(
            Sheet sheet,
            List<MeetingExportData.RecordRow> rows,
            CellStyle textStyle
    ) {
        writeHeader(sheet, RECORD_HEADERS);
        int rowNumber = 1;
        for (MeetingExportData.RecordRow source : rows) {
            Row row = sheet.createRow(rowNumber++);
            row.createCell(0).setCellValue(source.recordId());
            writeText(row, 1, source.teamName(), textStyle);
            writeText(row, 2, phaseLabel(source.phase()), textStyle);
            writeText(row, 3, source.title(), textStyle);
            writeText(row, 4, format(source.meetingAt()), textStyle);
            writeText(row, 5, source.location(), textStyle);
            writeText(row, 6, person(source.author()), textStyle);
            writeText(row, 7, people(source.participants()), textStyle);
            writeText(row, 8, String.join(", ", source.milestoneTitles()), textStyle);
            row.createCell(9).setCellValue(source.editCount());
            writeText(row, 10, source.content(), textStyle);
            writeText(row, 11, format(source.createdAt()), textStyle);
            writeText(row, 12, format(source.updatedAt()), textStyle);
        }
    }

    private static void writeActionSheet(
            Sheet sheet,
            List<MeetingExportData.ActionRow> rows,
            CellStyle textStyle
    ) {
        writeHeader(sheet, ACTION_HEADERS);
        int rowNumber = 1;
        for (MeetingExportData.ActionRow source : rows) {
            Row row = sheet.createRow(rowNumber++);
            row.createCell(0).setCellValue(source.recordId());
            writeText(row, 1, source.teamName(), textStyle);
            writeText(row, 2, source.meetingTitle(), textStyle);
            writeText(row, 3, person(source.assignee()), textStyle);
            writeText(row, 4, source.content(), textStyle);
            writeText(row, 5, source.status() == null ? "" : source.status().name(), textStyle);
            writeText(row, 6, format(source.dueAt()), textStyle);
            writeText(row, 7, format(source.createdAt()), textStyle);
            writeText(row, 8, format(source.updatedAt()), textStyle);
        }
    }

    private static void writeEditLogSheet(
            Sheet sheet,
            List<MeetingExportData.EditLogRow> rows,
            CellStyle textStyle
    ) {
        writeHeader(sheet, EDIT_LOG_HEADERS);
        int rowNumber = 1;
        for (MeetingExportData.EditLogRow source : rows) {
            Row row = sheet.createRow(rowNumber++);
            row.createCell(0).setCellValue(source.recordId());
            writeText(row, 1, source.teamName(), textStyle);
            writeText(row, 2, source.meetingTitle(), textStyle);
            writeText(row, 3, person(source.editor()), textStyle);
            writeText(row, 4, source.reason(), textStyle);
            writeText(row, 5, format(source.createdAt()), textStyle);
        }
    }

    private static void writeHeader(Sheet sheet, String[] headers) {
        Row header = sheet.createRow(0);
        for (int i = 0; i < headers.length; i++) {
            header.createCell(i).setCellValue(headers[i]);
        }
    }

    private static String people(List<SectionArtifactMember> members) {
        return members.stream().map(MeetingExportSheetWriter::person).collect(joining(", "));
    }

    // 학번과 이름을 함께 적는다. 탈퇴해 이름이 없으면 "(탈퇴한 사용자)"로 대신한다.
    static String person(SectionArtifactMember member) {
        if (member == null) {
            return "";
        }
        return member.studentNumber() + " " + member.displayName();
    }

    static String phaseLabel(MeetingPhase phase) {
        if (phase == null) {
            return "";
        }
        return switch (phase) {
            case PROPOSAL -> "제안서";
            case MID_CHECK -> "중간점검";
            case FINAL -> "최종";
        };
    }

    static String format(LocalDateTime time) {
        return time == null ? "" : time.format(TIME_FORMATTER);
    }

    private static void writeText(Row row, int column, String value, CellStyle textStyle) {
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
