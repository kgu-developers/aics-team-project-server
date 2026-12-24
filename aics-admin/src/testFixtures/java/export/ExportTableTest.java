package kgu.developers.admin.export.application;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;

import org.apache.poi.ss.usermodel.CellType;
import org.apache.poi.xssf.streaming.SXSSFWorkbook;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;
import org.junit.jupiter.api.Test;

class ExportTableTest {
    @Test
    void streamsUnicodeWithoutSplittingSurrogatesOrDoubleCountingScores() throws Exception {
        String text = "한".repeat(32766) + "🚀후속 내용";
        var bytes = new ByteArrayOutputStream();
        try (var workbook = new SXSSFWorkbook(1)) {
            var table = new ExportTable(workbook, "평가", "ID", "학번", "점수", "의견", "첨부");
            table.row(Long.MAX_VALUE, "00123", 7.5, text, "=1+1");
            assertThatThrownBy(() -> table.row("누락")).isInstanceOf(IllegalArgumentException.class);
            workbook.write(bytes);
        }
        try (var workbook = new XSSFWorkbook(new ByteArrayInputStream(bytes.toByteArray()))) {
            var sheet = workbook.getSheetAt(0);
            var first = sheet.getRow(1);
            var second = sheet.getRow(2);
            assertThat(second.getCell(0).getStringCellValue()).isEqualTo(Long.toString(Long.MAX_VALUE));
            assertThat(second.getCell(1).getStringCellValue()).isEqualTo("00123");
            assertThat(first.getCell(2).getNumericCellValue()).isEqualTo(7.5);
            assertThat(second.getCell(2).getCellType()).isEqualTo(CellType.BLANK);
            assertThat(first.getCell(3).getStringCellValue() + second.getCell(3).getStringCellValue()).isEqualTo(text);
            assertThat(first.getCell(4).getCellType()).isEqualTo(CellType.STRING);
            assertThat(first.getCell(4).getCellStyle().getQuotePrefixed()).isTrue();
            assertThat(second.getCell(5).getNumericCellValue()).isEqualTo(2);
        }
    }
}
