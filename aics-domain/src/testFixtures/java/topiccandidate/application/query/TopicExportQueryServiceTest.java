package topiccandidate.application.query;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verifyNoInteractions;

import java.time.LocalDateTime;
import java.util.List;
import java.util.stream.LongStream;

import kgu.developers.domain.project.domain.Project;
import kgu.developers.domain.project.domain.ProjectRepository;
import kgu.developers.domain.projectApproval.domain.ProjectApproval;
import kgu.developers.domain.projectApproval.domain.ProjectApprovalRepository;
import kgu.developers.domain.team.domain.Team;
import kgu.developers.domain.team.domain.TeamRepository;
import kgu.developers.domain.teamMember.domain.TeamMember;
import kgu.developers.domain.teamMember.domain.TeamMemberRepository;
import kgu.developers.domain.topicCandidate.application.query.TopicExportQueryService;
import kgu.developers.domain.topicCandidate.domain.TopicCandidate;
import kgu.developers.domain.topicCandidate.domain.TopicCandidateRepository;
import kgu.developers.domain.topicVote.domain.TopicVote;
import kgu.developers.domain.topicVote.domain.TopicVoteRepository;
import kgu.developers.domain.user.application.query.UserQueryService;
import kgu.developers.domain.user.domain.User;
import org.junit.jupiter.api.Test;

class TopicExportQueryServiceTest {
    private final TeamRepository teams = mock(TeamRepository.class);
    private final TopicCandidateRepository candidates = mock(TopicCandidateRepository.class);
    private final TopicVoteRepository votes = mock(TopicVoteRepository.class);
    private final ProjectRepository projects = mock(ProjectRepository.class);
    private final TeamMemberRepository members = mock(TeamMemberRepository.class);
    private final ProjectApprovalRepository approvals = mock(ProjectApprovalRepository.class);
    private final UserQueryService users = mock(UserQueryService.class);
    private final TopicExportQueryService service = new TopicExportQueryService(teams, candidates, votes, projects, members, approvals, users);
    private final LocalDateTime now = LocalDateTime.of(2026,12,18,17,0);

    @Test
    void countsOnlyCurrentTeamVotesAndCurrentRevisionConsentsWithoutInferringWinner() {
        given(teams.findAllBySectionId(7L)).willReturn(List.of(team(1L)));
        given(candidates.findAllByTeamIdIn(List.of(1L))).willReturn(List.of(candidate(11L,1L),candidate(12L,1L)));
        given(members.findAllByTeamIdIn(List.of(1L))).willReturn(List.of(member("001"),member("002"),member("003")));
        given(projects.findAllByTeamIdIn(List.of(1L))).willReturn(List.of(project(11L)));
        given(votes.findAllByCandidateIdIn(List.of(11L,12L))).willReturn(List.of(
            vote(1L,1L,11L,"001"), vote(2L,1L,12L,"002"), vote(3L,1L,12L,"003"),
            vote(4L,1L,11L,"departed"), vote(5L,99L,11L,"001")));
        given(approvals.findAllByProjectIdIn(List.of(21L))).willReturn(List.of(
            approval(1L,"001",3),approval(2L,"002",2),approval(4L,"departed",3)));
        given(users.getUsersByStudentNumbersIncludingDeleted(anyList())).willReturn(List.of(
            User.builder().studentNumber("001").name("김학생").build(),
            User.builder().studentNumber("former-proposer").name("이전 제안자").deletedAt(now).build()));

        var row = service.getBySectionId(7L).get(0);

        assertThat(row.activeProjectCount()).isEqualTo(1);
        assertThat(row.votes()).hasSize(3);
        assertThat(row.candidates()).extracting(c -> c.voteCount()).containsExactly(1L,2L);
        assertThat(row.candidates()).extracting(c -> c.selected()).containsExactly(true,false);
        assertThat(row.candidates().get(0).proposerName()).isEqualTo("이전 제안자");
        assertThat(row.project().candidateStatus()).isEqualTo("후보 연결");
        assertThat(row.approvals()).hasSize(3);
        assertThat(row.approvals().get(0).id()).isEqualTo(1L);
        assertThat(row.approvals().get(1).id()).isNull();
        assertThat(row.approvals().get(2).id()).isNull();
        assertThat(row.approvals().get(0).name()).isEqualTo("김학생");
    }

    @Test
    void excludesMismatchedTeamReferences() {
        given(teams.findAllBySectionId(7L)).willReturn(List.of(team(1L)));
        given(candidates.findAllByTeamIdIn(List.of(1L))).willReturn(List.of(candidate(11L,1L)));
        given(members.findAllByTeamIdIn(List.of(1L))).willReturn(List.of(member("001")));
        given(votes.findAllByCandidateIdIn(List.of(11L))).willReturn(List.of(vote(1L,2L,11L,"001")));
        given(projects.findAllByTeamIdIn(List.of(1L))).willReturn(List.of(project(99L)));

        var row = service.getBySectionId(7L).get(0);
        assertThat(row.candidates()).hasSize(1);
        assertThat(row.votes()).isEmpty();
        assertThat(row.project().candidateId()).isEqualTo(99L);
        assertThat(row.project().candidateStatus()).isEqualTo("동일 팀의 유효 후보 확인 불가");
        assertThat(row.candidates().get(0).selected()).isFalse();
    }

