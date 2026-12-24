package kgu.developers.admin.submission.export;

import java.io.InputStream;
import java.util.List;
import java.util.zip.ZipEntry;

import org.springframework.stereotype.Component;

import kgu.developers.admin.export.application.ExportSheetProvider;
import kgu.developers.domain.fileobject.domain.FileStorage;
import kgu.developers.domain.submission.application.query.SubmissionExportQueryService;
import lombok.RequiredArgsConstructor;

// 분반 통합 내보내기 틀에 "제출물"을 끼운다. 키는 include=submission.
// 시트는 제출 현황, 파일은 ZIP의 제출원본/팀명/단계/파일명 아래에 넣는다.
@Component
@RequiredArgsConstructor
public class SubmissionExportSheetProvider implements ExportSheetProvider {
    private static final String FILE_ROOT = "제출원본/";

    private final SubmissionExportQueryService queryService;
    private final SubmissionExportSource source;
    private final FileStorage fileStorage;

    @Override
    public String key() {
        return "submission";
    }

    @Override
    public PreparedSheet prepareSheet(Long sectionId) {
        var data = queryService.getSubmissionExport(sectionId);
        return workbook -> source.writeSheets(workbook, data);
    }

    @Override
    public PreparedFiles prepareFiles(Long sectionId) {
        List<SubmissionExportSource.ExportFileEntry> entries =
                source.fileEntries(queryService.getSubmissionExport(sectionId));
        return (zip, sectionFolder) -> {
            for (SubmissionExportSource.ExportFileEntry entry : entries) {
                zip.putNextEntry(new ZipEntry(sectionFolder + FILE_ROOT + entry.path()));
                try (InputStream in = fileStorage.download(entry.storageKey())) {
                    in.transferTo(zip);
                }
                zip.closeEntry();
            }
        };
    }
}
