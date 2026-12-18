package kgu.developers.admin.preSurveyResponse.application;
import kgu.developers.admin.export.application.ExportSheetProvider;
import kgu.developers.domain.preSurveyResponse.application.query.PreSurveyResponseQueryService;
import lombok.RequiredArgsConstructor;
import org.apache.poi.ss.usermodel.Workbook;
import org.springframework.stereotype.Component;
@Component
@RequiredArgsConstructor
public class PreSurveyResponseExportSheetProvider implements ExportSheetProvider {
 private final PreSurveyResponseQueryService query;
 public String key(){return "presurvey";}
 public void write(Workbook workbook,Long sectionId){PreSurveyResponseExcelWriter.write(workbook,query.getSectionResponseRows(sectionId));}
}
