package kgu.developers.domain.submission.application.query;

import static java.util.function.Function.identity;
import static java.util.stream.Collectors.groupingBy;
import static java.util.stream.Collectors.mapping;
import static java.util.stream.Collectors.toList;
import static java.util.stream.Collectors.toMap;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.EnumSet;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import kgu.developers.domain.feedback.domain.RequiredArtifact;
import kgu.developers.domain.feedback.domain.RequiredArtifactRepository;
import kgu.developers.domain.fileobject.domain.FileObject;
import kgu.developers.domain.fileobject.domain.FileObjectRepository;
import kgu.developers.domain.milestone.domain.Milestone;
import kgu.developers.domain.milestone.domain.MilestoneRepository;
import kgu.developers.domain.milestone.domain.MilestoneStatus;
import kgu.developers.domain.milestone.domain.MilestoneType;
import kgu.developers.domain.submission.application.query.SubmissionExportData.ArtifactRow;
import kgu.developers.domain.submission.application.query.SubmissionExportData.ConfirmationRow;
import kgu.developers.domain.submission.application.query.SubmissionExportData.FileRow;
import kgu.developers.domain.submission.application.query.SubmissionExportData.SubmissionRow;
import kgu.developers.domain.submission.application.query.SubmissionExportData.VersionRow;
import kgu.developers.domain.submission.domain.ArtifactType;
import kgu.developers.domain.submission.domain.Submission;
import kgu.developers.domain.submission.domain.SubmissionArtifact;
import kgu.developers.domain.submission.domain.SubmissionArtifactRepository;
import kgu.developers.domain.submission.domain.SubmissionMemberConfirmation;
import kgu.developers.domain.submission.domain.SubmissionMemberConfirmationRepository;
import kgu.developers.domain.submission.domain.SubmissionRepository;
import kgu.developers.domain.submission.domain.SubmissionVersion;
import kgu.developers.domain.submission.domain.SubmissionVersionRepository;
import kgu.developers.domain.team.domain.Team;
import kgu.developers.domain.team.domain.TeamRepository;
import kgu.developers.domain.teamMember.domain.TeamMember;
import kgu.developers.domain.teamMember.domain.TeamMemberRepository;
import kgu.developers.domain.user.domain.User;
import kgu.developers.domain.user.domain.UserRepository;
import lombok.RequiredArgsConstructor;

