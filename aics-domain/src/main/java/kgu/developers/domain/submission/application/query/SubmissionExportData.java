package kgu.developers.domain.submission.application.query;

import java.time.LocalDateTime;
import java.util.List;

import kgu.developers.domain.milestone.domain.MilestoneType;
import kgu.developers.domain.submission.domain.ArtifactType;
import kgu.developers.domain.submission.domain.SubmissionStatus;

// 분반 단위 제출물 내보내기에 필요한 값을 한 번에 담는다. 엑셀·ZIP을 만드는 쪽은 이 값만 읽으므로
// DB 트랜잭션과 커넥션을 붙잡지 않는다(SectionArtifactTeamRow와 같은 이유).
public record SubmissionExportData(
        List<SubmissionRow> submissions,
        List<VersionRow> versions,
        List<ConfirmationRow> confirmations,
        List<ArtifactRow> artifacts,
        List<FileRow> files
) {
    public static final SubmissionExportData EMPTY =
            new SubmissionExportData(List.of(), List.of(), List.of(), List.of(), List.of());

    // 팀 × 단계 한 줄. 아직 제출하지 않은 팀도 줄이 있어야 교수가 누락을 볼 수 있다.
    public record SubmissionRow(
            String teamName,
            List<SectionArtifactMember> members,
            String milestoneTitle,
            MilestoneType milestoneType,
            LocalDateTime dueAt,
            SubmissionStatus status,
            Integer currentVersion,
            LocalDateTime firstSubmittedAt,
            LocalDateTime latestSubmittedAt,
            Boolean late,
            SectionArtifactMember latestSubmitter,
            LocalDateTime reopenedAt,
            SectionArtifactMember reopenedBy,
            Integer presentationOrder,
            LocalDateTime completedAt,
            SectionArtifactMember completedBy,
            int fileCount,
            long totalFileSize,
            // 내보낸 데이터를 그대로 믿으면 안 되는 사정(제출 이력 불일치, 중복 제출 건)을 적는다. 없으면 null.
            String note
    ) {
    }

    public record VersionRow(
            String teamName,
            String milestoneTitle,
            int version,
            String description,
            String changeNote,
            SectionArtifactMember submitter,
            LocalDateTime submittedAt,
            Boolean late
    ) {
    }

    public record ConfirmationRow(
            String teamName,
            String milestoneTitle,
            SectionArtifactMember member,
            int version,
            LocalDateTime confirmedAt
    ) {
    }

    // 최신 버전의 산출물 목록. 파일은 이름·용량, 링크·텍스트는 값 자체를 적는다.
    public record ArtifactRow(
            String teamName,
            String milestoneTitle,
            int version,
            String requirementLabel,
            ArtifactType type,
            String fileName,
            Long fileSize,
            String value
    ) {
    }

    // ZIP에 넣을 실제 파일. 저장 경로(storageKey)로 S3에서 하나씩 받는다.
    // teamId·milestoneId는 ZIP 폴더를 나누는 기준이다. 이름만으로는 서로 다른 팀·단계가 같은 폴더가 될 수 있다.
    public record FileRow(
            Long teamId,
            String teamName,
            Long milestoneId,
            String milestoneTitle,
            String fileName,
            String storageKey,
            long size
    ) {
    }
}
