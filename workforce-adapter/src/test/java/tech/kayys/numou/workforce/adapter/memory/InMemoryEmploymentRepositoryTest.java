package tech.kayys.numou.workforce.adapter.memory;

import org.junit.jupiter.api.Test;
import tech.kayys.numou.foundation.domain.tenant.TenantId;
import tech.kayys.numou.workforce.domain.employment.*;
import tech.kayys.numou.workforce.domain.worker.WorkerId;

import java.time.LocalDate;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class InMemoryEmploymentRepositoryTest {

    @Test
    void tenantScopedLookupAndListsDoNotExposeAnotherTenantsEmployment() {
        TenantId owner = TenantId.generate();
        TenantId other = TenantId.generate();
        WorkerId worker = WorkerId.generate();
        OrganizationRef organization = OrganizationRef.of(UUID.randomUUID());
        Employment employment = Employment.start(EmploymentId.generate(), owner, worker, organization,
                null, EmploymentType.PERMANENT, LocalDate.of(2026, 1, 1));
        InMemoryEmploymentRepository repository = new InMemoryEmploymentRepository();
        repository.save(employment).toCompletableFuture().join();

        assertThat(repository.findById(owner, employment.id()).toCompletableFuture().join()).contains(employment);
        assertThat(repository.findById(other, employment.id()).toCompletableFuture().join()).isEmpty();
        assertThat(repository.findByWorkerId(other, worker).toCompletableFuture().join()).isEmpty();
        assertThat(repository.findByOrganizationRef(other, organization).toCompletableFuture().join()).isEmpty();
        assertThat(repository.existsById(other, employment.id()).toCompletableFuture().join()).isFalse();
    }

    @Test
    void tenantScopedDeleteCannotRemoveAnotherTenantsEmployment() {
        TenantId owner = TenantId.generate();
        Employment employment = Employment.start(EmploymentId.generate(), owner, WorkerId.generate(),
                OrganizationRef.of(UUID.randomUUID()), null, EmploymentType.PERMANENT,
                LocalDate.of(2026, 1, 1));
        InMemoryEmploymentRepository repository = new InMemoryEmploymentRepository();
        repository.save(employment).toCompletableFuture().join();

        repository.deleteById(TenantId.generate(), employment.id()).toCompletableFuture().join();
        assertThat(repository.findById(owner, employment.id()).toCompletableFuture().join()).isPresent();
    }

    @Test
    void existingEmploymentIdCannotBeReassignedToAnotherTenant() {
        EmploymentId id = EmploymentId.generate();
        InMemoryEmploymentRepository repository = new InMemoryEmploymentRepository();
        Employment original = Employment.start(id, TenantId.generate(), WorkerId.generate(),
                OrganizationRef.of(UUID.randomUUID()), null, EmploymentType.PERMANENT,
                LocalDate.of(2026, 1, 1));
        Employment forged = Employment.start(id, TenantId.generate(), WorkerId.generate(),
                OrganizationRef.of(UUID.randomUUID()), null, EmploymentType.PERMANENT,
                LocalDate.of(2026, 1, 1));
        repository.save(original).toCompletableFuture().join();

        assertThatThrownBy(() -> repository.save(forged))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("tenant ownership");
    }
}
