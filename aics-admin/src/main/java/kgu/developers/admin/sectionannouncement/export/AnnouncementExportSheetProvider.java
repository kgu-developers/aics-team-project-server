package kgu.developers.admin.sectionannouncement.export;

import java.io.InputStream;
import java.time.Clock;
import java.time.LocalDateTime;
import java.util.List;
import java.util.zip.ZipEntry;

import org.springframework.stereotype.Component;

import kgu.developers.admin.export.application.ExportSheetProvider;
import kgu.developers.domain.fileobject.domain.FileStorage;
import kgu.developers.domain.sectionannouncement.application.query.AnnouncementExportQueryService;
import lombok.RequiredArgsConstructor;

// 분반 통합 내보내기 틀에 "공지"를 끼운다. 키는 include=announcement.
// 시트는 공지 목록, 첨부는 ZIP의 공지/게시일_제목/파일명으로 넣는다.
@Component
@RequiredArgsConstructor
public class AnnouncementExportSheetProvider implements ExportSheetProvider {
    private final AnnouncementExportQueryService queryService;
    private final AnnouncementExportSource source;
    private final FileStorage fileStorage;
    private final Clock serviceClock;

    @Override
    public String key() {
        return "announcement";
    }

    @Override
    public PreparedSheet prepareSheet(Long sectionId) {
        var data = queryService.getAnnouncementExport(sectionId, LocalDateTime.now(serviceClock));
        return workbook -> source.writeSheets(workbook, data);
    }

    @Override
    public PreparedFiles prepareFiles(Long sectionId) {
        List<AnnouncementExportSource.ExportFileEntry> entries = source.fileEntries(
                queryService.getAnnouncementExport(sectionId, LocalDateTime.now(serviceClock)));
        return (zip, sectionFolder) -> {
            for (AnnouncementExportSource.ExportFileEntry entry : entries) {
                zip.putNextEntry(new ZipEntry(sectionFolder + entry.path()));
                try (InputStream in = fileStorage.download(entry.storageKey())) {
                    in.transferTo(zip);
                }
                zip.closeEntry();
            }
        };
    }
}
