package sectionannouncement.application.query;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.tuple;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.mock;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import kgu.developers.domain.fileobject.domain.FileObject;
import kgu.developers.domain.fileobject.domain.FileObjectRepository;
import kgu.developers.domain.sectionannouncement.application.query.AnnouncementExportData;
import kgu.developers.domain.sectionannouncement.application.query.AnnouncementExportData.AnnouncementRow;
import kgu.developers.domain.sectionannouncement.application.query.AnnouncementExportData.AttachmentRow;
import kgu.developers.domain.sectionannouncement.application.query.AnnouncementExportQueryService;
import kgu.developers.domain.sectionannouncement.domain.SectionAnnouncement;
import kgu.developers.domain.sectionannouncement.domain.SectionAnnouncementAttachment;
import mock.repository.FakeSectionAnnouncementAttachmentRepository;
import mock.repository.FakeSectionAnnouncementRepository;

class AnnouncementExportQueryServiceTest {

    private static final LocalDateTime NOW = LocalDateTime.of(2026, 12, 18, 12, 0);

    private FakeSectionAnnouncementRepository announcementRepository;
    private FakeSectionAnnouncementAttachmentRepository attachmentRepository;
    private AnnouncementExportQueryService queryService;
    private final List<FileObject> storedFiles = new ArrayList<>();

    @BeforeEach
    void setUp() {
        announcementRepository = new FakeSectionAnnouncementRepository();
        attachmentRepository = new FakeSectionAnnouncementAttachmentRepository();
        FileObjectRepository fileObjectRepository = mock(FileObjectRepository.class);
        given(fileObjectRepository.findAllByIdAndDeletedAtIsNull(anyList())).willAnswer(invocation -> {
            List<Long> ids = invocation.getArgument(0);
            return storedFiles.stream().filter(file -> ids.contains(file.getId())).toList();
        });
        queryService = new AnnouncementExportQueryService(
                announcementRepository, attachmentRepository, fileObjectRepository);
    }

    @Test
    @DisplayName("아주 먼 미래로 예약된 공지도 빠뜨리지 않고 다른 분반 공지는 포함하지 않는다")
    void getAnnouncementExport_IncludesFarFutureScheduledOfSectionOnly() {
        announce(1L, "먼 미래 예약", LocalDateTime.of(9999, 12, 31, 12, 0));
        announce(1L, "지난 공지", NOW.minusDays(1));
        announce(2L, "다른 분반", NOW.minusDays(1));

        List<AnnouncementRow> rows = queryService.getAnnouncementExport(1L, NOW).announcements();

        assertThat(rows).extracting(AnnouncementRow::title, AnnouncementRow::scheduled)
                .containsExactly(tuple("지난 공지", false), tuple("먼 미래 예약", true));
    }

    @Test
    @DisplayName("게시 시각 순으로 나오고, 아직 게시 전인 예약 공지도 '예정'으로 포함한다")
    void getAnnouncementExport_IncludesScheduledInPublishOrder() {
        announce(1L, "예약 공지", NOW.plusDays(3));
        announce(1L, "지난 공지", NOW.minusDays(3));
        announce(1L, "방금 공지", NOW);

        List<AnnouncementRow> rows = queryService.getAnnouncementExport(1L, NOW).announcements();

        assertThat(rows).extracting(AnnouncementRow::title, AnnouncementRow::scheduled)
                .containsExactly(tuple("지난 공지", false), tuple("방금 공지", false), tuple("예약 공지", true));
        assertThat(rows.get(0).content()).isEqualTo("지난 공지 내용");
    }

    @Test
    @DisplayName("첨부 파일은 붙인 순서로 담고, 삭제된 파일은 뺀다")
    void getAnnouncementExport_ListsAttachmentsWithoutDeletedFiles() {
        Long id = announce(1L, "첨부 공지", NOW);
        attach(id, 11L, "a.pdf");
        attachmentRepository.save(SectionAnnouncementAttachment.create(id, 99L));
        attach(id, 12L, "b.pdf");

        AnnouncementRow row = queryService.getAnnouncementExport(1L, NOW).announcements().get(0);

        assertThat(row.attachments()).containsExactly(
                new AttachmentRow("a.pdf", "key-11", 100L),
                new AttachmentRow("b.pdf", "key-12", 100L));
    }

    @Test
    @DisplayName("다른 분반의 공지와 첨부는 섞이지 않고, 공지가 없으면 빈 결과다")
    void getAnnouncementExport_ExcludesOtherSections() {
        attach(announce(2L, "외부 공지", NOW), 11L, "secret.pdf");

        assertThat(queryService.getAnnouncementExport(1L, NOW)).isEqualTo(AnnouncementExportData.EMPTY);
    }

    private Long announce(Long sectionId, String title, LocalDateTime publishedAt) {
        return announcementRepository.save(
                SectionAnnouncement.create(sectionId, title, title + " 내용", publishedAt)).getId();
    }

    private void attach(Long announcementId, Long fileId, String fileName) {
        storedFiles.add(FileObject.builder()
                .id(fileId).fileName(fileName).storageKey("key-" + fileId).size(100L).build());
        attachmentRepository.save(SectionAnnouncementAttachment.create(announcementId, fileId));
    }
}
