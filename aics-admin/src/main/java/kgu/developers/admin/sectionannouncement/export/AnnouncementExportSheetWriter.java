package kgu.developers.admin.sectionannouncement.export;

import static java.util.stream.Collectors.joining;

import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;

import org.apache.poi.ss.usermodel.Cell;
import org.apache.poi.ss.usermodel.CellStyle;
import org.apache.poi.ss.usermodel.Row;
import org.apache.poi.ss.usermodel.Sheet;
import org.apache.poi.ss.usermodel.Workbook;

import kgu.developers.domain.sectionannouncement.application.query.AnnouncementExportData;

// 공지 내보내기 시트를 통합문서에 쓴다. DB 조회와 분리해 두어 통합문서를 만드는 동안 커넥션을 붙잡지 않는다.
public final class AnnouncementExportSheetWriter {
    public static final String ANNOUNCEMENT_SHEET = "공지";

    static final String[] HEADERS = {
            "게시 시각", "상태", "제목", "내용", "첨부 파일", "작성 시각", "마지막 수정 시각"};

    private static final DateTimeFormatter TIME_FORMATTER = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm");
    // 제목·내용·파일명이 수식으로 읽힐 수 있는 문자로 시작하면 문자열로 고정한다.
    private static final String FORMULA_STARTERS = "=+-@\t\r";
    // 엑셀 셀 한 칸의 글자 수 상한. 넘는 본문은 버리지 않고 "내용(이어서)" 열에 나눠 적는다.
    private static final int MAX_CELL_LENGTH = 32_767;
    static final String CONTINUED_HEADER = "내용(이어서)";

    private AnnouncementExportSheetWriter() {
    }

    public static void write(Workbook workbook, AnnouncementExportData data) {
        CellStyle textStyle = workbook.createCellStyle();
        textStyle.setQuotePrefixed(true);

        Sheet sheet = workbook.createSheet(ANNOUNCEMENT_SHEET);
        Row header = sheet.createRow(0);
        for (int i = 0; i < HEADERS.length; i++) {
            header.createCell(i).setCellValue(HEADERS[i]);
        }
        // SXSSF는 앞 행을 다시 고칠 수 없어, 가장 많이 나눠지는 본문을 기준으로 헤더를 먼저 만든다.
        int contentParts = data.announcements().stream()
                .mapToInt(source -> split(source.content()).size()).max().orElse(1);
        for (int i = 1; i < contentParts; i++) {
            header.createCell(HEADERS.length + i - 1).setCellValue(CONTINUED_HEADER);
        }
        int rowNumber = 1;
        for (AnnouncementExportData.AnnouncementRow source : data.announcements()) {
            Row row = sheet.createRow(rowNumber++);
            writeText(row, 0, format(source.publishedAt()), textStyle);
            writeText(row, 1, source.scheduled() ? "게시 예정" : "게시됨", textStyle);
            writeText(row, 2, source.title(), textStyle);
            List<String> content = split(source.content());
            writeText(row, 3, content.get(0), textStyle);
            writeText(row, 4, source.attachments().stream()
                    .map(AnnouncementExportData.AttachmentRow::fileName)
                    .collect(joining(", ")), textStyle);
            writeText(row, 5, format(source.createdAt()), textStyle);
            writeText(row, 6, format(source.updatedAt()), textStyle);
            for (int i = 1; i < content.size(); i++) {
                writeText(row, HEADERS.length + i - 1, content.get(i), textStyle);
            }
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
