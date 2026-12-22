package kgu.developers.domain.team.application.query;

import java.time.LocalDateTime;
import java.util.List;
import kgu.developers.domain.team.domain.Status;

public record TeamExportData(Long sectionId, Long teamId, String teamName, Status status,
        String kickoffRule, String meetingSchedule, LocalDateTime createdAt, LocalDateTime updatedAt,
        List<Member> members) {
    public record Member(Long id, String studentNumber, String name, String major, String grade,
            String email, String phone, boolean leader, String projectRole, String enrollmentRole,
            String enrollmentStatus, String userStatus, LocalDateTime createdAt, LocalDateTime updatedAt) { }
}
