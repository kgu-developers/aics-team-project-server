package permission.application;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.verifyNoInteractions;

import java.util.Optional;

import kgu.developers.domain.enrollment.domain.EnrollmentRepository;
import kgu.developers.domain.permission.application.policy.StudentPolicy;
import kgu.developers.domain.permission.domain.AccessContext;
import kgu.developers.domain.teamMember.domain.TeamMember;
import kgu.developers.domain.teamMember.domain.TeamMemberRepository;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

@ExtendWith(MockitoExtension.class)
class StudentPolicyTest {
    private static final String USER_ID = "202699999";
    private static final Long SECTION_ID = 1L;
    private static final Long TEAM_ID = 10L;

    @Mock private EnrollmentRepository enrollmentRepository;
    @Mock private TeamMemberRepository teamMemberRepository;
    @InjectMocks private StudentPolicy policy;

    @ParameterizedTest
    @ValueSource(booleans = {false, true})
    void allowsOwnTeamMemberAndRequiresLeaderForLeaderRule(boolean leader) {
        given(teamMemberRepository.findActiveBySectionIdAndUserId(SECTION_ID, USER_ID))
                .willReturn(Optional.of(TeamMember.create(TEAM_ID, USER_ID, leader, null)));

        AccessContext context = AccessContext.ofTeam(USER_ID, SECTION_ID, TEAM_ID);

        assertThat(policy.isTeamMember().matches(context)).isTrue();
        assertThat(policy.isTeamLeader().matches(context)).isEqualTo(leader);
    }

    @ParameterizedTest
    @ValueSource(booleans = {false, true})
    void deniesAnotherTeamsFormEvenInSameSection(boolean leader) {
        given(teamMemberRepository.findActiveBySectionIdAndUserId(SECTION_ID, USER_ID))
                .willReturn(Optional.of(TeamMember.create(TEAM_ID, USER_ID, leader, null)));

        AccessContext context = AccessContext.ofForm(USER_ID, SECTION_ID, 20L, 100L);

        assertThat(policy.isTeamMember().matches(context)).isFalse();
        assertThat(policy.isTeamLeader().matches(context)).isFalse();
    }

    @Test
    void deniesMissingMembership() {
        given(teamMemberRepository.findActiveBySectionIdAndUserId(SECTION_ID, USER_ID))
                .willReturn(Optional.empty());

        AccessContext context = AccessContext.ofTeam(USER_ID, SECTION_ID, TEAM_ID);

        assertThat(policy.isTeamMember().matches(context)).isFalse();
        assertThat(policy.isTeamLeader().matches(context)).isFalse();
    }

    @Test
    void deniesMembershipFromAnotherSection() {
        given(teamMemberRepository.findActiveBySectionIdAndUserId(2L, USER_ID))
                .willReturn(Optional.empty());

        AccessContext context = AccessContext.ofTeam(USER_ID, 2L, TEAM_ID);

        assertThat(policy.isTeamMember().matches(context)).isFalse();
        assertThat(policy.isTeamLeader().matches(context)).isFalse();
    }

    @Test
    void deniesMissingTargetTeamWithoutQueryingMembership() {
        AccessContext context = AccessContext.ofSection(USER_ID, SECTION_ID);

        assertThat(policy.isTeamMember().matches(context)).isFalse();
        assertThat(policy.isTeamLeader().matches(context)).isFalse();
        verifyNoInteractions(teamMemberRepository);
    }

    @Test
    void allowsOwnTeamsForm() {
        given(teamMemberRepository.findActiveBySectionIdAndUserId(SECTION_ID, USER_ID))
                .willReturn(Optional.of(TeamMember.create(TEAM_ID, USER_ID, true, null)));

        AccessContext context = AccessContext.ofForm(USER_ID, SECTION_ID, TEAM_ID, 100L);

        assertThat(context.formId()).isEqualTo(100L);
        assertThat(policy.isTeamMember().matches(context)).isTrue();
        assertThat(policy.isTeamLeader().matches(context)).isTrue();
    }
}
