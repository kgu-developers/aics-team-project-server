package permission.application;

import static org.assertj.core.api.Assertions.assertThat;

import kgu.developers.domain.permission.application.policy.BusinessGroupPolicy;
import kgu.developers.domain.permission.application.policy.ExpertPolicy;
import kgu.developers.domain.permission.domain.AccessContext;
import org.junit.jupiter.api.Test;

class UnconfiguredPolicyTest {
    private final AccessContext context = AccessContext.ofForm("202699999", 1L, 10L, 100L);

    @Test
    void deniesExpertAccessUntilPermissionsAreDefined() {
        ExpertPolicy policy = new ExpertPolicy();

        assertThat(policy.canReadForm().matches(context)).isFalse();
        assertThat(policy.canDownloadForm().matches(context)).isFalse();
    }

    @Test
    void deniesBusinessGroupAccessUntilPermissionsAreDefined() {
        BusinessGroupPolicy policy = new BusinessGroupPolicy();

        assertThat(policy.canReadForm().matches(context)).isFalse();
        assertThat(policy.canEvaluateForm().matches(context)).isFalse();
    }
}
