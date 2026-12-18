package kgu.developers.domain.sectionannouncement.application.query;

import static java.util.function.Function.identity;
import static java.util.stream.Collectors.groupingBy;
import static java.util.stream.Collectors.toMap;

import java.time.LocalDateTime;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Objects;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import kgu.developers.domain.fileobject.domain.FileObject;
import kgu.developers.domain.fileobject.domain.FileObjectRepository;
import kgu.developers.domain.sectionannouncement.application.query.AnnouncementExportData.AnnouncementRow;
import kgu.developers.domain.sectionannouncement.application.query.AnnouncementExportData.AttachmentRow;
import kgu.developers.domain.sectionannouncement.domain.SectionAnnouncement;
import kgu.developers.domain.sectionannouncement.domain.SectionAnnouncementAttachment;
import kgu.developers.domain.sectionannouncement.domain.SectionAnnouncementAttachmentRepository;
import kgu.developers.domain.sectionannouncement.domain.SectionAnnouncementRepository;
import lombok.RequiredArgsConstructor;

// 분반의 공지를 첨부 파일 정보와 함께 모은다. 교수가 쓴 것이므로 아직 게시 시각이 안 된 예약 공지도 포함한다.
@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class AnnouncementExportQueryService {
    // 저장소에는 "이 시각까지 게시된 공지" 조회만 있어, 예약 공지까지 받으려고 충분히 먼 미래를 넘긴다.
    private static final LocalDateTime INCLUDE_SCHEDULED = LocalDateTime.of(9999, 12, 31, 0, 0);

    private final SectionAnnouncementRepository announcementRepository;
    private final SectionAnnouncementAttachmentRepository attachmentRepository;
    private final FileObjectRepository fileObjectRepository;

    // now는 "게시 예정" 여부를 가르는 기준 시각이다. 호출하는 쪽이 서비스 시계로 넘긴다.
    public AnnouncementExportData getAnnouncementExport(Long sectionId, LocalDateTime now) {
        List<SectionAnnouncement> announcements = announcementRepository
                .findAllPublishedBySectionId(sectionId, INCLUDE_SCHEDULED)
                .stream()
                .sorted(Comparator.comparing(SectionAnnouncement::getPublishedAt)
                        .thenComparing(SectionAnnouncement::getId))
                .toList();
        if (announcements.isEmpty()) {
            return AnnouncementExportData.EMPTY;
        }
        Map<Long, List<SectionAnnouncementAttachment>> attachments = attachmentRepository
                .findAllByAnnouncementIdIn(announcements.stream().map(SectionAnnouncement::getId).toList())
                .stream()
                .sorted(Comparator.comparing(SectionAnnouncementAttachment::getId))
                .collect(groupingBy(SectionAnnouncementAttachment::getAnnouncementId));
        Map<Long, FileObject> files = filesById(attachments);

        return new AnnouncementExportData(announcements.stream()
                .map(announcement -> new AnnouncementRow(
                        announcement.getTitle(),
                        announcement.getContent(),
                        announcement.getPublishedAt(),
                        !announcement.isPublishedBy(now),
                        announcement.getCreatedAt(),
                        announcement.getUpdatedAt(),
                        attachments.getOrDefault(announcement.getId(), List.of()).stream()
                                .map(attachment -> files.get(attachment.getFileId()))
                                .filter(Objects::nonNull)
                                .map(file -> new AttachmentRow(
                                        file.getFileName(), file.getStorageKey(), file.getSize()))
                                .toList()))
                .toList());
    }

    // 삭제된 파일은 빠진다.
    private Map<Long, FileObject> filesById(Map<Long, List<SectionAnnouncementAttachment>> attachments) {
        List<Long> fileIds = attachments.values().stream()
                .flatMap(List::stream)
                .map(SectionAnnouncementAttachment::getFileId)
                .distinct()
                .toList();
        if (fileIds.isEmpty()) {
            return Map.of();
        }
        return fileObjectRepository.findAllByIdAndDeletedAtIsNull(fileIds).stream()
                .collect(toMap(FileObject::getId, identity(), (first, ignored) -> first));
    }
}
