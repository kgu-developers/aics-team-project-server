package kgu.developers.admin.proposal.application;

import kgu.developers.admin.export.application.ExportSheetProvider;
import kgu.developers.domain.project.application.query.ProposalExportQueryService;
import lombok.RequiredArgsConstructor;
import org.apache.poi.ss.usermodel.Workbook;
import org.springframework.stereotype.Component;

@Component
@RequiredArgsConstructor
public class ProposalExportSheetProvider implements ExportSheetProvider {
    private final ProposalExportQueryService queryService;

    @Override
    public String key() {
        return "proposal";
    }

    @Override
    public void write(Workbook workbook, Long sectionId) {
        ProposalExportSheetWriter.write(workbook, queryService.getBySectionId(sectionId));
    }
}
