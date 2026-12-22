package kgu.developers.domain.sectionannouncement.domain;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;

public interface SectionAnnouncementRepository {

    SectionAnnouncement save(SectionAnnouncement sectionAnnouncement);

    Optional<SectionAnnouncement> findById(Long id);

    /** publishedAt이 now 이전(예약 게시 시각이 지난 것)인 것만, 최신순으로 반환한다. */
    List<SectionAnnouncement> findAllPublishedBySectionId(Long sectionId, LocalDateTime now);

    /** 게시 여부와 관계없이(아직 게시 전인 예약 공지 포함) 분반의 모든 공지를 게시 시각 최신순으로 반환한다. 내보내기처럼 교수가 자기 데이터를 받는 용도다. */
    List<SectionAnnouncement> findAllBySectionId(Long sectionId);

    /** 게시 시각이 지났지만 아직 알림을 보내지 않은 공지사항을 반환한다(예약 게시 알림 배치용). */
    List<SectionAnnouncement> findAllToNotify(LocalDateTime now);

    void deleteById(Long id);
}
