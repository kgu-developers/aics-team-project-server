package kgu.developers.domain.submission.domain;

import java.util.List;
import java.util.Optional;

public interface SubmissionMemberConfirmationRepository {
    SubmissionMemberConfirmation save(SubmissionMemberConfirmation confirmation);

    List<SubmissionMemberConfirmation> findAllBySubmissionId(Long submissionId);

    List<SubmissionMemberConfirmation> findAllBySubmissionIdIn(List<Long> submissionIds);

    Optional<SubmissionMemberConfirmation> findBySubmissionIdAndUserId(Long submissionId, String userId);

    void deleteBySubmissionIdAndUserId(Long submissionId, String userId);
}
