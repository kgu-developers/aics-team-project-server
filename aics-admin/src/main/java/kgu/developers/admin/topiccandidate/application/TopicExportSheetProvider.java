package kgu.developers.admin.topiccandidate.application;

import kgu.developers.admin.export.application.ExportSheetProvider;
import kgu.developers.domain.topicCandidate.application.query.TopicExportQueryService;
import lombok.RequiredArgsConstructor;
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
    public PreparedSheet prepareSheet(Long sectionId) {
        var data = queryService.getBySectionId(sectionId);
        return workbook -> TopicExportSheetWriter.write(workbook, data);
    }
}
