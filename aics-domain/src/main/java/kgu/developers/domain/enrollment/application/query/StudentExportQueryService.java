package kgu.developers.domain.enrollment.application.query;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import kgu.developers.domain.enrollment.domain.Enrollment;
import kgu.developers.domain.enrollment.domain.EnrollmentRepository;
import kgu.developers.domain.user.application.query.UserQueryService;
import kgu.developers.domain.user.domain.User;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class StudentExportQueryService {
    private static final int BATCH_SIZE = 100;
    private final EnrollmentRepository enrollmentRepository;
    private final UserQueryService userQueryService;

    // 분반 존재·담당권은 SectionExportFacade가 같은 트랜잭션에서 확인한다. 수강 목록은 학번순으로 조회된다.
    public List<StudentExportData> getBySectionId(Long sectionId) {
        List<Enrollment> enrollments = enrollmentRepository.findAllBySectionId(sectionId);
        List<String> userIds = enrollments.stream().map(Enrollment::getUserId).distinct().toList();
        Map<String, User> users = new HashMap<>();
        for (int start = 0; start < userIds.size(); start += BATCH_SIZE) {
            userQueryService.getUsersByStudentNumbersIncludingDeleted(userIds.subList(start, Math.min(start + BATCH_SIZE, userIds.size())))
                .forEach(user -> users.put(user.getStudentNumber(), user));
        }
        return enrollments.stream().map(enrollment -> {
            User user = users.get(enrollment.getUserId());
            return new StudentExportData(sectionId, enrollment.getId(), enrollment.getUserId(), user == null ? null : user.getName(),
                user == null ? null : user.getEmail(), user == null ? null : user.getPhone(),
                user == null ? null : user.getMajor(), enrollment.getGrade(), enrollment.getRole(), enrollment.getStatus(),
                enrollment.getCreatedAt());
        }).toList();
    }
}
