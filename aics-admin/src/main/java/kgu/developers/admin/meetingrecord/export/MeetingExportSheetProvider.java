package kgu.developers.admin.meetingrecord.export;

import java.util.List;
import java.util.zip.ZipEntry;

import org.springframework.stereotype.Component;

import kgu.developers.admin.export.application.ExportSheetProvider;
import kgu.developers.domain.meetingrecord.application.query.MeetingExportQueryService;
import lombok.RequiredArgsConstructor;

// 분반 통합 내보내기 틀에 "회의록"을 끼운다. 키는 include=meeting.
// 시트는 회의록·액션플랜, PDF는 ZIP의 회의록/팀명/회의일시_제목.pdf로 넣는다.
// PDF는 조회해 둔 데이터로만 만들어 ZIP에 쓸 때 DB를 다시 보지 않는다.
@Component
@RequiredArgsConstructor
public class MeetingExportSheetProvider implements ExportSheetProvider {
    private static final String FILE_ROOT = "회의록/";

    private final MeetingExportQueryService queryService;
    private final MeetingExportSource source;

    @Override
    public String key() {
        return "meeting";
    }

    @Override
    public PreparedSheet prepareSheet(Long sectionId) {
        var data = queryService.getMeetingExport(sectionId);
        return workbook -> source.writeSheets(workbook, data);
    }

    @Override
    public PreparedFiles prepareFiles(Long sectionId) {
        List<MeetingExportSource.ExportDocument> documents =
                source.documents(queryService.getMeetingExport(sectionId));
        return (zip, sectionFolder) -> {
            for (MeetingExportSource.ExportDocument document : documents) {
                zip.putNextEntry(new ZipEntry(sectionFolder + FILE_ROOT + document.path()));
                zip.write(source.renderPdf(document));
                zip.closeEntry();
            }
        };
    }
}
