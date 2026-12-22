package kgu.developers.admin.teammessage.export;

import org.springframework.stereotype.Component;

import kgu.developers.admin.export.application.ExportSheetProvider;
import kgu.developers.domain.teammessage.application.query.MessageExportQueryService;
import lombok.RequiredArgsConstructor;

// 분반 통합 내보내기 틀에 "쪽지"를 끼운다. 키는 include=message. 쪽지에는 첨부 파일이 없어 시트만 있다.
@Component
@RequiredArgsConstructor
public class MessageExportSheetProvider implements ExportSheetProvider {
    private final MessageExportQueryService queryService;
    private final MessageExportSource source;

    @Override
    public String key() {
        return "message";
    }

    @Override
    public PreparedSheet prepareSheet(Long sectionId) {
        var data = queryService.getMessageExport(sectionId);
        return workbook -> source.writeSheets(workbook, data);
    }
}