    @Test
    void keepsTeamsWithoutProjectsAndDoesNotInferDirectFinalizationForNullCandidate() {
        given(teams.findAllBySectionId(7L)).willReturn(List.of(team(2L),team(1L)));
        given(projects.findAllByTeamIdIn(List.of(1L,2L))).willReturn(List.of(project(null)));
        given(members.findAllByTeamIdIn(List.of(1L,2L))).willReturn(List.of(
            TeamMember.builder().teamId(2L).userId("002").build()));
        var rows = service.getBySectionId(7L);
        assertThat(rows).extracting(r -> r.teamId()).containsExactly(1L,2L);
        assertThat(rows.get(0).project().candidateStatus()).isEqualTo("후보 연결 없음");
        assertThat(rows.get(1).project()).isNull();
        assertThat(rows.get(1).activeProjectCount()).isZero();
        assertThat(rows.get(1).approvals()).hasSize(1);
        assertThat(rows.get(1).approvals().get(0).id()).isNull();
    }

    @Test
    void duplicateActiveProjectsUseOldestInsteadOfFailing() {
        given(teams.findAllBySectionId(7L)).willReturn(List.of(team(1L)));
        Project newer = Project.builder().id(30L).teamId(1L).title("나중 프로젝트").topicCandidateId(12L).approvalStatus(kgu.developers.domain.project.domain.ApprovalStatus.APPROVED).proposalRevision(1).build();
        Project oldest = project(11L);
        given(candidates.findAllByTeamIdIn(List.of(1L))).willReturn(List.of(candidate(11L,1L),candidate(12L,1L)));
        given(members.findAllByTeamIdIn(List.of(1L))).willReturn(List.of(member("001")));
        given(approvals.findAllByProjectIdIn(List.of(21L))).willReturn(List.of(approval(1L,"001",3)));
        for (List<Project> order : List.of(List.of(newer,oldest),List.of(oldest,newer))) {
            given(projects.findAllByTeamIdIn(List.of(1L))).willReturn(order);
            var row = service.getBySectionId(7L).get(0);
            assertThat(row.project().id()).isEqualTo(21L);
            assertThat(row.project().title()).isEqualTo(oldest.getTitle());
            assertThat(row.project().status()).isEqualTo(oldest.getApprovalStatus());
            assertThat(row.activeProjectCount()).isEqualTo(2);
            assertThat(row.candidates()).extracting(c -> c.selected()).containsExactly(true,false);
            assertThat(row.approvals().get(0).id()).isEqualTo(1L);
        }
        verify(approvals,times(2)).findAllByProjectIdIn(List.of(21L));
    }

    @Test
    void emptySectionSkipsRelatedQueries() {
        assertThat(service.getBySectionId(7L)).isEmpty();
        verifyNoInteractions(candidates,votes,projects,members,approvals,users);
    }

    @Test
    void batchesTwoHundredAndFiveTeamsCandidatesAndUserNamesWithoutMissingRows() {
        given(teams.findAllBySectionId(7L)).willReturn(LongStream.rangeClosed(1,205).mapToObj(this::team).toList());
        given(candidates.findAllByTeamIdIn(anyList())).willAnswer(invocation -> {
            List<Long> ids=invocation.getArgument(0);
            assertThat(ids).hasSizeLessThanOrEqualTo(100);
            return ids.stream().flatMap(id -> LongStream.range(1,4).mapToObj(n ->
                TopicCandidate.builder().id(id*10+n).teamId(id).title("후보").description("본문")
                    .proposerUserId("proposer-"+id+"-"+n).build())).toList();
        });
        given(votes.findAllByCandidateIdIn(anyList())).willAnswer(invocation -> {
            List<Long> ids=invocation.getArgument(0);
            assertThat(ids).hasSizeLessThanOrEqualTo(100);
            return List.of();
        });
        given(users.getUsersByStudentNumbersIncludingDeleted(anyList())).willAnswer(invocation -> {
            List<String> ids=invocation.getArgument(0);
            assertThat(ids).hasSizeLessThanOrEqualTo(100);
            return List.of();
        });
        var rows=service.getBySectionId(7L);
        assertThat(rows).hasSize(205);
        assertThat(rows.get(204).candidates()).extracting(c -> c.id()).containsExactly(2051L,2052L,2053L);
    }

    private Team team(Long id) { return Team.builder().id(id).sectionId(7L).name("팀"+id).build(); }
    private TopicCandidate candidate(Long id,Long teamId) {
        return TopicCandidate.builder().id(id).teamId(teamId).title("후보"+id).description("본문")
            .proposerUserId("former-proposer").createdAt(now).updatedAt(now).build();
    }
    private TeamMember member(String userId) { return TeamMember.builder().teamId(1L).userId(userId).isLeader(userId.equals("001")).build(); }
    private Project project(Long candidateId) { return Project.builder().id(21L).teamId(1L).title("프로젝트 제목").topicCandidateId(candidateId).proposalRevision(3).build(); }
    private TopicVote vote(Long id,Long teamId,Long candidateId,String userId) {
        return TopicVote.builder().id(id).teamId(teamId).candidateId(candidateId).voterUserId(userId).createdAt(now).updatedAt(now).build();
    }
    private ProjectApproval approval(Long id,String userId,long revision) {
        return ProjectApproval.builder().id(id).projectId(21L).userId(userId).proposalRevision(revision).approvedAt(now).build();
    }
}
