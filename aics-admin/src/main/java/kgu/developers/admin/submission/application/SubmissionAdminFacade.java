package kgu.developers.admin.submission.application;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.io.UncheckedIOException;
import java.time.LocalDateTime;
import java.util.HashSet;
import java.util.Collection;
import java.util.Objects;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Collectors;
import java.util.zip.ZipEntry;

import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.servlet.mvc.method.annotation.StreamingResponseBody;

import kgu.developers.domain.milestone.domain.MilestoneStatus;
import kgu.developers.domain.auth.domain.LoginRole;
import kgu.developers.globalutils.jwt.TokenRevocationStore;

import kgu.developers.admin.export.application.ExportZipOutputStream;
import kgu.developers.admin.submission.presentation.response.SubmissionAdminListResponse;
import kgu.developers.admin.submission.presentation.response.SubmissionAdminResponse;
import kgu.developers.admin.submission.presentation.response.SubmissionArtifactAdminResponse;
import kgu.developers.admin.submission.presentation.response.SubmissionVersionAdminDetailResponse;
import kgu.developers.admin.submission.presentation.response.SubmissionVersionAdminListResponse;
import kgu.developers.domain.fileobject.domain.FileObject;
import kgu.developers.domain.fileobject.domain.FileObjectRepository;
import kgu.developers.domain.fileobject.domain.FileStorage;
import kgu.developers.domain.fileobject.exception.FileObjectNotFoundException;
import kgu.developers.domain.milestone.domain.Milestone;
import kgu.developers.domain.milestone.domain.MilestoneRepository;
import kgu.developers.domain.milestone.domain.MilestoneType;
import kgu.developers.domain.milestone.exception.MilestoneNotFoundException;
import kgu.developers.domain.meetingrecord.application.query.MeetingRecordQueryService;
import kgu.developers.domain.project.domain.Project;
import kgu.developers.domain.project.domain.ProposalSection;
import kgu.developers.domain.project.domain.ProposalSectionRepository;
import kgu.developers.domain.project.domain.ProposalSectionType;
import kgu.developers.domain.project.domain.ApprovalStatus;
import kgu.developers.domain.midreport.domain.MidReport;
import kgu.developers.domain.teammessage.domain.DocumentFeedbackRepository;
import kgu.developers.domain.teammessage.domain.DocumentFeedbackSummary;
import kgu.developers.domain.teammessage.domain.TeamMessageRelatedType;
import kgu.developers.domain.project.domain.ProjectRepository;
import kgu.developers.domain.section.application.query.SectionQueryService;
import kgu.developers.domain.submission.application.query.SubmissionQueryService;
import kgu.developers.domain.submission.domain.ArtifactType;
import kgu.developers.domain.submission.domain.Submission;
import kgu.developers.domain.submission.domain.SubmissionArtifact;
import kgu.developers.domain.submission.domain.SubmissionStatus;
import kgu.developers.domain.submission.domain.SubmissionArtifactRepository;
import kgu.developers.domain.submission.domain.SubmissionVersion;
import kgu.developers.domain.submission.domain.SubmissionVersionRepository;
import kgu.developers.domain.submission.exception.SubmissionVersionNotFoundException;
import kgu.developers.domain.team.domain.Team;
import kgu.developers.domain.team.domain.TeamRepository;
import kgu.developers.domain.team.exception.TeamNotFoundException;
import kgu.developers.domain.teamMember.application.query.TeamMemberQueryService;
import kgu.developers.domain.user.application.query.UserQueryService;
import kgu.developers.domain.user.domain.User;
import lombok.RequiredArgsConstructor;

@Component
@Transactional(readOnly = true)
@RequiredArgsConstructor
public class SubmissionAdminFacade {

    private final MilestoneRepository milestoneRepository;
    private final SectionQueryService sectionQueryService;
    private final TeamRepository teamRepository;
    private final ProjectRepository projectRepository;
    private final SubmissionQueryService submissionQueryService;
    private final SubmissionVersionRepository submissionVersionRepository;
    private final SubmissionArtifactRepository submissionArtifactRepository;
    private final FileObjectRepository fileObjectRepository;
    private final FileStorage fileStorage;
    private final UserQueryService userQueryService;
    private final MeetingRecordQueryService meetingRecordQueryService;
    private final kgu.developers.domain.midreport.domain.MidReportRepository midReportRepository;
    private final DocumentFeedbackRepository documentFeedbackRepository;
    private final ProposalSectionRepository proposalSectionRepository;
    private final TeamMemberQueryService teamMemberQueryService;
    private final TokenRevocationStore tokenRevocationStore;

