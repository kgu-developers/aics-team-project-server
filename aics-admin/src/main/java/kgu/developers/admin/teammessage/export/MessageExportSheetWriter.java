package kgu.developers.admin.teammessage.export;

import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;

import org.apache.poi.ss.usermodel.Cell;
import org.apache.poi.ss.usermodel.CellStyle;
import org.apache.poi.ss.usermodel.Row;
import org.apache.poi.ss.usermodel.Sheet;
import org.apache.poi.ss.usermodel.Workbook;

import kgu.developers.domain.submission.application.query.SectionArtifactMember;
import kgu.developers.domain.teammessage.application.query.MessageExportData;
import kgu.developers.domain.teammessage.domain.TeamMessageRelatedType;

// 쪽지 내보내기 시트를 통합문서에 쓴다. DB 조회와 분리해 두어 통합문서를 만드는 동안 커넥션을 붙잡지 않는다.
public final class MessageExportSheetWriter {
    public static final String MESSAGE_SHEET = "쪽지";
    public static final String BROADCAST_SHEET = "일괄 발송";

    static final String[] MESSAGE_HEADERS = {
            "팀", "보낸 시각", "보낸 사람", "구분", "관련 항목", "내용", "중요 표시", "일괄 발송"};
    static final String[] BROADCAST_HEADERS = {"보낸 시각", "보낸 사람", "내용", "받은 팀 수", "받은 팀"};

    private static final DateTimeFormatter TIME_FORMATTER = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm");
    // 쪽지 내용은 사용자가 입력한 값이라 수식으로 읽힐 수 있는 문자로 시작하면 문자열로 고정한다.
    private static final String FORMULA_STARTERS = "=+-@\t\r";
    // 엑셀 셀 한 칸의 글자 수 상한(32,767자)을 넘으면 파일이 깨지므로 잘라 쓴다.
    private static final int MAX_CELL_LENGTH = 32_767;
    private static final String TRUNCATED_SUFFIX = "…(잘림)";

    private MessageExportSheetWriter() {
    }

    public static void write(Workbook workbook, MessageExportData data) {
        CellStyle textStyle = workbook.createCellStyle();
        textStyle.setQuotePrefixed(true);

        Sheet messages = workbook.createSheet(MESSAGE_SHEET);
        writeHeader(messages, MESSAGE_HEADERS);
        int rowNumber = 1;
        for (MessageExportData.MessageRow source : data.messages()) {
            Row row = messages.createRow(rowNumber++);
            writeText(row, 0, source.teamName(), textStyle);
            writeText(row, 1, format(source.sentAt()), textStyle);
            writeText(row, 2, person(source.sender()), textStyle);
            writeText(row, 3, source.fromProfessor() ? "교수" : "학생", textStyle);
            writeText(row, 4, relatedTypeLabel(source.relatedType()), textStyle);
            writeText(row, 5, source.message(), textStyle);
            writeText(row, 6, source.important() ? "O" : "", textStyle);
            writeText(row, 7, source.broadcast() ? "O" : "", textStyle);
        }

        Sheet broadcasts = workbook.createSheet(BROADCAST_SHEET);
        writeHeader(broadcasts, BROADCAST_HEADERS);
        rowNumber = 1;
        for (MessageExportData.BroadcastRow source : data.broadcasts()) {
            Row row = broadcasts.createRow(rowNumber++);
            writeText(row, 0, format(source.sentAt()), textStyle);
            writeText(row, 1, person(source.sender()), textStyle);
            writeText(row, 2, source.message(), textStyle);
            row.createCell(3).setCellValue(source.teamNames().size());
            writeText(row, 4, String.join(", ", source.teamNames()), textStyle);
        }
    }

    private static void writeHeader(Sheet sheet, String[] headers) {
        Row header = sheet.createRow(0);
        for (int i = 0; i < headers.length; i++) {
            header.createCell(i).setCellValue(headers[i]);
        }
    }

    private static String relatedTypeLabel(TeamMessageRelatedType type) {
        if (type == null) {
            return "";
        }
        return switch (type) {
            case PROPOSAL -> "제안서";
            case MEETING -> "회의";
            case MID_REPORT -> "중간 보고서";
            case FINAL_SUBMISSION -> "최종 제출";
            case REVIEW -> "검토";
            case QUESTION -> "질문";
            case GENERAL -> "일반";
        };
    }

    // 학번과 이름을 함께 적는다. 탈퇴해 이름이 없으면 "(탈퇴한 사용자)"로 대신한다.
    private static String person(SectionArtifactMember member) {
        return member == null ? "" : member.studentNumber() + " " + member.displayName();
    }

    private static String format(LocalDateTime time) {
        return time == null ? "" : time.format(TIME_FORMATTER);
    }

    private static void writeText(Row row, int column, String value, CellStyle textStyle) {
        Cell cell = row.createCell(column);
        String text = value == null ? "" : value;
        if (text.length() > MAX_CELL_LENGTH) {
            text = text.substring(0, MAX_CELL_LENGTH - TRUNCATED_SUFFIX.length()) + TRUNCATED_SUFFIX;
        }
        cell.setCellValue(text);
        if (!text.isEmpty() && FORMULA_STARTERS.indexOf(text.charAt(0)) >= 0) {
            cell.setCellStyle(textStyle);
        }
    }
}
