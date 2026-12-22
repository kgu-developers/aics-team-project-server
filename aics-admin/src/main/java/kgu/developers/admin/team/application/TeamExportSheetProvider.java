package kgu.developers.admin.team.application;

import kgu.developers.admin.export.application.ExportSheetProvider;
import kgu.developers.domain.team.application.query.TeamExportQueryService;
import lombok.RequiredArgsConstructor;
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
    public PreparedSheet prepareSheet(Long sectionId) {
        var teams = teamExportQueryService.getBySectionId(sectionId);
        return workbook -> TeamExportSheetWriter.write(workbook, teams);
    }
}
