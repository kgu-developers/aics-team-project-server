package kgu.developers.admin.student.application;
import kgu.developers.admin.export.application.ExportSheetProvider;
import kgu.developers.domain.enrollment.application.query.StudentExportQueryService;
import lombok.RequiredArgsConstructor;
import org.apache.poi.ss.usermodel.Workbook;
import org.springframework.stereotype.Component;
@Component
@RequiredArgsConstructor
public class StudentExportSheetProvider implements ExportSheetProvider {
 private final StudentExportQueryService query;
 public String key(){return "students";}
 public void write(Workbook workbook,Long sectionId){StudentExportSheetWriter.write(workbook,query.getBySectionId(sectionId));}
}
