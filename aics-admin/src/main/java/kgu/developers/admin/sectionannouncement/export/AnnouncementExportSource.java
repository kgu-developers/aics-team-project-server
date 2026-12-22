package kgu.developers.admin.sectionannouncement.export;

import java.time.Clock;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

import org.apache.poi.ss.usermodel.Workbook;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Component;

import kgu.developers.admin.submission.application.ZipEntryNames;
import kgu.developers.domain.section.application.query.SectionQueryService;
import kgu.developers.domain.sectionannouncement.application.query.AnnouncementExportData;
import kgu.developers.domain.sectionannouncement.application.query.AnnouncementExportQueryService;
import lombok.RequiredArgsConstructor;

// 분반 내보내기의 "공지" 항목: 소유권 확인 후 조회하고, 시트를 쓰고, ZIP에 넣을 첨부 파일 목록을 만든다.
@Component
@RequiredArgsConstructor
public class AnnouncementExportSource {
    private static final int MAX_TITLE_LENGTH_IN_FOLDER_NAME = 60;
    private static final String ROOT = "공지";

    private final SectionQueryService sectionQueryService;
    private final AnnouncementExportQueryService announcementExportQueryService;
    private final Clock serviceClock;

    public AnnouncementExportData collect(Long sectionId, String professorId) {
        if (!sectionQueryService.isActiveSectionOwnedByProfessor(sectionId, professorId)) {
            throw new AccessDeniedException("담당 분반의 공지만 내보낼 수 있습니다.");
        }
        return announcementExportQueryService.getAnnouncementExport(sectionId, LocalDateTime.now(serviceClock));
    }

    public void writeSheets(Workbook workbook, AnnouncementExportData data) {
        AnnouncementExportSheetWriter.write(workbook, data);
    }

    // "공지/게시일_제목/파일명" 형태의 ZIP 안 경로(앞에 붙는 최상위 폴더는 호출하는 쪽이 정한다).
    // 게시일과 제목이 같은 공지, 한 공지 안의 같은 파일명이 서로 덮어쓰지 않도록 중복을 피한다.
    public List<ExportFileEntry> fileEntries(AnnouncementExportData data) {
        Set<String> usedFolders = new HashSet<>();
        List<ExportFileEntry> entries = new ArrayList<>();
        for (AnnouncementExportData.AnnouncementRow announcement : data.announcements()) {
            if (announcement.attachments().isEmpty()) {
                continue;
            }
            String folder = ZipEntryNames.uniqueName(usedFolders,
                    ZipEntryNames.sanitizeFolderName(folderStem(announcement)));
            Set<String> usedNames = new HashSet<>();
            for (AnnouncementExportData.AttachmentRow file : announcement.attachments()) {
                String name = ZipEntryNames.uniqueName(usedNames, ZipEntryNames.sanitizeFileName(file.fileName()));
                entries.add(new ExportFileEntry(ROOT + "/" + folder + "/" + name, file.storageKey(), file.size()));
            }
        }
        return entries;
    }

    private static String folderStem(AnnouncementExportData.AnnouncementRow announcement) {
        String day = announcement.publishedAt().format(DateTimeFormatter.ofPattern("yyyy-MM-dd"));
        String title = announcement.title() == null ? "" : announcement.title().strip();
        if (title.length() > MAX_TITLE_LENGTH_IN_FOLDER_NAME) {
            int end = MAX_TITLE_LENGTH_IN_FOLDER_NAME;
            // 이모지처럼 두 글자가 한 쌍인 문자가 경계에 걸리면 반쪽이 ZIP 경로에 들어가 압축이 실패하므로 한 칸 앞에서 끊는다.
            if (Character.isHighSurrogate(title.charAt(end - 1))) {
                end--;
            }
            title = title.substring(0, end);
        }
        return day + "_" + title;
    }

    public record ExportFileEntry(String path, String storageKey, long size) {
    }
}
