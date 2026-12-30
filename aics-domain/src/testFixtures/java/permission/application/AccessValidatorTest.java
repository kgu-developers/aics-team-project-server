package permission.application;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.verifyNoMoreInteractions;

import java.util.function.Supplier;

import kgu.developers.domain.permission.application.AccessValidator;
import kgu.developers.domain.permission.domain.AccessContext;
import kgu.developers.domain.permission.domain.AccessRule;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

@ExtendWith(MockitoExtension.class)
class AccessValidatorTest {
    private final AccessContext context = AccessContext.ofSection("202699999", 1L);
    private final AccessValidator validator = new AccessValidator();

    @Mock private AccessRule rule;
    @Mock private Supplier<RuntimeException> exceptionSupplier;

    @Test
    void allowsMatchingRuleWithoutCreatingException() {
        given(rule.matches(context)).willReturn(true);

        assertThatCode(() -> validator.validate(context, rule, exceptionSupplier)).doesNotThrowAnyException();

        verify(rule).matches(context);
        verifyNoMoreInteractions(rule);
        verifyNoInteractions(exceptionSupplier);
    }

    @Test
    void throwsSuppliedExceptionWhenDenied() {
        RuntimeException denied = new IllegalArgumentException("access denied");
        given(rule.matches(context)).willReturn(false);
        given(exceptionSupplier.get()).willReturn(denied);

        assertThatThrownBy(() -> validator.validate(context, rule, exceptionSupplier)).isSameAs(denied);

        verify(rule).matches(context);
        verify(exceptionSupplier).get();
        verifyNoMoreInteractions(rule, exceptionSupplier);
    }

    @ParameterizedTest
    @ValueSource(booleans = {false, true})
    void reportsAccessWithoutThrowingOnDenial(boolean allowed) {
        given(rule.matches(context)).willReturn(allowed);

        assertThat(validator.hasAccess(context, rule)).isEqualTo(allowed);

        verify(rule).matches(context);
        verifyNoMoreInteractions(rule);
    }

    @Test
    void preservesRuleFailureInsteadOfReplacingItWithAccessDenied() {
        RuntimeException failure = new IllegalStateException("lookup failed");
        given(rule.matches(context)).willThrow(failure);

        assertThatThrownBy(() -> validator.validate(context, rule, exceptionSupplier)).isSameAs(failure);
        assertThatThrownBy(() -> validator.hasAccess(context, rule)).isSameAs(failure);
        verifyNoInteractions(exceptionSupplier);
    }
}
