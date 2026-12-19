package kgu.developers.admin.topiccandidate.application;

import kgu.developers.admin.export.application.ExportSheetProvider;
import kgu.developers.domain.topicCandidate.application.query.TopicExportQueryService;
import lombok.RequiredArgsConstructor;
import org.apache.poi.ss.usermodel.Workbook;
import org.springframework.stereotype.Component;

@Component
@RequiredArgsConstructor
public class TopicExportSheetProvider implements ExportSheetProvider {
    private final TopicExportQueryService queryService;

    @Override
    public String key() {
        return "topic";
    }

    @Override
    public void write(Workbook workbook, Long sectionId) {
        TopicExportSheetWriter.write(workbook, queryService.getBySectionId(sectionId));
    }
}
