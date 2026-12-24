package kgu.developers.admin.export.application;

import java.time.LocalDateTime;

import org.apache.poi.ss.SpreadsheetVersion;
import org.apache.poi.ss.usermodel.Cell;
import org.apache.poi.ss.usermodel.CellStyle;
import org.apache.poi.ss.usermodel.Row;
import org.apache.poi.ss.usermodel.Sheet;
import org.apache.poi.ss.usermodel.Workbook;

// SXSSF에서 이미 디스크로 내려간 행에 다시 접근하지 않고 한 행씩 기록한다.
final class ExportTable {
    private static final int MAX_TEXT = SpreadsheetVersion.EXCEL2007.getMaxTextLength();
    private final Sheet sheet;
    private final CellStyle quoted;
    private final int columns;
    private int nextRow = 1;

    ExportTable(Workbook workbook, String name, String... headers) {
        sheet = workbook.createSheet(name);
        quoted = workbook.createCellStyle();
        quoted.setQuotePrefixed(true);
        columns = headers.length;
        Row header = sheet.createRow(0);
        for (int i = 0; i < columns; i++) {
            header.createCell(i).setCellValue(headers[i]);
            sheet.setColumnWidth(i, 22 * 256);
        }
        header.createCell(columns).setCellValue("분할번호");
        sheet.setColumnWidth(columns, 12 * 256);
        sheet.createFreezePane(0, 1);
    }

    void row(Object... values) {
        if (values.length != columns) {
            throw new IllegalArgumentException(sheet.getSheetName() + " 시트의 헤더와 데이터 열 수가 다릅니다.");
        }
        int[] offsets = new int[columns];
        int part = 1;
        boolean remaining;
        do {
            Row row = sheet.createRow(nextRow++);
            remaining = false;
            for (int i = 0; i < columns; i++) {
                Cell cell = row.createCell(i);
                Object value = values[i];
                // 긴 본문은 이어 쓰고, 식별자 등 짧은 열은 매 행에 반복한다.
                if (value instanceof String text && text.length() > MAX_TEXT) {
                    int end = Math.min(text.length(), offsets[i] + MAX_TEXT);
                    if (end < text.length() && Character.isHighSurrogate(text.charAt(end - 1))) {
                        end--;
                    }
                    write(cell, text.substring(offsets[i], end));
                    offsets[i] = end;
                    remaining |= end < text.length();
                } else if (part == 1 || !(value instanceof Number) || value instanceof Long) {
                    write(cell, value);
                }
            }
            row.createCell(columns).setCellValue(part++);
        } while (remaining);
    }

    private void write(Cell cell, Object value) {
        if (value == null) {
            cell.setCellValue("");
        } else if (value instanceof Number number && !(value instanceof Long)) {
            cell.setCellValue(number.doubleValue());
        } else {
            // Long 식별자와 학번은 엑셀의 유효 숫자 제한 및 선행 0 손실을 피한다.
            String text = value instanceof LocalDateTime time ? time.toString().replace('T', ' ') : value.toString();
            cell.setCellValue(text);
            if (!text.isEmpty() && "=+-@".indexOf(text.charAt(0)) >= 0) {
                cell.setCellStyle(quoted);
            }
        }
    }
}
