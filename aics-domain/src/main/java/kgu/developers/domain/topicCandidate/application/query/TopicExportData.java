package kgu.developers.domain.topicCandidate.application.query;

import java.time.LocalDateTime;
import java.util.List;
import kgu.developers.domain.project.domain.ApprovalStatus;

public record TopicExportData(Long teamId, String teamName, Project project,
                              List<Candidate> candidates, List<Vote> votes, List<Approval> approvals, long activeProjectCount) {
    public record Project(Long id, String title, Long candidateId, String candidateStatus,
                          ApprovalStatus status, long revision, LocalDateTime completedAt) { }
    public record Candidate(Long id, String title, String description, String proposerId, String proposerName,
                            boolean selected, long voteCount, LocalDateTime createdAt, LocalDateTime updatedAt) { }
    public record Vote(Long id, Long candidateId, String candidateTitle, String voterId, String voterName,
                       LocalDateTime createdAt, LocalDateTime updatedAt) { }
    public record Approval(String userId, String name, boolean leader, Long id, LocalDateTime approvedAt) { }
}
