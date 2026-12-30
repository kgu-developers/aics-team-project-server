package kgu.developers.domain.permission.application.policy;

import kgu.developers.domain.permission.domain.AccessRule;
import kgu.developers.domain.enrollment.domain.Enrollment;
import kgu.developers.domain.enrollment.domain.EnrollmentRepository;
import kgu.developers.domain.teamMember.domain.TeamMember;
import kgu.developers.domain.teamMember.domain.TeamMemberRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

@Component
@RequiredArgsConstructor
public class StudentPolicy {
    private final EnrollmentRepository enrollmentRepository;
    private final TeamMemberRepository teamMemberRepository;

    public AccessRule isEnrolledStudent() {
        return context ->
                enrollmentRepository.findBySectionIdAndUserId(
                    context.sectionId(),
                    context.userId()
                )
                .filter(Enrollment::isActiveStudent)
                .isPresent();
    }

    public AccessRule isTeamMember() {
        return context ->
                teamMemberRepository.findActiveBySectionIdAndUserId(
                    context.sectionId(),
                    context.userId()
                ).isPresent();
    }

    public AccessRule isTeamLeader() {
        return context ->
                teamMemberRepository.findActiveBySectionIdAndUserId(
                    context.sectionId(),
                    context.userId()
                )
                .filter(TeamMember::isLeader)
                .isPresent();
    }
}
