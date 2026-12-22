package team.application.query;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.*;

import java.time.LocalDateTime;
import java.util.List;
import java.util.stream.LongStream;
import kgu.developers.domain.team.application.query.TeamExportQueryService;
import kgu.developers.domain.team.domain.Team;
import kgu.developers.domain.team.domain.TeamRepository;
import kgu.developers.domain.teamMember.domain.TeamMember;
import kgu.developers.domain.teamMember.domain.TeamMemberRepository;
import kgu.developers.domain.enrollment.domain.*;
import kgu.developers.domain.user.application.query.UserQueryService;
import kgu.developers.domain.user.domain.User;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.*;
import org.mockito.junit.jupiter.MockitoExtension;

@ExtendWith(MockitoExtension.class)
class TeamExportQueryServiceTest {
    @Mock TeamRepository teams;
    @Mock TeamMemberRepository members;
    @Mock UserQueryService users;
    @Mock EnrollmentRepository enrollments;
    @InjectMocks TeamExportQueryService query;

    @Test
    void preservesMembershipEvenWhenUserOrEnrollmentIsMissingOrWithdrawn() {
        given(teams.findAllBySectionId(7L)).willReturn(List.of(team(2), team(1)));
        given(members.findAllByTeamIdIn(List.of(1L,2L))).willReturn(List.of(
            member(3,"003",false),member(2,"002",true),member(1,"001",true),member(4,"004",false)));
        given(users.getUsersByStudentNumbersIncludingDeleted(anyList())).willReturn(List.of(
            User.builder().studentNumber("001").name("학생").email("a@test.invalid").phone("01012345678").major("컴공").build(),
            User.builder().studentNumber("002").name("탈퇴회원").email("b@test.invalid").phone("+821011112222").deletedAt(LocalDateTime.now()).build(),
            User.builder().studentNumber("004").name("수강정보없음").build()));
        given(enrollments.findAllBySectionId(7L)).willReturn(List.of(
            Enrollment.builder().sectionId(7L).userId("001").grade("3").role(Role.STUDENT).status(Status.ACTIVE).build(),
            Enrollment.builder().sectionId(7L).userId("002").grade("4").role(Role.ASSISTANT).status(Status.WITHDRAWN).build()));

        var data=query.getBySectionId(7L);
        assertThat(data).extracting(row -> row.teamId()).containsExactly(1L,2L);
        var roster=data.get(0).members();
        assertThat(roster).extracting(row -> row.studentNumber()).containsExactly("001","002","003","004");
        assertThat(roster.get(0).email()).isEqualTo("a@test.invalid");
        assertThat(roster.get(0).phone()).isEqualTo("01012345678");
        assertThat(roster.get(0).grade()).isEqualTo("3");
        assertThat(roster.get(0).userStatus()).isEqualTo("활성");
        assertThat(roster.get(1).userStatus()).isEqualTo("탈퇴");
        assertThat(roster.get(1).name()).isEqualTo("탈퇴회원");
        assertThat(roster.get(1).email()).isEqualTo("b@test.invalid");
        assertThat(roster.get(1).phone()).isEqualTo("+821011112222");
        assertThat(roster.get(1).enrollmentRole()).isEqualTo("ASSISTANT");
        assertThat(roster.get(1).enrollmentStatus()).isEqualTo("WITHDRAWN");
        assertThat(roster.get(2).userStatus()).isEqualTo("회원 정보 없음");
        assertThat(roster.get(2).name()).isEmpty();
        assertThat(roster.get(2).major()).isEmpty();
        assertThat(roster.get(2).email()).isEmpty();
        assertThat(roster.get(2).phone()).isEmpty();
        assertThat(roster.get(3).grade()).isEmpty();
        assertThat(roster.get(3).enrollmentRole()).isEqualTo("수강 정보 없음");
        assertThat(roster.get(3).enrollmentStatus()).isEqualTo("수강 정보 없음");
        assertThat(data.get(1).members()).isEmpty();
        verify(enrollments).findAllBySectionId(7L);
        verifyNoMoreInteractions(enrollments);
    }

    @Test
    void batches205TeamsAndDistinctUsersWithoutPerTeamQueries() {
        given(teams.findAllBySectionId(7L)).willReturn(LongStream.rangeClosed(1,205).mapToObj(TeamExportQueryServiceTest::team).toList());
        given(members.findAllByTeamIdIn(anyList())).willAnswer(call -> {
            List<Long> ids=call.getArgument(0);
            return ids.stream().map(id -> TeamMember.builder().id(id).teamId(id).userId("%04d".formatted(id)).build()).toList();
        });
        given(users.getUsersByStudentNumbersIncludingDeleted(anyList())).willReturn(List.of());
        given(enrollments.findAllBySectionId(7L)).willReturn(List.of());
        var data=query.getBySectionId(7L);
        assertThat(data).hasSize(205);
        assertThat(data.stream().flatMap(row -> row.members().stream())).hasSize(205);
        var batches=ArgumentCaptor.forClass(List.class);
        verify(members,times(3)).findAllByTeamIdIn(batches.capture());
        assertThat(batches.getAllValues()).extracting(List::size).containsExactly(100,100,5);
        verify(users,times(3)).getUsersByStudentNumbersIncludingDeleted(batches.capture());
        verify(enrollments).findAllBySectionId(7L);
        verifyNoMoreInteractions(teams,members,users,enrollments);
    }

    @Test
    void emptySectionSkipsAllDependentQueries() {
        given(teams.findAllBySectionId(7L)).willReturn(List.of());
        assertThat(query.getBySectionId(7L)).isEmpty();
        verifyNoInteractions(members,users,enrollments);
    }

    @Test
    void memberlessTeamSkipsMetadataQueries() {
        given(teams.findAllBySectionId(7L)).willReturn(List.of(team(1)));
        given(members.findAllByTeamIdIn(List.of(1L))).willReturn(List.of());
        assertThat(query.getBySectionId(7L).get(0).members()).isEmpty();
        verifyNoInteractions(users,enrollments);
    }

    private static Team team(long id) { return Team.builder().id(id).sectionId(7L).name("팀"+id).build(); }
    private static TeamMember member(long id,String user,boolean leader) {
        return TeamMember.builder().id(id).teamId(1L).userId(user).isLeader(leader).projectRole("개발").build();
    }
}