    // 팀은 그 마일스톤을 아직 한 번도 조회 안 했으면 Submission 행 자체가 없다(lazy get-or-create).
    // 그대로 findAllByMilestoneId만 쓰면 그런 팀이 목록에서 통째로 빠지므로, 분반의 팀 전체를
    // 기준으로 각자 get-or-create해서 빠짐없이 보여준다.
    public SubmissionAdminListResponse getSubmissionsByMilestone(
            Long milestoneId,
            Long teamId,
            String professorId
    ) {
        Milestone milestone = milestoneRepository.findById(milestoneId)
                .orElseThrow(() -> new MilestoneNotFoundException(milestoneId));
        if (!sectionQueryService.isActiveSectionOwnedByProfessor(milestone.getSectionId(), professorId)) {
            throw new AccessDeniedException("담당 분반의 제출만 조회할 수 있습니다.");
        }

        List<Team> teams = filterTeam(
                teamRepository.findAllBySectionId(milestone.getSectionId()), teamId);
        List<Long> teamIds = teams.stream().map(Team::getId).toList();
        Map<Long, Project> projects = milestone.getType() == MilestoneType.PROPOSAL
                ? projectRepository.findAllByTeamIdIn(teamIds).stream()
                        .collect(Collectors.toMap(Project::getTeamId, Function.identity(), (first, ignored) -> first))
                : Map.of();
        Map<Long, Long> meetingRecordCounts = meetingRecordQueryService.countMeetingRecords(
                teamIds, milestoneId);
        Map<Long, Long> totalMeetingRecordCounts = meetingRecordQueryService.countMeetingRecords(
                teamIds);
        Map<Long, kgu.developers.domain.midreport.domain.MidReport> midReports = milestone.getType() == MilestoneType.MID_REPORT
                ? midReportRepository.findAllByTeamIdInAndMilestoneId(teamIds, milestoneId).stream()
                        .collect(Collectors.toMap(kgu.developers.domain.midreport.domain.MidReport::getTeamId, Function.identity()))
                : Map.of();
        Map<Long, DocumentFeedbackSummary> feedback = documentFeedback(milestone, teamIds, projects, midReports);
        Set<Long> submittableProjects = submittableProjects(projects.values());
        List<SubmissionAdminResponse> contents = teams.stream()
                .map(team -> {
                    Submission submission = submissionQueryService.getOrCreateSubmission(team.getId(), milestoneId);
                    Project project = projects.get(team.getId());
                    String projectTitle = project == null ? null : project.getTitle();
                    kgu.developers.domain.midreport.domain.MidReport midReport = midReports.get(team.getId());
                    if (midReport != null) {
                        SubmissionStatus status = switch (midReport.getStatus()) {
                            case SUBMITTED -> SubmissionStatus.SUBMITTED;
                            case REVISION_REQUESTED -> SubmissionStatus.REVISION_REQUESTED;
                            case DRAFT -> SubmissionStatus.NOT_SUBMITTED;
                        };
                        boolean canSubmitNow = canSubmitMidReportNow(milestone, midReport);
                        boolean hasPendingReview = midReport.getStatus() == kgu.developers.domain.midreport.domain.MidReportStatus.REVISION_REQUESTED;
                        return withDocumentFeedback(SubmissionAdminResponse.of(
                                submission, team,
                                canSubmitNow,
                                hasPendingReview,
                                projectTitle,
                                meetingRecordCounts.getOrDefault(team.getId(), 0L),
                                totalMeetingRecordCounts.getOrDefault(team.getId(), 0L),
                                midReport.getId(),
                                status,
                                midReport.getVersion() != null ? midReport.getVersion().intValue() : 0),
                                milestone, project, midReport, feedback, submittableProjects);
                    }
                    return withDocumentFeedback(SubmissionAdminResponse.of(
                            submission, team,
                            milestone.getType() != MilestoneType.PROPOSAL && submissionQueryService.canSubmitNow(submission),
                            submissionQueryService.hasPendingReview(submission),
                            projectTitle,
                            meetingRecordCounts.getOrDefault(team.getId(), 0L),
                            totalMeetingRecordCounts.getOrDefault(team.getId(), 0L)),
                            milestone, project, null, feedback, submittableProjects);
                })
                .toList();
        Map<Long, String> leaderNamesByTeamId = teamMemberQueryService.getLeaderNamesByTeamIds(teamIds);
        contents = contents.stream()
                .map(content -> content.toBuilder().leaderName(leaderNamesByTeamId.get(content.teamId())).build())
                .toList();
        return SubmissionAdminListResponse.from(contents);
    }

