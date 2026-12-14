package tech.kayys.numou.workforce.adapter.memory;

import tech.kayys.numou.foundation.domain.tenant.TenantId;
import tech.kayys.numou.workforce.domain.employment.Employment;
import tech.kayys.numou.workforce.domain.employment.EmploymentId;
import tech.kayys.numou.workforce.domain.employment.OrganizationRef;
import tech.kayys.numou.workforce.domain.worker.WorkerId;
import tech.kayys.numou.workforce.spi.port.EmploymentRepository;

import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionStage;
import java.util.concurrent.ConcurrentHashMap;

public final class InMemoryEmploymentRepository implements EmploymentRepository {

    private final Map<EmploymentId, Employment> employmentsById = new ConcurrentHashMap<>();

    @Override
    public CompletionStage<Employment> save(Employment employment) {
        Objects.requireNonNull(employment, "employment cannot be null");
        employmentsById.compute(employment.id(), (id, existing) -> {
            if (existing != null && !existing.tenantId().equals(employment.tenantId())) {
                throw new IllegalStateException("Employment tenant ownership cannot be changed");
            }
            return employment;
        });
        return CompletableFuture.completedFuture(employment);
    }

    @Override
    public CompletionStage<Optional<Employment>> findById(EmploymentId id) {
        return CompletableFuture.completedFuture(Optional.ofNullable(employmentsById.get(id)));
    }

    @Override
    public CompletionStage<Optional<Employment>> findById(TenantId tenantId, EmploymentId employmentId) {
        Objects.requireNonNull(tenantId, "tenantId");
        Objects.requireNonNull(employmentId, "employmentId");
        Employment employment = employmentsById.get(employmentId);
        return CompletableFuture.completedFuture(
                employment != null && employment.tenantId().equals(tenantId)
                        ? Optional.of(employment) : Optional.empty());
    }

    @Override
    public CompletionStage<List<Employment>> findByWorkerId(TenantId tenantId, WorkerId workerId) {
        Objects.requireNonNull(tenantId, "tenantId");
        Objects.requireNonNull(workerId, "workerId");
        return CompletableFuture.completedFuture(employmentsById.values().stream()
                .filter(e -> e.tenantId().equals(tenantId) && e.workerId().equals(workerId))
                .toList());
    }

    @Override
    public CompletionStage<List<Employment>> findByOrganizationRef(TenantId tenantId, OrganizationRef organizationRef) {
        Objects.requireNonNull(tenantId, "tenantId");
        Objects.requireNonNull(organizationRef, "organizationRef");
        return CompletableFuture.completedFuture(employmentsById.values().stream()
                .filter(e -> e.tenantId().equals(tenantId) && e.organization().equals(organizationRef))
                .toList());
    }

    @Override
    public CompletionStage<List<Employment>> findByWorkerId(WorkerId workerId) {
        return CompletableFuture.completedFuture(
                employmentsById.values().stream()
                        .filter(e -> e.workerId().equals(workerId))
                        .toList()
        );
    }

    @Override
    public CompletionStage<List<Employment>> findByOrganizationRef(OrganizationRef organizationRef) {
        return CompletableFuture.completedFuture(
                employmentsById.values().stream()
                        .filter(e -> e.organization().equals(organizationRef))
                        .toList()
        );
    }

    @Override
    public CompletionStage<Boolean> existsById(EmploymentId id) {
        return CompletableFuture.completedFuture(employmentsById.containsKey(id));
    }

    @Override
    public CompletionStage<Boolean> existsById(TenantId tenantId, EmploymentId employmentId) {
        Objects.requireNonNull(tenantId, "tenantId");
        Objects.requireNonNull(employmentId, "employmentId");
        Employment employment = employmentsById.get(employmentId);
        return CompletableFuture.completedFuture(employment != null && employment.tenantId().equals(tenantId));
    }

    @Override
    public CompletionStage<Void> deleteById(TenantId tenantId, EmploymentId employmentId) {
        Objects.requireNonNull(tenantId, "tenantId");
        Objects.requireNonNull(employmentId, "employmentId");
        employmentsById.computeIfPresent(employmentId, (id, existing) ->
                existing.tenantId().equals(tenantId) ? null : existing);
        return CompletableFuture.completedFuture(null);
    }

    @Override
    public CompletionStage<Void> delete(Employment aggregate) {
        Objects.requireNonNull(aggregate, "employment cannot be null");
        employmentsById.computeIfPresent(aggregate.id(), (id, existing) ->
                existing.tenantId().equals(aggregate.tenantId()) ? null : existing);
        return CompletableFuture.completedFuture(null);
    }

    @Override
    public CompletionStage<Void> deleteById(EmploymentId id) {
        employmentsById.remove(id);
        return CompletableFuture.completedFuture(null);
    }
}
