package kgu.developers.domain.enrollment.application.query;

import java.time.LocalDateTime;
import kgu.developers.domain.enrollment.domain.Role;
import kgu.developers.domain.enrollment.domain.Status;

public record StudentExportData(Long sectionId, Long enrollmentId, String studentNumber, String name, String email,
        String phone, String major, String grade, Role role, Status status, LocalDateTime createdAt) { }