    private List<Team> filterTeam(List<Team> teams, Long teamId) {
        if (teamId == null) {
            return teams;
        }
        return teams.stream()
                .filter(team -> team.getId().equals(teamId))
                .findFirst()
                .map(List::of)
                .orElseThrow(() -> new AccessDeniedException("담당 분반의 제출만 조회할 수 있습니다."));
    }

    public SubmissionAdminResponse getSubmission(Long submissionId, String professorId) {
        Submission submission = submissionQueryService.getSubmission(submissionId);
        Team team = validateProfessorOwnsSubmission(submission, professorId);
        long meetingRecordCount = meetingRecordQueryService.countMeetingRecords(team.getId(), submission.getMilestoneId());
        long totalMeetingRecordCount = meetingRecordQueryService.countMeetingRecords(team.getId());
        String leaderName = teamMemberQueryService.getLeaderNamesByTeamIds(List.of(team.getId())).get(team.getId());
        Milestone milestone = milestoneRepository.findById(submission.getMilestoneId())
                .orElseThrow(() -> new MilestoneNotFoundException(submission.getMilestoneId()));
        Project project = milestone.getType() == MilestoneType.PROPOSAL
                ? projectRepository.findAllByTeamIdIn(List.of(team.getId())).stream().findFirst().orElse(null)
                : null;
        String projectTitle = project == null ? null : project.getTitle();
        MidReport midReport = milestone.getType() == MilestoneType.MID_REPORT
                ? midReportRepository.findByTeamIdAndMilestoneId(team.getId(), milestone.getId()).orElse(null)
                : null;
        Map<Long, DocumentFeedbackSummary> feedback = documentFeedback(milestone, List.of(team.getId()),
                project == null ? Map.of() : Map.of(team.getId(), project),
                midReport == null ? Map.of() : Map.of(team.getId(), midReport));
        Set<Long> submittableProjects = submittableProjects(project == null ? List.of() : List.of(project));
        if (milestone.getType() == MilestoneType.MID_REPORT) {
            if (midReport != null) {
                SubmissionStatus status = switch (midReport.getStatus()) {
                    case SUBMITTED -> SubmissionStatus.SUBMITTED;
                    case REVISION_REQUESTED -> SubmissionStatus.REVISION_REQUESTED;
                    case DRAFT -> SubmissionStatus.NOT_SUBMITTED;
                };
                boolean canSubmitNow = canSubmitMidReportNow(milestone, midReport);
                boolean hasPendingReview = midReport.getStatus() == kgu.developers.domain.midreport.domain.MidReportStatus.REVISION_REQUESTED;
                return withDocumentFeedback(SubmissionAdminResponse.of(
                        submission, team,
                        canSubmitNow,
                        hasPendingReview,
                        projectTitle,
                        meetingRecordCount,
                        totalMeetingRecordCount,
                        midReport.getId(),
                        status,
                        midReport.getVersion() != null ? midReport.getVersion().intValue() : 0),
                        milestone, project, midReport, feedback, submittableProjects)
                        .toBuilder().leaderName(leaderName).build();
            }
        }
        return withDocumentFeedback(SubmissionAdminResponse.of(
                submission, team,
                milestone.getType() != MilestoneType.PROPOSAL && submissionQueryService.canSubmitNow(submission),
                submissionQueryService.hasPendingReview(submission),
                projectTitle,
                meetingRecordCount,
                totalMeetingRecordCount), milestone, project, null, feedback, submittableProjects)
                .toBuilder().leaderName(leaderName).build();
    }

