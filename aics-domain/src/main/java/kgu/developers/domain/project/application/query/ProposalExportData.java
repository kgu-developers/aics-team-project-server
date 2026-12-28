package kgu.developers.domain.project.application.query;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;

import com.fasterxml.jackson.databind.JsonNode;
import kgu.developers.domain.project.domain.ApprovalStatus;
import kgu.developers.domain.project.domain.ProposalSectionType;

public record ProposalExportData(
    Long sectionId, Long teamId, String teamName, String kickoffRule, String meetingSchedule,
    Proposal proposal, List<Member> members, List<Section> sections, Map<Long, Image> images, long activeProjectCount
) {
    public record Proposal(
        Long id, Long topicCandidateId, String title, String description, String goal,
        JsonNode dataConfiguration, JsonNode screenConfiguration, String repositoryUrl, JsonNode externalLinks,
        String projectSchedule, ApprovalStatus approvalStatus, LocalDateTime completedAt, long revision,
        LocalDateTime createdAt, LocalDateTime updatedAt
    ) { }

    public record Member(String userId, String name, boolean leader, String role, LocalDateTime approvedAt) { }

    public record Section(ProposalSectionType type, String assigneeId, String assigneeName,
                          Long contentVersion, LocalDateTime completedAt) { }

    public record Image(String fileName, String status, String storageKey) { }

    // 조회와 엑셀이 같은 기준으로 화면 이미지 ID를 판정한다. 없거나 잘못된 값이면 null.
    public static Long imageId(JsonNode screen) {
        JsonNode id = screen.get("imageFileId");
        return id != null && id.isIntegralNumber() && id.canConvertToLong() && id.asLong() > 0 ? id.asLong() : null;
    }
}
