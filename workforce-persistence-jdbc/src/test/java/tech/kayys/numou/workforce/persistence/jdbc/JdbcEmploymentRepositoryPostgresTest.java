package tech.kayys.numou.workforce.persistence.jdbc;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.postgresql.ds.PGSimpleDataSource;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import tech.kayys.numou.foundation.domain.ref.PersonRef;
import tech.kayys.numou.foundation.domain.tenant.TenantId;
import tech.kayys.numou.workforce.domain.employment.*;
import tech.kayys.numou.workforce.domain.worker.*;

import javax.sql.DataSource;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.sql.Connection;
import java.sql.Statement;
import java.time.Instant;
import java.time.LocalDate;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@Testcontainers
class JdbcEmploymentRepositoryPostgresTest {
    @Container
    static final PostgreSQLContainer<?> POSTGRES = new PostgreSQLContainer<>("postgres:16-alpine");

    private JdbcWorkerRepository workers;
    private JdbcEmploymentRepository employments;

    @BeforeEach
    void setUp() throws Exception {
        DataSource source = dataSource();
        try (Connection connection = source.getConnection(); Statement statement = connection.createStatement()) {
            statement.execute("DROP TABLE IF EXISTS workforce_employment_position_assignments CASCADE");
            statement.execute("DROP TABLE IF EXISTS workforce_employments CASCADE");
            statement.execute("DROP TABLE IF EXISTS workforce_workers CASCADE");
            statement.execute(migration("/db/migration/V1__workforce_worker.sql"));
            statement.execute(migration("/db/migration/V3__workforce_employment_tenant_ownership.sql"));
        }
        workers = new JdbcWorkerRepository(source);
        employments = new JdbcEmploymentRepository(source);
    }

    @Test
    void persistsAndReconstitutesTenantBoundEmploymentAndPositionHistory() {
        TenantId tenant = TenantId.generate();
        Worker worker = worker(tenant);
        workers.save(worker).toCompletableFuture().join();
        PositionRef position = PositionRef.of(UUID.randomUUID());
        Employment employment = Employment.start(
                EmploymentId.generate(), tenant, worker.id(), OrganizationRef.of(UUID.randomUUID()),
                position, EmploymentType.PERMANENT, LocalDate.of(2026, 1, 1));
        employment.changePosition(PositionRef.of(UUID.randomUUID()), LocalDate.of(2026, 6, 1));

        employments.save(employment).toCompletableFuture().join();
        Employment restored = employments.findById(tenant, employment.id()).toCompletableFuture().join().orElseThrow();

        assertThat(restored.tenantId()).isEqualTo(tenant);
        assertThat(restored.workerId()).isEqualTo(worker.id());
        assertThat(restored.positionAssignments()).isEqualTo(employment.positionAssignments());
        assertThat(restored.position()).isEqualTo(employment.position());
        assertThat(restored.getVersion()).isEqualTo(employment.getVersion());
        assertThat(restored.pullDomainEvents()).isEmpty();
        assertThat(employments.findById(TenantId.generate(), employment.id()).toCompletableFuture().join()).isEmpty();
        assertThat(employments.findByWorkerId(TenantId.generate(), worker.id()).toCompletableFuture().join()).isEmpty();
        assertThat(employments.findByWorkerId(tenant, worker.id()).toCompletableFuture().join()).containsExactly(restored);
        restored.suspend("policy review");
        employments.save(restored).toCompletableFuture().join();
        Employment updated = employments.findById(tenant, employment.id()).toCompletableFuture().join().orElseThrow();
        assertThat(updated.status()).isEqualTo(EmploymentStatus.SUSPENDED);
        assertThat(updated.getVersion()).isEqualTo(restored.getVersion());
    }

    @Test
    void databaseRejectsEmploymentWhoseTenantDoesNotOwnTheWorker() {
        TenantId owner = TenantId.generate();
        TenantId forged = TenantId.generate();
        Worker worker = worker(owner);
        workers.save(worker).toCompletableFuture().join();

        Employment invalid = Employment.start(
                EmploymentId.generate(), forged, worker.id(), OrganizationRef.of(UUID.randomUUID()),
                null, EmploymentType.PERMANENT, LocalDate.of(2026, 1, 1));

        assertThatThrownBy(() -> employments.save(invalid))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("save employment");
        assertThat(employments.findById(forged, invalid.id()).toCompletableFuture().join()).isEmpty();
    }

    @Test
    void tenantScopedDeleteDoesNotDeleteAnotherTenantsEmployment() {
        TenantId owner = TenantId.generate();
        Worker worker = worker(owner);
        workers.save(worker).toCompletableFuture().join();
        Employment employment = Employment.start(
                EmploymentId.generate(), owner, worker.id(), OrganizationRef.of(UUID.randomUUID()),
                null, EmploymentType.PERMANENT, LocalDate.of(2026, 1, 1));
        employments.save(employment).toCompletableFuture().join();

        employments.deleteById(TenantId.generate(), employment.id()).toCompletableFuture().join();
        assertThat(employments.findById(owner, employment.id()).toCompletableFuture().join()).isPresent();
        employments.deleteById(owner, employment.id()).toCompletableFuture().join();
        assertThat(employments.findById(owner, employment.id()).toCompletableFuture().join()).isEmpty();
    }

    private static Worker worker(TenantId tenant) {
        return Worker.create(WorkerId.generate(), tenant, PersonRef.of(UUID.randomUUID()),
                WorkerType.EMPLOYEE, "test", Instant.parse("2026-10-30T09:00:00Z"));
    }

    private static DataSource dataSource() {
        PGSimpleDataSource source = new PGSimpleDataSource();
        source.setURL(POSTGRES.getJdbcUrl());
        source.setUser(POSTGRES.getUsername());
        source.setPassword(POSTGRES.getPassword());
        return source;
    }

    private static String migration(String path) throws IOException {
        try (InputStream input = JdbcEmploymentRepositoryPostgresTest.class.getResourceAsStream(path)) {
            if (input == null) throw new IllegalStateException("Migration resource missing: " + path);
            return new String(input.readAllBytes(), StandardCharsets.UTF_8);
        }
    }
}
