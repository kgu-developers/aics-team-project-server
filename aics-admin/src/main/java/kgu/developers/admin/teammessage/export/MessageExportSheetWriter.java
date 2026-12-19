package kgu.developers.admin.teammessage.export;

import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;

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
            "팀", "보낸 시각", "보낸 사람", "구분", "관련 항목", "문서 ID", "문서", "내용", "중요 표시", "일괄 발송"};
    static final String[] BROADCAST_HEADERS = {"보낸 시각", "보낸 사람", "내용", "받은 팀 수", "받은 팀"};
    // 한 칸에 다 못 담는 내용의 나머지를 적는 열. 필요할 때만 맨 뒤에 붙인다.
    static final String CONTINUED_HEADER = "내용(이어서)";

    private static final DateTimeFormatter TIME_FORMATTER = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm");
    // 쪽지 내용은 사용자가 입력한 값이라 수식으로 읽힐 수 있는 문자로 시작하면 문자열로 고정한다.
    private static final String FORMULA_STARTERS = "=+-@\t\r";
    // 엑셀 셀 한 칸의 글자 수 상한. 넘는 내용은 버리지 않고 "내용(이어서)" 열에 나눠 적는다.
    private static final int MAX_CELL_LENGTH = 32_767;

    private MessageExportSheetWriter() {
    }

    public static void write(Workbook workbook, MessageExportData data) {
        CellStyle textStyle = workbook.createCellStyle();
        textStyle.setQuotePrefixed(true);

        Sheet messages = workbook.createSheet(MESSAGE_SHEET);
        writeHeader(messages, MESSAGE_HEADERS, data.messages().stream()
                .mapToInt(source -> split(source.message()).size()).max().orElse(1));
        int rowNumber = 1;
        for (MessageExportData.MessageRow source : data.messages()) {
            Row row = messages.createRow(rowNumber++);
            List<String> content = split(source.message());
            writeText(row, 0, source.teamName(), textStyle);
            writeText(row, 1, format(source.sentAt()), textStyle);
            writeText(row, 2, person(source.sender()), textStyle);
            writeText(row, 3, source.fromProfessor() ? "교수" : "학생", textStyle);
            writeText(row, 4, relatedTypeLabel(source.relatedType()), textStyle);
            if (source.documentId() != null) {
                row.createCell(5).setCellValue(source.documentId());
            }
            writeText(row, 6, source.documentTitle(), textStyle);
            writeText(row, 7, content.get(0), textStyle);
            writeText(row, 8, source.important() ? "O" : "", textStyle);
            writeText(row, 9, source.broadcast() ? "O" : "", textStyle);
            writeContinued(messages, row, MESSAGE_HEADERS.length, content, textStyle);
        }

        Sheet broadcasts = workbook.createSheet(BROADCAST_SHEET);
        writeHeader(broadcasts, BROADCAST_HEADERS, data.broadcasts().stream()
                .mapToInt(source -> split(source.message()).size()).max().orElse(1));
        rowNumber = 1;
        for (MessageExportData.BroadcastRow source : data.broadcasts()) {
            Row row = broadcasts.createRow(rowNumber++);
            List<String> content = split(source.message());
            writeText(row, 0, format(source.sentAt()), textStyle);
            writeText(row, 1, person(source.sender()), textStyle);
            writeText(row, 2, content.get(0), textStyle);
            row.createCell(3).setCellValue(source.teamNames().size());
            writeText(row, 4, String.join(", ", source.teamNames()), textStyle);
            writeContinued(broadcasts, row, BROADCAST_HEADERS.length, content, textStyle);
        }
    }

    // 첫 조각은 "내용" 칸에, 나머지는 firstColumn부터 차례로 적는다.
    private static void writeContinued(
            Sheet sheet, Row row, int firstColumn, List<String> content, CellStyle textStyle) {
        for (int i = 1; i < content.size(); i++) {
            writeText(row, firstColumn + i - 1, content.get(i), textStyle);
        }
    }

    // 상한 길이로 나눈다. 이모지처럼 두 글자가 한 쌍인 문자는 중간에서 자르지 않는다.
    private static List<String> split(String value) {
        String text = value == null ? "" : value;
        List<String> parts = new ArrayList<>();
        int start = 0;
        while (text.length() - start > MAX_CELL_LENGTH) {
            int end = start + MAX_CELL_LENGTH;
            if (Character.isHighSurrogate(text.charAt(end - 1))) {
                end--;
            }
            parts.add(text.substring(start, end));
            start = end;
        }
        parts.add(text.substring(start));
        return parts;
    }

    // contentParts는 이 시트에서 내용을 가장 많이 나눈 조각 수. SXSSF는 앞 행을 다시 고칠 수 없어 먼저 계산해 둔다.
    private static void writeHeader(Sheet sheet, String[] headers, int contentParts) {
        Row header = sheet.createRow(0);
        for (int i = 0; i < headers.length; i++) {
            header.createCell(i).setCellValue(headers[i]);
        }
        for (int i = 1; i < contentParts; i++) {
            header.createCell(headers.length + i - 1).setCellValue(CONTINUED_HEADER);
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
        cell.setCellValue(text);
        if (!text.isEmpty() && FORMULA_STARTERS.indexOf(text.charAt(0)) >= 0) {
            cell.setCellStyle(textStyle);
        }
    }
}