// 분반의 파일 제출 단계(최종 보고서·발표 자료)를 팀별로 모아 내보낼 값으로 만든다.
// 제안서와 중간보고서는 제출 방식이 달라(섹션·블록 양식) 여기서 다루지 않는다.
// 삭제된 제출·버전·산출물·파일은 각 저장소 조회가 이미 빼므로 따로 거르지 않는다.
// 파일은 팀·단계마다 최신 버전만 내보낸다(이력은 버전 시트에 남는다).
@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class SubmissionExportQueryService {
    private static final Set<MilestoneType> EXPORT_TYPES =
            EnumSet.of(MilestoneType.FINAL_REPORT, MilestoneType.PRESENTATION);

    private final MilestoneRepository milestoneRepository;
    private final TeamRepository teamRepository;
    private final TeamMemberRepository teamMemberRepository;
    private final SubmissionRepository submissionRepository;
    private final SubmissionVersionRepository submissionVersionRepository;
    private final SubmissionArtifactRepository submissionArtifactRepository;
    private final SubmissionMemberConfirmationRepository confirmationRepository;
    private final RequiredArtifactRepository requiredArtifactRepository;
    private final FileObjectRepository fileObjectRepository;
    private final UserRepository userRepository;

    public SubmissionExportData getSubmissionExport(Long sectionId) {
        List<Team> teams = teamRepository.findAllBySectionId(sectionId).stream()
                .sorted(TeamNameOrder.BY_NAME)
                .toList();
        List<Milestone> milestones = exportMilestones(sectionId);
        if (teams.isEmpty() || milestones.isEmpty()) {
            return SubmissionExportData.EMPTY;
        }
        Set<Long> teamIdSet = new HashSet<>();
        teams.forEach(team -> teamIdSet.add(team.getId()));

        // 제출 건별 유의사항(중복 제출 건, 제출 이력 불일치). 제출 현황 시트의 마지막 열로 나간다.
        Map<Long, String> notes = new HashMap<>();
        Map<Long, Map<Long, Submission>> submissions = submissionsByMilestoneAndTeam(milestones, teamIdSet, notes);
        List<Long> submissionIds = submissions.values().stream()
                .flatMap(byTeam -> byTeam.values().stream())
                .map(Submission::getId)
                .toList();
        Map<Long, List<SubmissionVersion>> versions = versionsBySubmission(submissionIds);
        Map<Long, List<SubmissionMemberConfirmation>> confirmations = confirmationsBySubmission(submissionIds);

        List<TeamMember> teamMembers = teamMemberRepository.findAllByTeamIdIn(
                teams.stream().map(Team::getId).toList());
        Map<String, String> names = namesOf(teamMembers, submissions, versions, confirmations);
        Map<Long, List<SectionArtifactMember>> members = membersByTeam(teamMembers, names);

        Map<Long, SubmissionVersion> latestVersions = latestVersionBySubmission(submissions, versions, notes);
        Map<Long, List<SubmissionArtifact>> artifacts = artifactsByVersion(latestVersions);
        Map<Long, FileObject> files = filesById(artifacts);
        Map<Long, String> requirementLabels = requirementLabels(milestones);

        SubmissionExportAssembler assembler = new SubmissionExportAssembler(
                names, requirementLabels, files, submissions, versions, confirmations, latestVersions, artifacts, notes);

        List<SubmissionRow> submissionRows = new ArrayList<>();
        List<VersionRow> versionRows = new ArrayList<>();
        List<ConfirmationRow> confirmationRows = new ArrayList<>();
        List<ArtifactRow> artifactRows = new ArrayList<>();
        List<FileRow> fileRows = new ArrayList<>();
        for (Team team : teams) {
            for (Milestone milestone : milestones) {
                assembler.assemble(team, milestone, members.getOrDefault(team.getId(), List.of()),
                        submissionRows, versionRows, confirmationRows, artifactRows, fileRows);
            }
        }
        return new SubmissionExportData(submissionRows, versionRows, confirmationRows, artifactRows, fileRows);
    }

    private List<Milestone> exportMilestones(Long sectionId) {
        return milestoneRepository.findAllBySectionIdOrderByWeekNumber(sectionId).stream()
                .filter(milestone -> milestone.getStatus() != MilestoneStatus.DRAFT)
                .filter(milestone -> EXPORT_TYPES.contains(milestone.getType()))
                .toList();
    }

    private Map<Long, Map<Long, Submission>> submissionsByMilestoneAndTeam(
            List<Milestone> milestones,
            Set<Long> teamIds,
            Map<Long, String> notes
    ) {
        Map<Long, Map<Long, Submission>> submissions = new HashMap<>();
        for (Milestone milestone : milestones) {
            Map<Long, List<Submission>> byTeam = submissionRepository.findAllByMilestoneId(milestone.getId()).stream()
                    .filter(submission -> teamIds.contains(submission.getTeamId()))
                    .collect(groupingBy(Submission::getTeamId));
            Map<Long, Submission> chosen = new HashMap<>();
            byTeam.forEach((teamId, list) -> {
                // 같은 팀·단계에 제출 건이 둘 이상이면 ID가 가장 작은 건을 고정해서 내보내고, 나머지가 있었다는 사실을 남긴다.
                Submission first = list.stream().min(Comparator.comparing(Submission::getId)).orElseThrow();
                chosen.put(teamId, first);
                if (list.size() > 1) {
                    addNote(notes, first.getId(), "같은 팀·단계에 제출 건이 " + list.size() + "건이라 ID "
                            + first.getId() + "만 내보냄(나머지 " + (list.size() - 1) + "건 제외)");
                }
            });
            submissions.put(milestone.getId(), chosen);
        }
        return submissions;
    }

    private static void addNote(Map<Long, String> notes, Long submissionId, String text) {
        notes.merge(submissionId, text, (existing, added) -> existing + " / " + added);
    }

    private Map<Long, List<SubmissionVersion>> versionsBySubmission(List<Long> submissionIds) {
        if (submissionIds.isEmpty()) {
            return Map.of();
        }
        return submissionVersionRepository.findAllBySubmissionIdIn(submissionIds).stream()
                .filter(version -> version.getSubmittedAt() != null)
                .sorted(Comparator.comparingInt(SubmissionVersion::getVersion))
                .collect(groupingBy(SubmissionVersion::getSubmissionId));
    }

    private Map<Long, List<SubmissionMemberConfirmation>> confirmationsBySubmission(List<Long> submissionIds) {
        return confirmationRepository.findAllBySubmissionIdIn(submissionIds).stream()
                .filter(confirmation -> confirmation.getDeletedAt() == null)
                .sorted(Comparator.comparingInt(SubmissionMemberConfirmation::getVersion)
                        .thenComparing(SubmissionMemberConfirmation::getUserId))
                .collect(groupingBy(SubmissionMemberConfirmation::getSubmissionId));
    }

    // 제출 이력에서 읽은 학번이 현재 사용자 표에 없을 수 있다(탈퇴). 탈퇴한 사용자도 이름이 보이도록
    // 삭제된 사용자까지 한 번에 조회한다(SectionArtifactQueryService와 같은 이유).
    private Map<String, String> namesOf(
            List<TeamMember> teamMembers,
            Map<Long, Map<Long, Submission>> submissions,
            Map<Long, List<SubmissionVersion>> versions,
            Map<Long, List<SubmissionMemberConfirmation>> confirmations
    ) {
        Set<String> studentNumbers = new HashSet<>();
        teamMembers.forEach(member -> studentNumbers.add(member.getUserId()));
        submissions.values().forEach(byTeam -> byTeam.values().forEach(submission -> {
            studentNumbers.add(submission.getReopenedBy());
            studentNumbers.add(submission.getCompletedBy());
        }));
        versions.values().forEach(list -> list.forEach(version -> studentNumbers.add(version.getSubmittedBy())));
        confirmations.values().forEach(list -> list.forEach(c -> studentNumbers.add(c.getUserId())));
        studentNumbers.remove(null);
        if (studentNumbers.isEmpty()) {
            return Map.of();
        }
        return userRepository.findAllIncludingDeletedByStudentNumberIn(List.copyOf(studentNumbers)).stream()
                .collect(toMap(User::getStudentNumber, User::getName, (first, ignored) -> first));
    }

    private Map<Long, List<SectionArtifactMember>> membersByTeam(
            List<TeamMember> teamMembers,
            Map<String, String> names
    ) {
        return teamMembers.stream()
                .sorted(Comparator.comparing((TeamMember member) -> !member.isLeader())
                        .thenComparing(TeamMember::getUserId))
                .collect(groupingBy(TeamMember::getTeamId, mapping(
                        member -> new SectionArtifactMember(member.getUserId(), names.get(member.getUserId())),
                        toList())));
    }

    private Map<Long, SubmissionVersion> latestVersionBySubmission(
            Map<Long, Map<Long, Submission>> submissions,
            Map<Long, List<SubmissionVersion>> versions,
            Map<Long, String> notes
    ) {
        Map<Long, SubmissionVersion> latest = new HashMap<>();
        submissions.values().forEach(byTeam -> byTeam.values().forEach(submission -> {
            List<SubmissionVersion> list = versions.getOrDefault(submission.getId(), List.of());
            Optional<SubmissionVersion> current = list.stream()
                    .filter(version -> version.getVersion() == submission.getCurrentVersion())
                    .findFirst();
            current.ifPresent(version -> latest.put(submission.getId(), version));
            // 현재 버전의 제출 이력이 없으면 이전 버전 파일을 최신으로 내보내지 않고, 불일치를 알린다.
            if (current.isEmpty() && submission.getCurrentVersion() > 0) {
                addNote(notes, submission.getId(), "현재 버전 " + submission.getCurrentVersion()
                        + "의 제출 이력이 없어 파일을 제외함");
            }
        }));
        return latest;
    }

    private Map<Long, List<SubmissionArtifact>> artifactsByVersion(Map<Long, SubmissionVersion> latestVersions) {
        List<Long> versionIds = latestVersions.values().stream().map(SubmissionVersion::getId).toList();
        if (versionIds.isEmpty()) {
            return Map.of();
        }
        return submissionArtifactRepository.findAllByVersionIdIn(versionIds).stream()
                .collect(groupingBy(SubmissionArtifact::getVersionId));
    }

    private Map<Long, FileObject> filesById(Map<Long, List<SubmissionArtifact>> artifacts) {
        List<Long> fileIds = artifacts.values().stream()
                .flatMap(List::stream)
                .filter(artifact -> artifact.getType() == ArtifactType.FILE && artifact.getFileId() != null)
                .map(SubmissionArtifact::getFileId)
                .distinct()
                .toList();
        if (fileIds.isEmpty()) {
            return Map.of();
        }
        return fileObjectRepository.findAllByIdAndDeletedAtIsNull(fileIds).stream()
                .collect(toMap(FileObject::getId, identity(), (first, ignored) -> first));
    }

    private Map<Long, String> requirementLabels(List<Milestone> milestones) {
        Map<Long, String> labels = new HashMap<>();
        for (Milestone milestone : milestones) {
            for (RequiredArtifact required : requiredArtifactRepository.findAllByMilestoneId(milestone.getId())) {
                labels.put(required.getId(), required.getLabel());
            }
        }
        return labels;
    }
}