    private boolean canSubmitMidReportNow(Milestone milestone, kgu.developers.domain.midreport.domain.MidReport midReport) {
        if (milestone.getStatus() != MilestoneStatus.PUBLISHED) {
            return false;
        }
        if (midReport != null && midReport.getStatus() == kgu.developers.domain.midreport.domain.MidReportStatus.SUBMITTED) {
            return false;
        }
        kgu.developers.domain.milestone.domain.MilestoneSchedule schedule = milestone.getSchedule();
        if (schedule == null) {
            return false;
        }
        LocalDateTime now = LocalDateTime.now();
        if (schedule.opensAt() != null && now.isBefore(schedule.opensAt())) {
            return false;
        }
        if (midReport != null && midReport.getStatus() == kgu.developers.domain.midreport.domain.MidReportStatus.REVISION_REQUESTED) {
            return (schedule.dueAt() != null && now.isBefore(schedule.dueAt()))
                || (schedule.revisionUntil() != null && now.isBefore(schedule.revisionUntil()));
        }
        return (schedule.dueAt() != null && now.isBefore(schedule.dueAt()))
            || (schedule.lateSubmissionUntil() != null && now.isBefore(schedule.lateSubmissionUntil()));
    }

    private Set<Long> submittableProjects(Collection<Project> projects) {
        List<Long> projectIds = projects.stream().map(Project::getId).filter(Objects::nonNull).toList();
        if (projectIds.isEmpty()) {
            return Set.of();
        }
        Map<Long, Set<ProposalSectionType>> completedSections = proposalSectionRepository.findAllByProjectIdIn(projectIds)
                .stream().filter(ProposalSection::isCompleted)
                .collect(Collectors.groupingBy(ProposalSection::getProjectId,
                        Collectors.mapping(ProposalSection::getType, Collectors.toSet())));
        return projects.stream()
                .filter(project -> project.canCompleteProposal(completedSections.getOrDefault(project.getId(), Set.of())))
                .map(Project::getId).collect(Collectors.toSet());
    }

    private Map<Long, DocumentFeedbackSummary> documentFeedback(
            Milestone milestone, List<Long> teamIds, Map<Long, Project> projects,
            Map<Long, MidReport> midReports
    ) {
        if (milestone.getType() == MilestoneType.PROPOSAL) {
            return documentFeedbackRepository.summarizeFeedback(teamIds, TeamMessageRelatedType.PROPOSAL,
                    projects.values().stream().map(Project::getId).filter(java.util.Objects::nonNull).toList());
        }
        if (milestone.getType() == MilestoneType.MID_REPORT) {
            return documentFeedbackRepository.summarizeFeedback(teamIds, TeamMessageRelatedType.MID_REPORT,
                    midReports.values().stream().map(MidReport::getId).toList());
        }
        return Map.of();
    }

    private SubmissionAdminResponse withDocumentFeedback(
            SubmissionAdminResponse response, Milestone milestone, Project project, MidReport midReport,
            Map<Long, DocumentFeedbackSummary> summaries, Set<Long> submittableProjects
    ) {
        if (milestone.getType() != MilestoneType.PROPOSAL && milestone.getType() != MilestoneType.MID_REPORT) {
            return response;
        }
        Long documentId = project != null ? project.getId() : midReport != null ? midReport.getId() : null;
        DocumentFeedbackSummary feedback = documentId == null ? DocumentFeedbackSummary.EMPTY
                : summaries.getOrDefault(documentId, DocumentFeedbackSummary.EMPTY);
        LocalDateTime submittedAt = project != null ? project.getProposalCompletedAt()
                : midReport != null ? midReport.getSubmittedAt() : null;
        var builder = response.toBuilder()
                .feedbackCount(feedback.feedbackCount())
                .feedbackRequested(feedback.feedbackRequested(submittedAt))
                .studentFeedbackSubmitted(milestone.getType() == MilestoneType.MID_REPORT
                        && feedback.lastStudentMessageAt() != null);
        if (milestone.getType() == MilestoneType.PROPOSAL) {
            boolean revisionRequested = project != null && submittedAt == null
                    && project.getApprovalStatus() == ApprovalStatus.REVISION_REQUESTED;
            builder.projectId(project == null ? null : project.getId())
                    .proposalCompletedAt(submittedAt)
                    .status(submittedAt != null ? SubmissionStatus.SUBMITTED
                    : revisionRequested ? SubmissionStatus.REVISION_REQUESTED : SubmissionStatus.NOT_SUBMITTED)
                    .hasPendingReview(revisionRequested)
                    .canSubmitNow(project != null && submittableProjects.contains(project.getId()));
        } else if (milestone.getType() == MilestoneType.MID_REPORT && midReport == null) {
            builder.status(SubmissionStatus.NOT_SUBMITTED);
        }
        return builder.build();
    }

