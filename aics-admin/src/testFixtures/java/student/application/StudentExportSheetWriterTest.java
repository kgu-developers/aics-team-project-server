package student.application;
import static org.assertj.core.api.Assertions.assertThat;
import java.io.*;
import java.time.LocalDateTime;
import java.util.List;
import kgu.developers.admin.student.application.StudentExportSheetWriter;
import kgu.developers.domain.enrollment.application.query.StudentExportData;
import kgu.developers.domain.enrollment.domain.*;
import org.apache.poi.ss.usermodel.*;
import org.apache.poi.xssf.streaming.SXSSFWorkbook;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;
import org.junit.jupiter.api.Test;
class StudentExportSheetWriterTest {
 @Test void roundTripsSortedStudentRowsAsStringsWithoutApostrophe() throws Exception {
  var t=LocalDateTime.of(2026,1,1,0,0);
  var data=List.of(new StudentExportData(7L,2L,"001","학생","a@x","+8210","컴공",Role.STUDENT,Status.ACTIVE,t));
  var out=new ByteArrayOutputStream();
  try(var w=new SXSSFWorkbook(100)){StudentExportSheetWriter.write(w,data);w.write(out);}
  try(var w=new XSSFWorkbook(new ByteArrayInputStream(out.toByteArray()))){
   assertThat(w.getSheetAt(0).getSheetName()).isEqualTo("학생명단");
   var row=w.getSheetAt(0).getRow(1);
   assertThat(row.getCell(3).getStringCellValue()).isEqualTo("001");
   assertThat(row.getCell(6).getStringCellValue()).isEqualTo("+8210");
   assertThat(row.getCell(3).getCellType()).isEqualTo(CellType.STRING);
   assertThat(row.getCell(3).getCellStyle().getQuotePrefixed()).isFalse();
   assertThat(w.getSheetAt(0).getRow(0).getLastCellNum()).isEqualTo((short)11);
  }
 }
 @Test void emptyRosterKeepsHeader() throws Exception {
  try(var w=new XSSFWorkbook()){StudentExportSheetWriter.write(w,List.of());assertThat(w.getSheetAt(0).getLastRowNum()).isZero();}
 }
}
