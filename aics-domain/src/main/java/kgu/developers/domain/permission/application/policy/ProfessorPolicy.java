package kgu.developers.domain.permission.application.policy;

import kgu.developers.domain.permission.domain.AccessRule;
import kgu.developers.domain.section.domain.SectionRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

@Component
@RequiredArgsConstructor
public class ProfessorPolicy {
    private final SectionRepository sectionRepository;

    public AccessRule isSectionProfessor() {
        return context ->
                sectionRepository.existsActiveByIdAndProfessorId(
                    context.sectionId(),
                    context.userId()
                );
    }
}