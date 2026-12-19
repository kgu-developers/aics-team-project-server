package student.application;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.time.LocalDateTime;
import java.util.List;
import kgu.developers.admin.student.application.StudentExportSheetWriter;
import kgu.developers.domain.enrollment.application.query.StudentExportData;
import kgu.developers.domain.enrollment.domain.Role;
import kgu.developers.domain.enrollment.domain.Status;
import org.apache.poi.ss.usermodel.CellType;
import org.apache.poi.ss.usermodel.Row;
import org.apache.poi.xssf.streaming.SXSSFWorkbook;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;
import org.junit.jupiter.api.Test;

class StudentExportSheetWriterTest {

    @Test
    void roundTripsStudentRowsAsStringsWithoutApostrophe() throws Exception {
        var data = List.of(new StudentExportData(7L, 2L, "001", "학생", "a@x", "+8210", "컴공", "3",
            Role.STUDENT, Status.ACTIVE, LocalDateTime.of(2026, 1, 1, 0, 0)));
        var out = new ByteArrayOutputStream();
        try (var workbook = new SXSSFWorkbook(100)) {
            StudentExportSheetWriter.write(workbook, data);
            workbook.write(out);
        }

        try (var workbook = new XSSFWorkbook(new ByteArrayInputStream(out.toByteArray()))) {
            var sheet = workbook.getSheetAt(0);
            Row row = sheet.getRow(1);
            assertThat(sheet.getRow(0).getCell(8).getStringCellValue()).isEqualTo("학년");
            assertThat(row.getCell(8).getStringCellValue()).isEqualTo("3");
            assertThat(sheet.getSheetName()).isEqualTo("학생명단");
            assertThat(row.getCell(3).getStringCellValue()).isEqualTo("001");
            assertThat(row.getCell(6).getStringCellValue()).isEqualTo("+8210");
            assertThat(row.getCell(3).getCellType()).isEqualTo(CellType.STRING);
            assertThat(row.getCell(3).getCellStyle().getQuotePrefixed()).isFalse();
            assertThat(sheet.getRow(0).getLastCellNum()).isEqualTo((short) 12);
        }
    }

    @Test
    void missingUserKeepsEnrollmentRowWithBlankProfile() throws Exception {
        try (var workbook = new XSSFWorkbook()) {
            StudentExportSheetWriter.write(workbook, List.of(new StudentExportData(7L, 3L, "003",
                null, null, null, null, "3", Role.STUDENT, Status.WITHDRAWN, null)));

            var sheet = workbook.getSheetAt(0);
            assertThat(sheet.getLastRowNum()).isEqualTo(1);
            Row row = sheet.getRow(1);
            assertThat(row.getCell(0).getStringCellValue()).isEqualTo("7");
            assertThat(row.getCell(1).getStringCellValue()).isEqualTo("3");
            assertThat(row.getCell(3).getStringCellValue()).isEqualTo("003");
            for (int column = 4; column <= 7; column++) {
                assertThat(row.getCell(column).getStringCellValue()).isEmpty();
            }
            assertThat(row.getCell(8).getStringCellValue()).isEqualTo("3");
            assertThat(row.getCell(9).getStringCellValue()).isEqualTo("STUDENT");
            assertThat(row.getCell(10).getStringCellValue()).isEqualTo("WITHDRAWN");
        }
    }

    @Test
    void missingGradeWritesBlankCellAndPreservesFollowingColumns() throws Exception {
        try (var workbook = new XSSFWorkbook()) {
            StudentExportSheetWriter.write(workbook, List.of(new StudentExportData(7L, 2L, "001",
                "학생", "a@x", "010", "컴공", null, Role.STUDENT, Status.ACTIVE, null)));

            Row row = workbook.getSheetAt(0).getRow(1);
            assertThat(row.getCell(8).getStringCellValue()).isEmpty();
            assertThat(row.getCell(9).getStringCellValue()).isEqualTo("STUDENT");
            assertThat(row.getCell(10).getStringCellValue()).isEqualTo("ACTIVE");
        }
    }

    @Test
    void emptyRosterKeepsHeader() throws Exception {
        try (var workbook = new XSSFWorkbook()) {
            StudentExportSheetWriter.write(workbook, List.of());
            assertThat(workbook.getSheetAt(0).getLastRowNum()).isZero();
        }
    }
}
