package kgu.developers.domain.permission.application.policy;

import kgu.developers.domain.permission.domain.AccessRule;
import kgu.developers.domain.enrollment.domain.Enrollment;
import kgu.developers.domain.enrollment.domain.EnrollmentRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

@Component
@RequiredArgsConstructor
public class AssistantPolicy {
    private final EnrollmentRepository enrollmentRepository;
    
    public AccessRule isSectionAssistant() {
        return context ->
                enrollmentRepository.findBySectionIdAndUserId(
                    context.sectionId(),
                    context.userId()
                )
                .filter(Enrollment::isActiveAssistant)
                .isPresent();
    }
}