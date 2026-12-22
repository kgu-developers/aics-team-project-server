package kgu.developers.domain.topicCandidate.domain;

import java.util.List;
import java.util.Optional;

public interface TopicCandidateRepository {
    TopicCandidate save(TopicCandidate topicCandidate);

    Optional<TopicCandidate> findById(Long id);

    Optional<TopicCandidate> findByIdForUpdate(Long id);

    Optional<TopicCandidate> findByTeamIdAndTitleForUpdate(Long teamId, String title);

    List<TopicCandidate> findByTeamId(Long teamId);

    List<TopicCandidate> findAllByTeamIdIn(List<Long> teamIds);

    List<TopicCandidate> findByProposerUserId(String proposerUserId);

    boolean existsByTeamIdAndProposerUserId(Long teamId, String proposerUserId);
}
