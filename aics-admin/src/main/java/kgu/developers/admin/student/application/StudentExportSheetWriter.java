package kgu.developers.admin.student.application;
import java.util.List;
import kgu.developers.admin.export.application.ExportRows;
import kgu.developers.domain.enrollment.application.query.StudentExportData;
import org.apache.poi.ss.usermodel.*;
public final class StudentExportSheetWriter {
 private StudentExportSheetWriter(){}
 public static void write(Workbook workbook,List<StudentExportData> data){
  var quote=workbook.createCellStyle();quote.setQuotePrefixed(true);
  Sheet sheet=workbook.createSheet("학생명단");
  String[] headers={"분반 ID","수강 ID","분할번호","학번","이름","이메일","전화번호","전공","수강 역할","수강 상태","등록 시각"};
  Row header=sheet.createRow(0);for(int i=0;i<headers.length;i++)header.createCell(i).setCellValue(headers[i]);
  sheet.createFreezePane(0,1);
  for(var row:data) ExportRows.write(sheet,quote,new String[]{text(row.sectionId()),text(row.enrollmentId())},
      row.studentNumber(),row.name(),row.email(),row.phone(),row.major(),text(row.role()),text(row.status()),text(row.createdAt()));
 }
 private static String text(Object value){return value==null?"":value.toString();}
}
