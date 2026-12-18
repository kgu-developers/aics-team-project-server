package kgu.developers.domain.enrollment.application.query;
import kgu.developers.domain.enrollment.domain.Role;
import kgu.developers.domain.enrollment.domain.Status;
import java.time.LocalDateTime;
public record StudentExportData(Long sectionId, Long enrollmentId, String studentNumber, String name, String email,
        String phone, String major, Role role, Status status, LocalDateTime createdAt) { }
