package student.application.query;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.*;
import java.util.List;
import java.util.Optional;
import java.util.stream.IntStream;
import kgu.developers.domain.enrollment.application.query.StudentExportQueryService;
import kgu.developers.domain.enrollment.domain.*;
import kgu.developers.domain.section.domain.SectionRepository;
import kgu.developers.domain.user.domain.*;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.*;
import org.mockito.junit.jupiter.MockitoExtension;
@ExtendWith(MockitoExtension.class)
class StudentExportQueryServiceTest {
 @Mock EnrollmentRepository enrollments; @Mock SectionRepository sections; @Mock UserRepository users; @InjectMocks StudentExportQueryService query;
 @Test void exportsSectionEnrollmentsWithActiveUsersSortedAndPreservesRoleStatus() {
  given(sections.findById(7L)).willReturn(Optional.of(org.mockito.Mockito.mock(kgu.developers.domain.section.domain.SectionDetail.class)));
  given(enrollments.findAllBySectionId(7L)).willReturn(List.of(enrollment("002",Role.ASSISTANT,Status.WITHDRAWN),enrollment("001",Role.STUDENT,Status.ACTIVE),enrollment("003",Role.STUDENT,Status.ACTIVE)));
  given(users.findAllByStudentNumberIn(anyList())).willReturn(List.of(User.builder().studentNumber("002").name("조교").email("a@x").phone("+8210").major("컴공").build(),User.builder().studentNumber("001").name("학생").email("b@x").phone("010").build()));
  var rows=query.getBySectionId(7L);
  assertThat(rows).extracting(r->r.studentNumber()).containsExactly("001","002");
  assertThat(rows.get(0).status()).isEqualTo(Status.ACTIVE);
  assertThat(rows.get(1).role()).isEqualTo(Role.ASSISTANT);
  assertThat(rows.get(1).status()).isEqualTo(Status.WITHDRAWN);
  assertThat(rows.get(1).phone()).isEqualTo("+8210");
 }
 @Test void batchesUsers() {
  given(sections.findById(7L)).willReturn(Optional.of(org.mockito.Mockito.mock(kgu.developers.domain.section.domain.SectionDetail.class)));
  given(enrollments.findAllBySectionId(7L)).willReturn(IntStream.range(0,205).mapToObj(i->enrollment("%03d".formatted(i),Role.STUDENT,Status.ACTIVE)).toList());
  given(users.findAllByStudentNumberIn(anyList())).willAnswer(c->{ List<String> ids=c.getArgument(0); return ids.stream().map(id->User.builder().studentNumber(id).build()).toList(); });
  assertThat(query.getBySectionId(7L)).hasSize(205);
  verify(users,times(3)).findAllByStudentNumberIn(anyList());
 }
 private static Enrollment enrollment(String id,Role role,Status status){return Enrollment.builder().id(Long.parseLong(id)).sectionId(7L).userId(id).role(role).status(status).grade("3").build();}
}
