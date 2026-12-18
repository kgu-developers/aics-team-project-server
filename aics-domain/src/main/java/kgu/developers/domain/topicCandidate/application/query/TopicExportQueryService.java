package kgu.developers.domain.topicCandidate.application.query;

import static java.util.stream.Collectors.counting;
import static java.util.stream.Collectors.groupingBy;
import static java.util.stream.Collectors.mapping;
import static java.util.stream.Collectors.toMap;
import static java.util.stream.Collectors.toSet;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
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
        List<TopicExportData> result = new ArrayList<>();
        for (int start=0; start<teams.size(); start+=BATCH_SIZE) {
            result.addAll(loadBatch(teams.subList(start, Math.min(start+BATCH_SIZE,teams.size()))));
        }
        return List.copyOf(result);
    }

    private List<TopicExportData> loadBatch(List<Team> teams) {
        List<Long> teamIds = teams.stream().map(Team::getId).toList();
        Map<Long, Project> projects = projectRepository.findAllByTeamIdIn(teamIds).stream()
            .collect(toMap(Project::getTeamId, project -> project));
        List<TeamMember> members = memberRepository.findAllByTeamIdIn(teamIds);
        Map<Long,List<TeamMember>> membersByTeam = members.stream().collect(groupingBy(TeamMember::getTeamId));
        Map<Long,Set<String>> memberIdsByTeam = members.stream()
            .collect(groupingBy(TeamMember::getTeamId,mapping(TeamMember::getUserId,toSet())));
        List<TopicCandidate> candidates = candidateRepository.findAllByTeamIdIn(teamIds).stream()
            .filter(candidate -> candidate.getDeletedAt()==null).sorted(Comparator.comparing(TopicCandidate::getId)).toList();
        Map<Long,TopicCandidate> candidatesById = candidates.stream().collect(toMap(TopicCandidate::getId,candidate -> candidate));
        List<Long> candidateIds = candidates.stream().map(TopicCandidate::getId).toList();
        List<TopicVote> votes = new ArrayList<>();
        for (int start=0; start<candidateIds.size(); start+=BATCH_SIZE) {
            votes.addAll(voteRepository.findAllByCandidateIdIn(candidateIds.subList(start,Math.min(start+BATCH_SIZE,candidateIds.size()))));
        }
        List<TopicVote> validVotes = votes.stream().filter(vote -> {
            TopicCandidate candidate = candidatesById.get(vote.getCandidateId());
            return vote.getDeletedAt()==null && candidate!=null && Objects.equals(candidate.getTeamId(),vote.getTeamId())
                && memberIdsByTeam.getOrDefault(vote.getTeamId(),Set.of()).contains(vote.getVoterUserId());
        }).sorted(Comparator.comparing(TopicVote::getId)).toList();
        Map<Long,Long> voteCounts = validVotes.stream().collect(groupingBy(TopicVote::getCandidateId,counting()));
        Map<Long,List<TopicCandidate>> candidatesByTeam = candidates.stream().collect(groupingBy(TopicCandidate::getTeamId));
        Map<Long,List<TopicVote>> votesByTeam = validVotes.stream().collect(groupingBy(TopicVote::getTeamId));
        List<Long> projectIds = projects.values().stream().map(Project::getId).sorted().toList();
        List<ProjectApproval> approvals = projectIds.isEmpty() ? List.of() : approvalRepository.findAllByProjectIdIn(projectIds);
        Map<Long,List<ProjectApproval>> approvalsByProject = approvals.stream()
            .filter(approval -> approval.getDeletedAt()==null).collect(groupingBy(ProjectApproval::getProjectId));
        Set<String> userIds = new LinkedHashSet<>();
        members.forEach(member -> userIds.add(member.getUserId()));
        candidates.forEach(candidate -> userIds.add(candidate.getProposerUserId()));
        List<String> sortedUserIds = userIds.stream().sorted().toList();
        Map<String,String> names = new HashMap<>();
        for (int start=0; start<sortedUserIds.size(); start+=BATCH_SIZE) {
            userQueryService.getUsersByStudentNumbersIncludingDeleted(
                sortedUserIds.subList(start,Math.min(start+BATCH_SIZE,sortedUserIds.size())))
                .forEach(user -> names.put(user.getStudentNumber(),user.getName()));
        }
        return teams.stream().map(team -> snapshot(team,projects.get(team.getId()),
            candidatesByTeam.getOrDefault(team.getId(),List.of()),votesByTeam.getOrDefault(team.getId(),List.of()),
            membersByTeam.getOrDefault(team.getId(),List.of()),approvalsByProject,candidatesById,voteCounts,names)).toList();
    }

    private TopicExportData snapshot(Team team, Project project, List<TopicCandidate> candidates, List<TopicVote> votes,
            List<TeamMember> members, Map<Long,List<ProjectApproval>> approvalsByProject,
            Map<Long,TopicCandidate> candidatesById, Map<Long,Long> voteCounts, Map<String,String> names) {
        TopicExportData.Project exportedProject = null;
        if (project!=null) {
            TopicCandidate selected = project.getTopicCandidateId()==null ? null : candidatesById.get(project.getTopicCandidateId());
            String candidateStatus = project.getTopicCandidateId()==null ? "후보 연결 없음"
                : selected!=null && Objects.equals(selected.getTeamId(),team.getId()) ? "후보 연결" : "동일 팀의 유효 후보 확인 불가";
            exportedProject = new TopicExportData.Project(project.getId(),project.getTitle(),project.getTopicCandidateId(),
                candidateStatus,project.getApprovalStatus(),project.getProposalRevision(),project.getProposalCompletedAt());
        }
        Map<String,ProjectApproval> currentApprovals = project==null ? Map.of() : approvalsByProject.getOrDefault(project.getId(),List.of())
            .stream().filter(approval -> approval.getProposalRevision()==project.getProposalRevision())
            .collect(toMap(ProjectApproval::getUserId,approval -> approval));
        List<TopicExportData.Approval> exportedApprovals = members.stream().sorted(Comparator.comparing(TeamMember::getUserId))
            .map(member -> {
                ProjectApproval approval = currentApprovals.get(member.getUserId());
                return new TopicExportData.Approval(member.getUserId(),names.get(member.getUserId()),member.isLeader(),
                    approval==null ? null : approval.getId(),approval==null ? null : approval.getApprovedAt());
            }).toList();
        List<TopicExportData.Candidate> exportedCandidates = candidates.stream().map(candidate -> new TopicExportData.Candidate(
            candidate.getId(),candidate.getTitle(),candidate.getDescription(),candidate.getProposerUserId(),names.get(candidate.getProposerUserId()),
            project!=null && Objects.equals(project.getTopicCandidateId(),candidate.getId()),voteCounts.getOrDefault(candidate.getId(),0L),
            candidate.getCreatedAt(),candidate.getUpdatedAt())).toList();
        List<TopicExportData.Vote> exportedVotes = votes.stream().map(vote -> new TopicExportData.Vote(vote.getId(),vote.getCandidateId(),
            candidatesById.get(vote.getCandidateId()).getTitle(),vote.getVoterUserId(),names.get(vote.getVoterUserId()),
            vote.getCreatedAt(),vote.getUpdatedAt())).toList();
        return new TopicExportData(team.getId(),team.getName(),exportedProject,exportedCandidates,exportedVotes,exportedApprovals);
    }
}
