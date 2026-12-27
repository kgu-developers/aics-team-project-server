package kgu.developers.domain.project.application.query;

import static java.util.stream.Collectors.counting;
import static java.util.stream.Collectors.groupingBy;
import static java.util.stream.Collectors.toMap;
import static java.util.stream.Collectors.toSet;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.BinaryOperator;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import kgu.developers.domain.fileobject.domain.FileObject;
import kgu.developers.domain.fileobject.domain.FileObjectRepository;
import kgu.developers.domain.project.domain.Project;
import kgu.developers.domain.project.domain.ProjectRepository;
import kgu.developers.domain.project.domain.ProposalSection;
import kgu.developers.domain.project.domain.ProposalSectionRepository;
import kgu.developers.domain.project.domain.ProposalSectionType;
import kgu.developers.domain.projectApproval.domain.ProjectApproval;
import kgu.developers.domain.projectApproval.domain.ProjectApprovalRepository;
import kgu.developers.domain.team.domain.Team;
import kgu.developers.domain.team.domain.TeamRepository;
import kgu.developers.domain.teamMember.domain.TeamMember;
import kgu.developers.domain.teamMember.domain.TeamMemberRepository;
import kgu.developers.domain.user.application.query.UserQueryService;
import kgu.developers.domain.user.domain.User;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class ProposalExportQueryService {
    private static final int BATCH_SIZE = 100;
    private static final Set<String> IMAGE_TYPES = Set.of("image/jpeg", "image/png", "image/gif", "image/bmp");

    private final TeamRepository teamRepository;
    private final ProjectRepository projectRepository;
    private final ProposalSectionRepository sectionRepository;
    private final TeamMemberRepository memberRepository;
    private final ProjectApprovalRepository approvalRepository;
    private final UserQueryService userQueryService;
    private final FileObjectRepository fileRepository;

    public List<ProposalExportData> getBySectionId(Long sectionId) {
        List<Team> teams = teamRepository.findAllBySectionId(sectionId).stream()
            .sorted(Comparator.comparing(Team::getId)).toList();
        List<ProposalExportData> result = new ArrayList<>();
        for (int start = 0; start < teams.size(); start += BATCH_SIZE) {
            result.addAll(loadBatch(teams.subList(start, Math.min(start + BATCH_SIZE, teams.size()))));
        }
        return List.copyOf(result);
    }

    // 준비 시점 이후의 철회·삭제도 반영하고, 파일 다운로드는 이 트랜잭션이 끝난 뒤 수행한다.
    @Transactional(readOnly = true, propagation = Propagation.REQUIRES_NEW, isolation = Isolation.REPEATABLE_READ)
    public ProposalExportData.Image getCurrentImage(Long teamId, Long imageId) {
        Set<String> memberIds = memberRepository.findAllByTeamId(teamId).stream()
            .map(TeamMember::getUserId).collect(toSet());
        FileObject file = fileRepository.findById(imageId).orElse(null);
        return image(file, memberIds);
    }

    private List<ProposalExportData> loadBatch(List<Team> teams) {
        List<Long> teamIds = teams.stream().map(Team::getId).toList();
        List<Project> activeProjects = projectRepository.findAllByTeamIdIn(teamIds);
        Map<Long, Long> projectCounts = activeProjects.stream().collect(groupingBy(Project::getTeamId, counting()));
        Map<Long, Project> projects = activeProjects.stream()
            .collect(toMap(Project::getTeamId, project -> project,
                BinaryOperator.minBy(Comparator.comparing(Project::getId))));
        List<Long> projectIds = projects.values().stream().map(Project::getId).sorted().toList();
        List<TeamMember> members = memberRepository.findAllByTeamIdIn(teamIds);
        List<ProposalSection> sections = projectIds.isEmpty() ? List.of() : sectionRepository.findAllByProjectIdIn(projectIds);
        List<ProjectApproval> approvals = projectIds.isEmpty() ? List.of() : approvalRepository.findAllByProjectIdIn(projectIds);
        Set<String> userIds = new LinkedHashSet<>();
        members.forEach(member -> userIds.add(member.getUserId()));
        sections.stream().map(ProposalSection::getAssigneeUserId).filter(id -> id != null).forEach(userIds::add);
        Map<String, User> users = userIds.isEmpty() ? Map.of() : userQueryService
            .getUsersByStudentNumbersIncludingDeleted(List.copyOf(userIds)).stream()
            .collect(toMap(User::getStudentNumber, user -> user));
        Set<Long> imageIds = new LinkedHashSet<>();
        projects.values().stream().sorted(Comparator.comparing(Project::getId)).forEach(project -> {
            JsonNode screens = project.getScreenConfiguration();
            if (screens != null && screens.isArray()) {
                screens.forEach(screen -> {
                    Long id = ProposalExportData.imageId(screen);
                    if (id != null) imageIds.add(id);
                });
            }
        });
        Map<Long, FileObject> files = imageIds.isEmpty() ? Map.of() : fileRepository
            .findAllByIdAndDeletedAtIsNull(List.copyOf(imageIds)).stream()
            .collect(toMap(FileObject::getId, file -> file));
        Map<Long, List<TeamMember>> membersByTeam = members.stream().collect(groupingBy(TeamMember::getTeamId));
        Map<Long, List<ProposalSection>> sectionsByProject = sections.stream().collect(groupingBy(ProposalSection::getProjectId));
        Map<Long, List<ProjectApproval>> approvalsByProject = approvals.stream().collect(groupingBy(ProjectApproval::getProjectId));
        return teams.stream().map(team -> snapshot(team, projects.get(team.getId()), projectCounts.getOrDefault(team.getId(), 0L),
            membersByTeam.getOrDefault(team.getId(), List.of()), sectionsByProject, approvalsByProject, users, files)).toList();
    }

    private ProposalExportData snapshot(Team team, Project project, long activeProjectCount, List<TeamMember> members,
            Map<Long, List<ProposalSection>> sectionsByProject, Map<Long, List<ProjectApproval>> approvalsByProject,
            Map<String, User> users, Map<Long, FileObject> files) {
        Map<String, ProjectApproval> approvals = project == null ? Map.of() : approvalsByProject
            .getOrDefault(project.getId(), List.of()).stream()
            .filter(approval -> approval.getProposalRevision() == project.getProposalRevision())
            .collect(toMap(ProjectApproval::getUserId, approval -> approval));
        List<ProposalExportData.Member> exportedMembers = members.stream()
            .sorted(Comparator.comparing(TeamMember::getUserId))
            .map(member -> new ProposalExportData.Member(member.getUserId(), name(users, member.getUserId()),
                member.isLeader(), member.getProjectRole(), approvals.containsKey(member.getUserId())
                    ? approvals.get(member.getUserId()).getApprovedAt() : null)).toList();
        if (project == null) {
            return new ProposalExportData(team.getSectionId(), team.getId(), team.getName(), team.getKickoffRule(),
                team.getMeetingSchedule(), null, exportedMembers, List.of(), Map.of(), activeProjectCount);
        }
        Map<ProposalSectionType, ProposalSection> sections = sectionsByProject.getOrDefault(project.getId(), List.of())
            .stream().collect(toMap(ProposalSection::getType, section -> section));
        List<ProposalExportData.Section> exportedSections = Arrays.stream(ProposalSectionType.values()).map(type -> {
            ProposalSection section = sections.get(type);
            return section == null ? new ProposalExportData.Section(type, null, null, null, null)
                : new ProposalExportData.Section(type, section.getAssigneeUserId(), name(users, section.getAssigneeUserId()),
                    section.getContentVersion(), section.getCompletedAt());
        }).toList();
        Set<String> memberIds = members.stream().map(TeamMember::getUserId).collect(toSet());
        Map<Long, ProposalExportData.Image> images = new HashMap<>();
        JsonNode screens = copy(project.getScreenConfiguration());
        if (screens != null && screens.isArray()) {
            for (JsonNode screen : screens) {
                if (screen.isObject()) ((ObjectNode) screen).remove("imageUrl");
                Long id = ProposalExportData.imageId(screen);
                if (id == null) continue;
                FileObject file = files.get(id);
                images.put(id, image(file, memberIds));
            }
        }
        var proposal = new ProposalExportData.Proposal(project.getId(), project.getTopicCandidateId(), project.getTitle(),
            project.getDescription(), project.getGoal(), copy(project.getDataConfiguration()), screens,
            project.getRepositoryUrl(), copy(project.getExternalLinks()), project.getProjectSchedule(),
            project.getApprovalStatus(), project.getProposalCompletedAt(), project.getProposalRevision(),
            project.getCreatedAt(), project.getUpdatedAt());
        return new ProposalExportData(team.getSectionId(), team.getId(), team.getName(), team.getKickoffRule(),
            team.getMeetingSchedule(), proposal, exportedMembers, exportedSections, Map.copyOf(images), activeProjectCount);
    }

    private static ProposalExportData.Image image(FileObject file, Set<String> memberIds) {
        if (file == null) return new ProposalExportData.Image(null, "파일 없음 또는 삭제됨", null);
        if (!memberIds.contains(file.getUploadedBy())) return new ProposalExportData.Image(null, "팀 소유권 없음", null);
        if (file.getContentType() == null || !IMAGE_TYPES.contains(file.getContentType())) {
            return new ProposalExportData.Image(null, "지원하지 않는 이미지 형식", null);
        }
        return new ProposalExportData.Image(file.getFileName(), "확인됨", file.getStorageKey());
    }

    private static String name(Map<String, User> users, String id) {
        if (id == null) return null;
        User user = users.get(id);
        return user == null ? null : user.getName();
    }

    private static JsonNode copy(JsonNode node) {
        return node == null ? null : node.deepCopy();
    }
}
