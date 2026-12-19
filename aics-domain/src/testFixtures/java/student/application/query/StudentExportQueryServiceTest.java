package student.application.query;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;

import java.util.List;
import java.util.stream.IntStream;
import kgu.developers.domain.enrollment.application.query.StudentExportData;
import kgu.developers.domain.enrollment.application.query.StudentExportQueryService;
import kgu.developers.domain.enrollment.domain.Enrollment;
import kgu.developers.domain.enrollment.domain.EnrollmentRepository;
import kgu.developers.domain.enrollment.domain.Role;
import kgu.developers.domain.enrollment.domain.Status;
import kgu.developers.domain.user.application.query.UserQueryService;
import kgu.developers.domain.user.domain.User;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

@ExtendWith(MockitoExtension.class)
class StudentExportQueryServiceTest {
    @Mock
    private EnrollmentRepository enrollments;

    @Mock
    private UserQueryService users;

    @InjectMocks
    private StudentExportQueryService query;

    @Test
    void exportsEnrollmentsIncludingDeletedAndMissingUsersInRepositoryOrderAndPreservesRoleStatus() {
        User deletedUser = User.builder().studentNumber("002").name("조교").email("a@x")
            .phone("+8210").major("컴공").build();
        deletedUser.delete();
        given(enrollments.findAllBySectionId(7L)).willReturn(List.of(
            enrollment("001", Role.STUDENT, Status.ACTIVE),
            enrollment("002", Role.ASSISTANT, Status.WITHDRAWN),
            enrollment("003", Role.STUDENT, Status.ACTIVE)));
        given(users.getUsersByStudentNumbersIncludingDeleted(List.of("001", "002", "003"))).willReturn(List.of(
            deletedUser,
            User.builder().studentNumber("001").name("학생").email("b@x").phone("010").build()));

        List<StudentExportData> rows = query.getBySectionId(7L);

        assertThat(rows).extracting(StudentExportData::studentNumber).containsExactly("001", "002", "003");
        assertThat(rows).extracting(StudentExportData::grade).containsExactly("3", "3", "3");
        assertThat(rows.get(0).status()).isEqualTo(Status.ACTIVE);
        assertThat(rows.get(1).role()).isEqualTo(Role.ASSISTANT);
        assertThat(rows.get(1).status()).isEqualTo(Status.WITHDRAWN);
        assertThat(rows.get(1).phone()).isEqualTo("+8210");
        assertThat(rows.get(1).name()).isEqualTo("조교");
        assertThat(rows.get(1).email()).isEqualTo("a@x");
        assertThat(rows.get(1).major()).isEqualTo("컴공");
        assertThat(rows.get(2)).isEqualTo(new StudentExportData(7L, 3L, "003", null, null, null, null, "3",
            Role.STUDENT, Status.ACTIVE, null));
    }

    @Test
    void missingGradeRemainsNullWithOrWithoutUser() {
        given(enrollments.findAllBySectionId(7L)).willReturn(List.of(
            Enrollment.create(7L, "001", Role.STUDENT, Status.ACTIVE),
            Enrollment.create(7L, "002", Role.STUDENT, Status.WITHDRAWN)));
        given(users.getUsersByStudentNumbersIncludingDeleted(List.of("001", "002")))
            .willReturn(List.of(User.builder().studentNumber("001").name("학생").build()));

        List<StudentExportData> rows = query.getBySectionId(7L);

        assertThat(rows).extracting(StudentExportData::grade).containsExactly(null, null);
        assertThat(rows).extracting(StudentExportData::studentNumber).containsExactly("001", "002");
    }

    @Test
    void emptyRosterSkipsUserQuery() {
        given(enrollments.findAllBySectionId(7L)).willReturn(List.of());

        assertThat(query.getBySectionId(7L)).isEmpty();
        verify(users, times(0)).getUsersByStudentNumbersIncludingDeleted(anyList());
    }

    @Test
    void batchesUsers() {
        given(enrollments.findAllBySectionId(7L)).willReturn(IntStream.range(0, 205)
            .mapToObj(i -> enrollment("%03d".formatted(i), Role.STUDENT, Status.ACTIVE)).toList());
        given(users.getUsersByStudentNumbersIncludingDeleted(anyList())).willAnswer(invocation -> {
            List<String> ids = invocation.getArgument(0);
            return ids.stream().map(id -> User.builder().studentNumber(id).build()).toList();
        });

        assertThat(query.getBySectionId(7L)).hasSize(205);
        verify(users, times(3)).getUsersByStudentNumbersIncludingDeleted(anyList());
    }

    private static Enrollment enrollment(String userId, Role role, Status status) {
        return Enrollment.builder().id(Long.parseLong(userId)).sectionId(7L).userId(userId)
            .role(role).status(status).grade("3").build();
    }
}
