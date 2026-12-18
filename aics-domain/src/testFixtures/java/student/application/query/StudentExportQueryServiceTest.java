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
import kgu.developers.domain.user.domain.User;
import kgu.developers.domain.user.domain.UserRepository;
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
    private UserRepository users;

    @InjectMocks
    private StudentExportQueryService query;

    @Test
    void exportsEnrollmentsOfActiveUsersInRepositoryOrderAndPreservesRoleStatus() {
        given(enrollments.findAllBySectionId(7L)).willReturn(List.of(
            enrollment("001", Role.STUDENT, Status.ACTIVE),
            enrollment("002", Role.ASSISTANT, Status.WITHDRAWN),
            enrollment("003", Role.STUDENT, Status.ACTIVE)));
        given(users.findAllByStudentNumberIn(anyList())).willReturn(List.of(
            User.builder().studentNumber("002").name("조교").email("a@x").phone("+8210").major("컴공").build(),
            User.builder().studentNumber("001").name("학생").email("b@x").phone("010").build()));

        List<StudentExportData> rows = query.getBySectionId(7L);

        assertThat(rows).extracting(StudentExportData::studentNumber).containsExactly("001", "002");
        assertThat(rows.get(0).status()).isEqualTo(Status.ACTIVE);
        assertThat(rows.get(1).role()).isEqualTo(Role.ASSISTANT);
        assertThat(rows.get(1).status()).isEqualTo(Status.WITHDRAWN);
        assertThat(rows.get(1).phone()).isEqualTo("+8210");
    }

    @Test
    void emptyRosterSkipsUserQuery() {
        given(enrollments.findAllBySectionId(7L)).willReturn(List.of());

        assertThat(query.getBySectionId(7L)).isEmpty();
        verify(users, times(0)).findAllByStudentNumberIn(anyList());
    }

    @Test
    void batchesUsers() {
        given(enrollments.findAllBySectionId(7L)).willReturn(IntStream.range(0, 205)
            .mapToObj(i -> enrollment("%03d".formatted(i), Role.STUDENT, Status.ACTIVE)).toList());
        given(users.findAllByStudentNumberIn(anyList())).willAnswer(invocation -> {
            List<String> ids = invocation.getArgument(0);
            return ids.stream().map(id -> User.builder().studentNumber(id).build()).toList();
        });

        assertThat(query.getBySectionId(7L)).hasSize(205);
        verify(users, times(3)).findAllByStudentNumberIn(anyList());
    }

    private static Enrollment enrollment(String userId, Role role, Status status) {
        return Enrollment.builder().id(Long.parseLong(userId)).sectionId(7L).userId(userId)
            .role(role).status(status).grade("3").build();
    }
}
