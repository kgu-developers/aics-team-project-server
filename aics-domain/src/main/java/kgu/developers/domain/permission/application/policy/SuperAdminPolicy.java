package kgu.developers.domain.permission.application.policy;

import kgu.developers.domain.permission.domain.AccessRule;
import kgu.developers.domain.user.domain.User;
import kgu.developers.domain.user.domain.UserGlobalRole;
import kgu.developers.domain.user.domain.UserRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

@Component
@RequiredArgsConstructor
public class SuperAdminPolicy {
    private final UserRepository userRepository;

    public AccessRule isSuperAdmin() {
        return context ->
                userRepository.findByStudentNumber(context.userId())
                    .map(User::getGlobalRole)
                    .filter(role -> role == UserGlobalRole.SUPER_ADMIN)
                    .isPresent();
    }
}
