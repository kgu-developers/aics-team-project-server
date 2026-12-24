package kgu.developers.admin.preSurveyResponse.application;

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
    public PreparedSheet prepareSheet(Long sectionId) {
        var rows = preSurveyResponseQueryService.getSectionResponseRows(sectionId);
        return workbook -> PreSurveyResponseExcelWriter.write(workbook, rows);
    }
}
