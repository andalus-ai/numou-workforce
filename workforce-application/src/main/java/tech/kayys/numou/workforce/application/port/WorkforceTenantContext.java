package tech.kayys.numou.workforce.application.port;

import tech.kayys.numou.foundation.domain.tenant.TenantId;

import java.util.Objects;
import java.util.UUID;

/**
 * Verified tenant and actor identity for one application operation.
 *
 * <p>Inbound adapters must construct this value only after authentication and
 * tenant-membership resolution. Never bind either field from request JSON,
 * query parameters, headers supplied without verification, or a command DTO.
 */
public record WorkforceTenantContext(TenantId tenantId, UUID actorId) {
    public WorkforceTenantContext {
        Objects.requireNonNull(tenantId, "tenantId cannot be null");
        Objects.requireNonNull(actorId, "actorId cannot be null");
    }
}
