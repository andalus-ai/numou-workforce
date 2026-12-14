package tech.kayys.numou.workforce.spi.port;

import tech.kayys.numou.foundation.domain.repository.Repository;
import tech.kayys.numou.foundation.domain.tenant.TenantId;
import tech.kayys.numou.workforce.domain.employment.Employment;
import tech.kayys.numou.workforce.domain.employment.EmploymentId;
import tech.kayys.numou.workforce.domain.employment.OrganizationRef;
import tech.kayys.numou.workforce.domain.worker.WorkerId;

import java.util.List;
import java.util.concurrent.CompletionStage;

/**
 * Persistence port for the {@link Employment} aggregate root.
 */
public interface EmploymentRepository extends Repository<Employment, EmploymentId> {

    /** Finds an employment only within its verified tenant. */
    CompletionStage<java.util.Optional<Employment>> findById(TenantId tenantId, EmploymentId employmentId);

    /** Finds employments for a worker within the same tenant. */
    CompletionStage<List<Employment>> findByWorkerId(TenantId tenantId, WorkerId workerId);

    /** Finds employments for an organization within the same tenant. */
    CompletionStage<List<Employment>> findByOrganizationRef(TenantId tenantId, OrganizationRef organizationRef);

    /** Tenant-scoped existence check. */
    CompletionStage<Boolean> existsById(TenantId tenantId, EmploymentId employmentId);

    /** Tenant-scoped deletion; silently ignores identifiers owned by another tenant. */
    CompletionStage<Void> deleteById(TenantId tenantId, EmploymentId employmentId);

    /**
     * Legacy unscoped lookup retained for migration only; do not use in tenant-facing flows.
     */
    CompletionStage<List<Employment>> findByWorkerId(WorkerId workerId);

    /**
     * Finds all employments associated with an organization.
     */
    CompletionStage<List<Employment>> findByOrganizationRef(OrganizationRef organizationRef);
}