    public SubmissionVersionAdminListResponse getVersions(Long submissionId, String professorId) {
        Submission submission = submissionQueryService.getSubmission(submissionId);
        validateProfessorOwnsSubmission(submission, professorId);

        List<SubmissionVersion> versions = submissionVersionRepository.findAllBySubmissionId(submissionId);
        return SubmissionVersionAdminListResponse.from(versions, resolveSubmitters(versions));
    }

    public SubmissionVersionAdminDetailResponse getVersion(Long submissionId, int version, String professorId) {
        Submission submission = submissionQueryService.getSubmission(submissionId);
        validateProfessorOwnsSubmission(submission, professorId);

        SubmissionVersion submissionVersion = submissionVersionRepository
                .findBySubmissionIdAndVersion(submissionId, version)
                .orElseThrow(SubmissionVersionNotFoundException::new);

        List<SubmissionArtifactAdminResponse> artifacts = submissionArtifactRepository
                .findAllByVersionId(submissionVersion.getId()).stream()
                .map(this::toArtifactResponse)
                .toList();

        User submitter = resolveSubmitters(List.of(submissionVersion)).get(submissionVersion.getSubmittedBy());
        return SubmissionVersionAdminDetailResponse.of(submission.getTeamId(), submissionVersion, submitter, artifacts);
    }

    // 제출 이력은 그 시점의 기록이라, 제출자가 그 뒤 탈퇴(소프트 삭제)했더라도 이름이 계속
    // 보여야 한다 — 활성 사용자만 찾는 조회를 쓰면 탈퇴한 제출자의 이름이 조용히 null이 된다
    // (KD3-164, aics-api SubmissionFacade.resolveSubmitters와 같은 이유·같은 패턴).
    private Map<String, User> resolveSubmitters(List<SubmissionVersion> versions) {
        List<String> submitterIds = versions.stream()
                .map(SubmissionVersion::getSubmittedBy)
                .distinct()
                .toList();
        if (submitterIds.isEmpty()) {
            return Map.of();
        }
        return userQueryService.getUsersByStudentNumbersIncludingDeleted(submitterIds).stream()
                .collect(Collectors.toMap(User::getStudentNumber, Function.identity()));
    }

    // 화면의 "일괄 다운로드"는 팀별 최신 제출 기준이라 버전을 따로 안 받고 currentVersion을 쓴다.
    // FileObject 목록은 트랜잭션 안에서 확정하고, S3 전송은 트랜잭션 밖에서 진행한다.
    // 각 원본을 열기 전에 토큰 철회·관리자 권한·현재 담당권을 재확인한다.
    public SubmissionArtifactsZipDownload downloadArtifactsZip(Long submissionId, String professorId, Long tokenIssuedAtMillis) {
        Submission submission = submissionQueryService.getSubmission(submissionId);
        Team team = validateProfessorOwnsSubmission(submission, professorId);

        SubmissionVersion submissionVersion = submissionVersionRepository
                .findBySubmissionIdAndVersion(submissionId, submission.getCurrentVersion())
                .orElseThrow(SubmissionVersionNotFoundException::new);

        List<FileObject> fileObjects = submissionArtifactRepository
                .findAllByVersionId(submissionVersion.getId()).stream()
                .filter(artifact -> artifact.getType() == ArtifactType.FILE)
                .map(artifact -> fileObjectRepository.findById(artifact.getFileId())
                        .orElseThrow(FileObjectNotFoundException::new))
                .toList();

        String zipFileName = team.getName() + "-submission.zip";
        return new SubmissionArtifactsZipDownload(zipFileName, outputStream -> writeZip(fileObjects, outputStream, team.getSectionId(), professorId, tokenIssuedAtMillis));
    }

