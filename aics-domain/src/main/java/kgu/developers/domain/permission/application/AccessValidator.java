package kgu.developers.domain.permission.application;

import kgu.developers.domain.permission.domain.AccessRule;
import kgu.developers.domain.permission.domain.AccessContext;
import org.springframework.stereotype.Component;

import java.util.function.Supplier;

@Component
public class AccessValidator {
    public void validate(AccessContext context, AccessRule rule, Supplier<? extends RuntimeException> exceptionSupplier) {
        if (!rule.matches(context)) {
            throw exceptionSupplier.get();
        }
    }

    public boolean hasAccess(AccessContext context, AccessRule rule) {
        return rule.matches(context);
    }
}
