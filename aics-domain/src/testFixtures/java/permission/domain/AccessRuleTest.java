package permission.domain;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.concurrent.atomic.AtomicInteger;

import kgu.developers.domain.permission.domain.AccessContext;
import kgu.developers.domain.permission.domain.AccessRule;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

class AccessRuleTest {
    private final AccessContext context = AccessContext.ofForm("202699999", 1L, 10L, 100L);

    @ParameterizedTest
    @CsvSource({
            "false, false, false, 0",
            "false, true, false, 0",
            "true, false, false, 1",
            "true, true, true, 1"
    })
    void andRequiresBothRulesAndShortCircuits(boolean left, boolean right, boolean expected, int expectedCalls) {
        AtomicInteger calls = new AtomicInteger();
        AccessRule first = received -> {
            assertThat(received).isSameAs(context);
            return left;
        };
        AccessRule second = received -> {
            assertThat(received).isSameAs(context);
            calls.incrementAndGet();
            return right;
        };

        assertThat(first.and(second).matches(context)).isEqualTo(expected);
        assertThat(calls.get()).isEqualTo(expectedCalls);
    }

    @ParameterizedTest
    @CsvSource({
            "false, false, false, 1",
            "false, true, true, 1",
            "true, false, true, 0",
            "true, true, true, 0"
    })
    void orAllowsEitherRuleAndShortCircuits(boolean left, boolean right, boolean expected, int expectedCalls) {
        AtomicInteger calls = new AtomicInteger();
        AccessRule first = received -> {
            assertThat(received).isSameAs(context);
            return left;
        };
        AccessRule second = received -> {
            assertThat(received).isSameAs(context);
            calls.incrementAndGet();
            return right;
        };

        assertThat(first.or(second).matches(context)).isEqualTo(expected);
        assertThat(calls.get()).isEqualTo(expectedCalls);
    }

    @ParameterizedTest
    @ValueSource(booleans = {false, true})
    void notReversesRuleResult(boolean allowed) {
        AccessRule rule = received -> {
            assertThat(received).isSameAs(context);
            return allowed;
        };

        assertThat(rule.not().matches(context)).isEqualTo(!allowed);
    }

    @Test
    void propagatesLookupFailuresInsteadOfGrantingAccess() {
        RuntimeException failure = new IllegalStateException("lookup failed");
        AccessRule broken = received -> { throw failure; };
        AccessRule allowed = received -> true;

        assertThatThrownBy(() -> broken.or(allowed).matches(context)).isSameAs(failure);
        assertThatThrownBy(() -> allowed.and(broken).matches(context)).isSameAs(failure);
        assertThatThrownBy(() -> broken.not().matches(context)).isSameAs(failure);
    }
}
