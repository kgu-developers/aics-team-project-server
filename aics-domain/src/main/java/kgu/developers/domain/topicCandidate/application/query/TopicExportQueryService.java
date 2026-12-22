package kgu.developers.domain.topicCandidate.application.query;

import static java.util.stream.Collectors.counting;
import static java.util.stream.Collectors.groupingBy;
import static java.util.stream.Collectors.mapping;
import static java.util.stream.Collectors.toMap;
import static java.util.stream.Collectors.toSet;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.TreeSet;
import java.util.function.BinaryOperator;
import java.util.function.Function;
import kgu.developers.domain.project.domain.Project;
import kgu.developers.domain.project.domain.ProjectRepository;
import kgu.developers.domain.projectApproval.domain.ProjectApproval;
import kgu.developers.domain.projectApproval.domain.ProjectApprovalRepository;
import kgu.developers.domain.team.domain.Team;
import kgu.developers.domain.team.domain.TeamRepository;
import kgu.developers.domain.teamMember.domain.TeamMember;
import kgu.developers.domain.teamMember.domain.TeamMemberRepository;
import kgu.developers.domain.topicCandidate.domain.TopicCandidate;
import kgu.developers.domain.topicCandidate.domain.TopicCandidateRepository;
import kgu.developers.domain.topicVote.domain.TopicVote;
import kgu.developers.domain.topicVote.domain.TopicVoteRepository;
import kgu.developers.domain.user.application.query.UserQueryService;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class TopicExportQueryService {
    private static final int BATCH_SIZE = 100;
    private final TeamRepository teamRepository;
    private final TopicCandidateRepository candidateRepository;
    private final TopicVoteRepository voteRepository;
    private final ProjectRepository projectRepository;
    private final TeamMemberRepository memberRepository;
    private final ProjectApprovalRepository approvalRepository;
    private final UserQueryService userQueryService;

    public List<TopicExportData> getBySectionId(Long sectionId) {
        List<Team> teams = teamRepository.findAllBySectionId(sectionId).stream()
            .sorted(Comparator.comparing(Team::getId)).toList();
        return inBatches(teams, this::loadBatch);
    }

    private List<TopicExportData> loadBatch(List<Team> teams) {
        List<Long> teamIds = teams.stream().map(Team::getId).toList();
        // 팀당 활성 프로젝트가 중복돼도 내보내기 전체를 실패시키지 않고 가장 먼저 생성된 프로젝트를 쓴다.
        List<Project> activeProjects = projectRepository.findAllByTeamIdIn(teamIds);
        Map<Long, Long> projectCounts = activeProjects.stream().collect(groupingBy(Project::getTeamId, counting()));
        Map<Long, Project> projects = activeProjects.stream()
            .collect(toMap(Project::getTeamId, Function.identity(), BinaryOperator.minBy(Comparator.comparing(Project::getId))));
        List<TeamMember> members = memberRepository.findAllByTeamIdIn(teamIds);
        List<TopicCandidate> candidates = candidateRepository.findAllByTeamIdIn(teamIds).stream()
            .sorted(Comparator.comparing(TopicCandidate::getId)).toList();
        Map<Long, TopicCandidate> candidatesById = candidates.stream()
            .collect(toMap(TopicCandidate::getId, Function.identity()));
        List<TopicVote> votes = validVotes(candidates, candidatesById, members);
        Map<Long, List<ProjectApproval>> approvalsByProject = approvalRepository
            .findAllByProjectIdIn(projects.values().stream().map(Project::getId).sorted().toList()).stream()
            .collect(groupingBy(ProjectApproval::getProjectId));
        Map<String, String> names = names(members, candidates);

        Map<Long, List<TeamMember>> membersByTeam = members.stream().collect(groupingBy(TeamMember::getTeamId));
        Map<Long, List<TopicCandidate>> candidatesByTeam = candidates.stream().collect(groupingBy(TopicCandidate::getTeamId));
        Map<Long, List<TopicVote>> votesByTeam = votes.stream().collect(groupingBy(TopicVote::getTeamId));
        Map<Long, Long> voteCounts = votes.stream().collect(groupingBy(TopicVote::getCandidateId, counting()));
        return teams.stream().map(team -> {
            Project project = projects.get(team.getId());
            List<ProjectApproval> approvals = project == null ? List.of()
                : approvalsByProject.getOrDefault(project.getId(), List.of());
            return snapshot(team, project, projectCounts.getOrDefault(team.getId(), 0L), candidatesByTeam.getOrDefault(team.getId(), List.of()),
                votesByTeam.getOrDefault(team.getId(), List.of()), membersByTeam.getOrDefault(team.getId(), List.of()),
                approvals, candidatesById, voteCounts, names);
        }).toList();
    }

    // 같은 팀 후보에 대한 현재 팀원의 투표만 유효하다.
    private List<TopicVote> validVotes(List<TopicCandidate> candidates, Map<Long, TopicCandidate> candidatesById,
            List<TeamMember> members) {
        Map<Long, Set<String>> memberIdsByTeam = members.stream()
            .collect(groupingBy(TeamMember::getTeamId, mapping(TeamMember::getUserId, toSet())));
        List<Long> candidateIds = candidates.stream().map(TopicCandidate::getId).toList();
        return inBatches(candidateIds, voteRepository::findAllByCandidateIdIn).stream()
            .filter(vote -> {
                TopicCandidate candidate = candidatesById.get(vote.getCandidateId());
                return candidate != null && Objects.equals(candidate.getTeamId(), vote.getTeamId())
                    && memberIdsByTeam.getOrDefault(vote.getTeamId(), Set.of()).contains(vote.getVoterUserId());
            })
            .sorted(Comparator.comparing(TopicVote::getId)).toList();
    }

    private Map<String, String> names(List<TeamMember> members, List<TopicCandidate> candidates) {
        Set<String> userIds = new TreeSet<>();
        members.forEach(member -> userIds.add(member.getUserId()));
        candidates.forEach(candidate -> userIds.add(candidate.getProposerUserId()));
        Map<String, String> names = new HashMap<>();
        inBatches(List.copyOf(userIds), userQueryService::getUsersByStudentNumbersIncludingDeleted)
            .forEach(user -> names.put(user.getStudentNumber(), user.getName()));
        return names;
    }

    private TopicExportData snapshot(Team team, Project project, long activeProjectCount, List<TopicCandidate> candidates, List<TopicVote> votes,
            List<TeamMember> members, List<ProjectApproval> approvals, Map<Long, TopicCandidate> candidatesById,
            Map<Long, Long> voteCounts, Map<String, String> names) {
        TopicExportData.Project exportedProject = null;
        Map<String, ProjectApproval> currentApprovals = Map.of();
        if (project != null) {
            TopicCandidate selected = project.getTopicCandidateId() == null ? null
                : candidatesById.get(project.getTopicCandidateId());
            String candidateStatus = project.getTopicCandidateId() == null ? "후보 연결 없음"
                : selected != null && Objects.equals(selected.getTeamId(), team.getId()) ? "후보 연결"
                : "동일 팀의 유효 후보 확인 불가";
            exportedProject = new TopicExportData.Project(project.getId(), project.getTitle(), project.getTopicCandidateId(),
                candidateStatus, project.getApprovalStatus(), project.getProposalRevision(), project.getProposalCompletedAt());
            currentApprovals = approvals.stream()
                .filter(approval -> approval.getProposalRevision() == project.getProposalRevision())
                .collect(toMap(ProjectApproval::getUserId, Function.identity()));
        }
        Map<String, ProjectApproval> approvalsByUser = currentApprovals;
        List<TopicExportData.Approval> exportedApprovals = members.stream()
            .sorted(Comparator.comparing(TeamMember::getUserId))
            .map(member -> {
                ProjectApproval approval = approvalsByUser.get(member.getUserId());
                return new TopicExportData.Approval(member.getUserId(), names.get(member.getUserId()), member.isLeader(),
                    approval == null ? null : approval.getId(), approval == null ? null : approval.getApprovedAt());
            }).toList();
        List<TopicExportData.Candidate> exportedCandidates = candidates.stream()
            .map(candidate -> new TopicExportData.Candidate(candidate.getId(), candidate.getTitle(),
                candidate.getDescription(), candidate.getProposerUserId(), names.get(candidate.getProposerUserId()),
                project != null && Objects.equals(project.getTopicCandidateId(), candidate.getId()),
                voteCounts.getOrDefault(candidate.getId(), 0L), candidate.getCreatedAt(), candidate.getUpdatedAt()))
            .toList();
        List<TopicExportData.Vote> exportedVotes = votes.stream()
            .map(vote -> new TopicExportData.Vote(vote.getId(), vote.getCandidateId(),
                candidatesById.get(vote.getCandidateId()).getTitle(), vote.getVoterUserId(),
                names.get(vote.getVoterUserId()), vote.getCreatedAt(), vote.getUpdatedAt()))
            .toList();
        return new TopicExportData(team.getId(), team.getName(), exportedProject, exportedCandidates, exportedVotes,
            exportedApprovals, activeProjectCount);
    }

    private static <T, R> List<R> inBatches(List<T> items, Function<List<T>, List<R>> query) {
        List<R> result = new ArrayList<>();
        for (int start = 0; start < items.size(); start += BATCH_SIZE) {
            result.addAll(query.apply(items.subList(start, Math.min(start + BATCH_SIZE, items.size()))));
        }
        return List.copyOf(result);
    }
}
