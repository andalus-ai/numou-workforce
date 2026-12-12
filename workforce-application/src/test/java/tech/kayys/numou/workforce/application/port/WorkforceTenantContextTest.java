package tech.kayys.numou.workforce.application.port;

import org.junit.jupiter.api.Test;
import tech.kayys.numou.foundation.domain.tenant.TenantId;

import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;

class WorkforceTenantContextTest {

    @Test
    void requiresVerifiedTenantAndActor() {
        assertThatNullPointerException()
                .isThrownBy(() -> new WorkforceTenantContext(null, UUID.randomUUID()))
                .withMessage("tenantId cannot be null");
        assertThatNullPointerException()
                .isThrownBy(() -> new WorkforceTenantContext(TenantId.generate(), null))
                .withMessage("actorId cannot be null");
    }

    @Test
    void preservesTrustedIdentityWithoutAcceptingRawTenantStrings() {
        TenantId tenantId = TenantId.generate();
        UUID actorId = UUID.randomUUID();

        WorkforceTenantContext context = new WorkforceTenantContext(tenantId, actorId);

        assertThat(context.tenantId()).isSameAs(tenantId);
        assertThat(context.actorId()).isEqualTo(actorId);
    }
}
