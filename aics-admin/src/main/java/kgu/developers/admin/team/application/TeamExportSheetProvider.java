package kgu.developers.admin.team.application;

import kgu.developers.admin.export.application.ExportSheetProvider;
import kgu.developers.domain.team.application.query.TeamExportQueryService;
import lombok.RequiredArgsConstructor;
import org.apache.poi.ss.usermodel.Workbook;
import org.springframework.stereotype.Component;

@Component
@RequiredArgsConstructor
public class TeamExportSheetProvider implements ExportSheetProvider {
    private final TeamExportQueryService teamExportQueryService;

    @Override
    public String key() {
        return "team";
    }

    @Override
    public void write(Workbook workbook, Long sectionId) {
        TeamExportSheetWriter.write(workbook, teamExportQueryService.getBySectionId(sectionId));
    }
}
