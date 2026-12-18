package kgu.developers.admin.preSurveyResponse.application;

import org.apache.poi.ss.usermodel.Workbook;
import org.springframework.stereotype.Component;

import kgu.developers.admin.export.application.ExportSheetProvider;
import kgu.developers.domain.preSurveyResponse.application.query.PreSurveyResponseQueryService;
import lombok.RequiredArgsConstructor;

@Component
@RequiredArgsConstructor
public class PreSurveyResponseExportSheetProvider implements ExportSheetProvider {

    private final PreSurveyResponseQueryService preSurveyResponseQueryService;

    @Override
    public String key() {
        return "presurvey";
    }

    @Override
    public void write(Workbook workbook, Long sectionId) {
        PreSurveyResponseExcelWriter.write(workbook, preSurveyResponseQueryService.getSectionResponseRows(sectionId));
    }
}
