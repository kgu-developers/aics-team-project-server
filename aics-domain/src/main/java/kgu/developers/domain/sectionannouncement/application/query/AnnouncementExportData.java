package kgu.developers.domain.sectionannouncement.application.query;

import java.time.LocalDateTime;
import java.util.List;

// 분반 단위 공지 내보내기에 필요한 값을 한 번에 담는다. 시트·ZIP을 만드는 쪽은 이 값만 읽는다.
public record AnnouncementExportData(List<AnnouncementRow> announcements) {
    public static final AnnouncementExportData EMPTY = new AnnouncementExportData(List.of());

    public record AnnouncementRow(
            String title,
            String content,
            LocalDateTime publishedAt,
            boolean scheduled,
            LocalDateTime createdAt,
            LocalDateTime updatedAt,
            List<AttachmentRow> attachments
    ) {
    }

    public record AttachmentRow(String fileName, String storageKey, long size) {
    }
}
