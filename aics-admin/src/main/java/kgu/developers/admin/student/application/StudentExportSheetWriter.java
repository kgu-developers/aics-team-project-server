package kgu.developers.admin.student.application;

import java.util.List;
import kgu.developers.admin.export.application.ExportRows;
import kgu.developers.domain.enrollment.application.query.StudentExportData;
import org.apache.poi.ss.usermodel.CellStyle;
import org.apache.poi.ss.usermodel.Row;
import org.apache.poi.ss.usermodel.Sheet;
import org.apache.poi.ss.usermodel.Workbook;

public final class StudentExportSheetWriter {
    private static final String[] HEADERS = {"분반 ID", "수강 ID", "분할번호", "학번", "이름", "이메일", "전화번호", "전공", "학년",
        "수강 역할", "수강 상태", "등록 시각"};

    private StudentExportSheetWriter() { }

    public static void write(Workbook workbook, List<StudentExportData> data) {
        CellStyle quoteStyle = workbook.createCellStyle();
        quoteStyle.setQuotePrefixed(true);
        Sheet sheet = workbook.createSheet("학생명단");
        Row header = sheet.createRow(0);
        for (int i = 0; i < HEADERS.length; i++) header.createCell(i).setCellValue(HEADERS[i]);
        sheet.createFreezePane(0, 1);
        for (StudentExportData student : data) {
            ExportRows.write(sheet, quoteStyle, new String[]{text(student.sectionId()), text(student.enrollmentId())},
                student.studentNumber(), student.name(), student.email(), student.phone(), student.major(), student.grade(),
                text(student.role()), text(student.status()), text(student.createdAt()));
        }
    }

    private static String text(Object value) {
        return value == null ? "" : value.toString();
    }
}
