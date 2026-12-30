package permission.application;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.BDDMockito.given;

import java.util.Optional;

import kgu.developers.domain.enrollment.domain.Enrollment;
import kgu.developers.domain.enrollment.domain.EnrollmentRepository;
import kgu.developers.domain.enrollment.domain.Role;
import kgu.developers.domain.enrollment.domain.Status;
import kgu.developers.domain.permission.application.policy.AssistantPolicy;
import kgu.developers.domain.permission.application.policy.ProfessorPolicy;
import kgu.developers.domain.permission.application.policy.StudentPolicy;
import kgu.developers.domain.permission.application.policy.SuperAdminPolicy;
import kgu.developers.domain.permission.domain.AccessContext;
import kgu.developers.domain.section.domain.SectionRepository;
import kgu.developers.domain.teamMember.domain.TeamMemberRepository;
import kgu.developers.domain.user.domain.User;
import kgu.developers.domain.user.domain.UserGlobalRole;
import kgu.developers.domain.user.domain.UserRepository;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

@ExtendWith(MockitoExtension.class)
class RolePolicyTest {
    private static final String USER_ID = "202699999";
    private static final Long SECTION_ID = 1L;
    private final AccessContext context = AccessContext.ofSection(USER_ID, SECTION_ID);

    @Mock private EnrollmentRepository enrollments;
    @Mock private TeamMemberRepository members;
    @Mock private SectionRepository sections;
    @Mock private UserRepository users;

    @ParameterizedTest
    @CsvSource({
            "STUDENT, ACTIVE, true, false",
            "STUDENT, WITHDRAWN, false, false",
            "ASSISTANT, ACTIVE, false, true",
            "ASSISTANT, WITHDRAWN, false, false"
    })
    void requiresActiveEnrollmentWithMatchingRole(Role role, Status status, boolean student, boolean assistant) {
        given(enrollments.findBySectionIdAndUserId(SECTION_ID, USER_ID))
                .willReturn(Optional.of(Enrollment.create(SECTION_ID, USER_ID, role, status)));

        assertThat(new StudentPolicy(enrollments, members).isEnrolledStudent().matches(context)).isEqualTo(student);
        assertThat(new AssistantPolicy(enrollments).isSectionAssistant().matches(context)).isEqualTo(assistant);
    }

    @Test
    void deniesMissingEnrollmentForStudentsAndAssistants() {
        given(enrollments.findBySectionIdAndUserId(SECTION_ID, USER_ID)).willReturn(Optional.empty());

        assertThat(new StudentPolicy(enrollments, members).isEnrolledStudent().matches(context)).isFalse();
        assertThat(new AssistantPolicy(enrollments).isSectionAssistant().matches(context)).isFalse();
    }

    @ParameterizedTest
    @ValueSource(booleans = {false, true})
    void requiresActiveSectionOwnedByProfessor(boolean ownsSection) {
        given(sections.existsActiveByIdAndProfessorId(SECTION_ID, USER_ID)).willReturn(ownsSection);

        assertThat(new ProfessorPolicy(sections).isSectionProfessor().matches(context)).isEqualTo(ownsSection);
    }

    @ParameterizedTest
    @EnumSource(UserGlobalRole.class)
    void grantsSuperAdminAccessOnlyForSuperAdminRole(UserGlobalRole role) {
        given(users.findByStudentNumber(USER_ID))
                .willReturn(Optional.of(User.builder().studentNumber(USER_ID).globalRole(role).build()));

        assertThat(new SuperAdminPolicy(users).isSuperAdmin().matches(context))
                .isEqualTo(role == UserGlobalRole.SUPER_ADMIN);
    }

    @Test
    void deniesMissingSuperAdminAccount() {
        given(users.findByStudentNumber(USER_ID)).willReturn(Optional.empty());

        assertThat(new SuperAdminPolicy(users).isSuperAdmin().matches(context)).isFalse();
    }

    @Test
    void deniesUserWithoutGlobalRole() {
        given(users.findByStudentNumber(USER_ID))
                .willReturn(Optional.of(User.builder().studentNumber(USER_ID).build()));

        assertThat(new SuperAdminPolicy(users).isSuperAdmin().matches(context)).isFalse();
    }
}
