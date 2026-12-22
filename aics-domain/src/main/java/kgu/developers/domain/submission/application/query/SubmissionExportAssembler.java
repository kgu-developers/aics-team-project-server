package kgu.developers.domain.submission.application.query;

import java.time.LocalDateTime;
import java.util.Comparator;
import java.util.List;
import java.util.Map;

import kgu.developers.domain.fileobject.domain.FileObject;
import kgu.developers.domain.milestone.domain.Milestone;
import kgu.developers.domain.submission.application.query.SubmissionExportData.ArtifactRow;
import kgu.developers.domain.submission.application.query.SubmissionExportData.ConfirmationRow;
import kgu.developers.domain.submission.application.query.SubmissionExportData.FileRow;
import kgu.developers.domain.submission.application.query.SubmissionExportData.SubmissionRow;
import kgu.developers.domain.submission.application.query.SubmissionExportData.VersionRow;
import kgu.developers.domain.submission.domain.ArtifactType;
import kgu.developers.domain.submission.domain.Submission;
import kgu.developers.domain.submission.domain.SubmissionArtifact;
import kgu.developers.domain.submission.domain.SubmissionMemberConfirmation;
import kgu.developers.domain.submission.domain.SubmissionStatus;
import kgu.developers.domain.submission.domain.SubmissionVersion;
import kgu.developers.domain.team.domain.Team;

// 미리 조회해 둔 값에서 팀 × 단계 한 쌍의 내보내기 행을 만든다. 여기서는 DB를 부르지 않는다.
final class SubmissionExportAssembler {
    private final Map<String, String> names;
    private final Map<Long, String> requirementLabels;
    private final Map<Long, FileObject> files;
    private final Map<Long, Map<Long, Submission>> submissions;
    private final Map<Long, List<SubmissionVersion>> versions;
    private final Map<Long, List<SubmissionMemberConfirmation>> confirmations;
    private final Map<Long, SubmissionVersion> latestVersions;
    private final Map<Long, List<SubmissionArtifact>> artifacts;
    private final Map<Long, String> notes;

    SubmissionExportAssembler(
            Map<String, String> names,
            Map<Long, String> requirementLabels,
            Map<Long, FileObject> files,
            Map<Long, Map<Long, Submission>> submissions,
            Map<Long, List<SubmissionVersion>> versions,
            Map<Long, List<SubmissionMemberConfirmation>> confirmations,
            Map<Long, SubmissionVersion> latestVersions,
            Map<Long, List<SubmissionArtifact>> artifacts,
            Map<Long, String> notes
    ) {
        this.names = names;
        this.requirementLabels = requirementLabels;
        this.files = files;
        this.submissions = submissions;
        this.versions = versions;
        this.confirmations = confirmations;
        this.latestVersions = latestVersions;
        this.artifacts = artifacts;
        this.notes = notes;
    }

    void assemble(
            Team team,
            Milestone milestone,
            List<SectionArtifactMember> members,
            List<SubmissionRow> submissionRows,
            List<VersionRow> versionRows,
            List<ConfirmationRow> confirmationRows,
            List<ArtifactRow> artifactRows,
            List<FileRow> fileRows
    ) {
        Submission submission = submissions.getOrDefault(milestone.getId(), Map.of()).get(team.getId());
        LocalDateTime dueAt = milestone.getSchedule() == null ? null : milestone.getSchedule().dueAt();
        List<SubmissionVersion> submitted = submission == null
                ? List.of()
                : versions.getOrDefault(submission.getId(), List.of());
        SubmissionVersion latest = submission == null ? null : latestVersions.get(submission.getId());
        List<SubmissionArtifact> latestArtifacts = latest == null
                ? List.of()
                : artifacts.getOrDefault(latest.getId(), List.of());

        int fileCount = 0;
        long totalSize = 0;
        for (SubmissionArtifact artifact : latestArtifacts) {
            if (artifact.getType() != ArtifactType.FILE) {
                continue;
            }
            FileObject file = artifact.getFileId() == null ? null : files.get(artifact.getFileId());
            if (file == null) {
                continue;  // 삭제된 파일은 개수·용량에서 뺀다
            }
            fileCount++;
            totalSize += file.getSize();
        }

        submissionRows.add(new SubmissionRow(
                team.getName(),
                members,
                milestone.getTitle(),
                milestone.getType(),
                dueAt,
                submission == null ? SubmissionStatus.NOT_SUBMITTED : submission.getStatus(),
                submission == null || submitted.isEmpty() ? null : submission.getCurrentVersion(),
                submitted.isEmpty() ? null : submitted.get(0).getSubmittedAt(),
                latest == null ? null : latest.getSubmittedAt(),
                // 지각 여부는 제출할 때 저장한 값을 쓴다. 마감을 나중에 바꿔도 화면의 제출 이력과 같게 나온다.
                submitted.isEmpty() ? null : submitted.get(0).isLate(),
                latest == null ? null : person(latest.getSubmittedBy()),
                submission == null ? null : submission.getReopenedAt(),
                submission == null ? null : person(submission.getReopenedBy()),
                submission == null ? null : submission.getPresentationOrder(),
                submission == null ? null : submission.getCompletedAt(),
                submission == null ? null : person(submission.getCompletedBy()),
                fileCount,
                totalSize,
                submission == null ? null : notes.get(submission.getId())));

        for (SubmissionVersion version : submitted) {
            versionRows.add(new VersionRow(
                    team.getName(),
                    milestone.getTitle(),
                    version.getVersion(),
                    version.getDescription(),
                    version.getChangeNote(),
                    person(version.getSubmittedBy()),
                    version.getSubmittedAt(),
                    version.isLate()));
        }

        if (submission != null) {
            confirmations.getOrDefault(submission.getId(), List.of()).forEach(confirmation ->
                    confirmationRows.add(new ConfirmationRow(
                            team.getName(),
                            milestone.getTitle(),
                            person(confirmation.getUserId()),
                            confirmation.getVersion(),
                            confirmation.getConfirmedAt())));
        }

        for (SubmissionArtifact artifact : latestArtifacts.stream()
                .sorted(Comparator.comparing(SubmissionArtifact::getId))
                .toList()) {
            String label = artifact.getRequiredArtifactId() == null
                    ? null
                    : requirementLabels.get(artifact.getRequiredArtifactId());
            if (artifact.getType() == ArtifactType.FILE) {
                FileObject file = artifact.getFileId() == null ? null : files.get(artifact.getFileId());
                if (file == null) {
                    continue;
                }
                artifactRows.add(new ArtifactRow(team.getName(), milestone.getTitle(), latest.getVersion(),
                        label, ArtifactType.FILE, file.getFileName(), file.getSize(), null));
                fileRows.add(new FileRow(team.getId(), team.getName(), milestone.getId(), milestone.getTitle(),
                        file.getFileName(),
                        file.getStorageKey(), file.getSize()));
            } else {
                String value = artifact.getType() == ArtifactType.TEXT ? artifact.getContent() : artifact.getUrl();
                artifactRows.add(new ArtifactRow(team.getName(), milestone.getTitle(), latest.getVersion(),
                        label, artifact.getType(), null, null, value));
            }
        }
    }

    private SectionArtifactMember person(String studentNumber) {
        return studentNumber == null ? null : new SectionArtifactMember(studentNumber, names.get(studentNumber));
    }
}
