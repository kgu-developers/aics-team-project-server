package kgu.developers.admin.export.application;

import org.apache.poi.ss.SpreadsheetVersion;
import org.apache.poi.ss.usermodel.Cell;
import org.apache.poi.ss.usermodel.CellStyle;
import org.apache.poi.ss.usermodel.Row;
import org.apache.poi.ss.usermodel.Sheet;

public final class ExportRows {
    private static final int MAX_TEXT = SpreadsheetVersion.EXCEL2007.getMaxTextLength();
    private ExportRows() { }

    // 식별자는 반복하고 값은 이어 쓰므로 분할번호 순서대로 합치면 원문을 복원할 수 있다.
    public static void write(Sheet sheet, CellStyle style, String[] identity, String... values) {
        int[] offsets = new int[values.length];
        int part = 1;
        boolean remaining;
        do {
            Row row = sheet.createRow(sheet.getLastRowNum() + 1);
            for (int i = 0; i < identity.length; i++) cell(row, i, identity[i], style);
            cell(row, identity.length, Integer.toString(part++), style);
            remaining = false;
            for (int i = 0; i < values.length; i++) {
                String value = values[i] == null ? "" : values[i];
                int end = Math.min(offsets[i] + MAX_TEXT, value.length());
                if (end < value.length() && Character.isHighSurrogate(value.charAt(end - 1))
                        && Character.isLowSurrogate(value.charAt(end))) end--;
                cell(row, identity.length + 1 + i, value.substring(offsets[i], end), style);
                offsets[i] = end;
                remaining |= end < value.length();
            }
        } while (remaining);
    }

    private static void cell(Row row, int column, String value, CellStyle style) {
        Cell cell = row.createCell(column);
        cell.setCellValue(value == null ? "" : value);
        if (value != null && !value.isEmpty() && "=+-@".indexOf(value.charAt(0)) >= 0) {
            cell.setCellStyle(style);
        }
    }
}