    private void writeZip(List<FileObject> fileObjects, OutputStream outputStream, Long sectionId, String professorId, Long tokenIssuedAtMillis) {
        Set<String> usedNames = new HashSet<>();
        try (ExportZipOutputStream zipOutputStream = new ExportZipOutputStream(outputStream)) {
            for (FileObject fileObject : fileObjects) {
                if (tokenRevocationStore.isRevoked(professorId, tokenIssuedAtMillis)) {
                    throw new AccessDeniedException("인증 정보가 무효화되었습니다.");
                }
                if (userQueryService.getUserRoleByStudentNumber(professorId) != LoginRole.ADMIN) {
                    throw new AccessDeniedException("관리자 권한이 필요합니다.");
                }
                validateProfessorOwnsSection(sectionId, professorId);
                String entryName = uniqueEntryName(usedNames, sanitizeEntryName(fileObject.getFileName()));
                zipOutputStream.putNextEntry(new ZipEntry(entryName));
                try (InputStream fileInputStream = fileStorage.download(fileObject.getStorageKey())) {
                    fileInputStream.transferTo(zipOutputStream);
                }
                zipOutputStream.closeEntry();
            }
            zipOutputStream.finish();
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    // DB에 저장된 원본 파일명은 업로드 시점에 클라이언트가 임의로 지정한 값이라 신뢰할 수 없다.
    // "../../etc/passwd"나 "..\\foo" 같은 값을 그대로 ZipEntry 이름에 쓰면, 압축 해제 환경에
    // 따라 지정한 폴더 밖에 파일을 쓰는 zip slip(경로 이탈) 공격이 될 수 있다(sunzx0428 PR #138
    // 리뷰 09-06). 경로 구분자를 전부 슬래시로 통일한 뒤 마지막 구성요소만 남기면 "../"류
    // 상위 디렉터리 이동은 전부 사라지고, 남은 이름에서 제어문자까지 제거한다.
    private String sanitizeEntryName(String fileName) {
        if (fileName == null) {
            return "file";
        }
        String normalized = fileName.replace('\\', '/');
        int lastSlash = normalized.lastIndexOf('/');
        String baseName = lastSlash >= 0 ? normalized.substring(lastSlash + 1) : normalized;
        baseName = baseName.replaceAll("[\\x00-\\x1F\\x7F]", "").strip();
        if (baseName.isBlank() || baseName.equals(".") || baseName.equals("..")) {
            return "file";
        }
        return baseName;
    }

    private String uniqueEntryName(Set<String> usedNames, String fileName) {
        if (usedNames.add(fileName)) {
            return fileName;
        }
        int dot = fileName.lastIndexOf('.');
        String base = dot > 0 ? fileName.substring(0, dot) : fileName;
        String extension = dot > 0 ? fileName.substring(dot) : "";
        String candidate;
        int suffix = 2;
        do {
            candidate = base + "-" + suffix++ + extension;
        } while (!usedNames.add(candidate));
        return candidate;
    }

    private SubmissionArtifactAdminResponse toArtifactResponse(SubmissionArtifact artifact) {
        if (artifact.getType() != ArtifactType.FILE) {
            return SubmissionArtifactAdminResponse.of(artifact);
        }
        FileObject fileObject = fileObjectRepository.findById(artifact.getFileId())
                .orElseThrow(FileObjectNotFoundException::new);
        String downloadUrl = fileStorage.presignedUrl(fileObject.getStorageKey());
        return SubmissionArtifactAdminResponse.ofFile(artifact, fileObject, downloadUrl);
    }

    private Team validateProfessorOwnsSubmission(Submission submission, String professorId) {
        Team team = teamRepository.findById(submission.getTeamId())
                .orElseThrow(TeamNotFoundException::new);
        validateProfessorOwnsSection(team.getSectionId(), professorId);
        return team;
    }

    private void validateProfessorOwnsSection(Long sectionId, String professorId) {
        if (!sectionQueryService.isActiveSectionOwnedByProfessor(sectionId, professorId)) {
            throw new AccessDeniedException("담당 분반의 제출만 조회할 수 있습니다.");
        }
    }
}
