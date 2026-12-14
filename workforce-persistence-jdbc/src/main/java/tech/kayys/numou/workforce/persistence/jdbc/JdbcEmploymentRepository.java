package tech.kayys.numou.workforce.persistence.jdbc;

import tech.kayys.numou.foundation.domain.tenant.TenantId;
import tech.kayys.numou.workforce.domain.employment.*;
import tech.kayys.numou.workforce.domain.worker.WorkerId;
import tech.kayys.numou.workforce.spi.port.EmploymentRepository;

import javax.sql.DataSource;
import java.sql.*;
import java.time.LocalDate;
import java.util.*;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionStage;

/**
 * PostgreSQL persistence adapter for Employment. Tenant-aware operations always
 * constrain the root row by tenant_id; the database composite FK additionally
 * guarantees that the referenced Worker belongs to that same tenant.
 */
public final class JdbcEmploymentRepository implements EmploymentRepository {
    private static final String COLUMNS = "id, tenant_id, worker_id, organization_id, position_id, employment_type, status, start_date, end_date, termination_reason, created_at, updated_at, version";
    private final DataSource dataSource;

    public JdbcEmploymentRepository(DataSource dataSource) {
        this.dataSource = Objects.requireNonNull(dataSource, "dataSource");
    }

    @Override
    public CompletionStage<Employment> save(Employment employment) {
        Objects.requireNonNull(employment, "employment");
        String insert = "INSERT INTO workforce_employments (" + COLUMNS + ") VALUES (?,?,?,?,?,?,?,?,?,?,?,?,?)";
        String update = "UPDATE workforce_employments SET worker_id=?, organization_id=?, position_id=?, employment_type=?, status=?, start_date=?, end_date=?, termination_reason=?, updated_at=?, version=? WHERE tenant_id=? AND id=? AND version=?";
        try (Connection c = dataSource.getConnection()) {
            c.setAutoCommit(false);
            try {
                boolean alreadyPersisted;
                try (PreparedStatement lookup = c.prepareStatement(
                        "SELECT version FROM workforce_employments WHERE tenant_id=? AND id=? FOR UPDATE")) {
                    lookup.setObject(1, employment.tenantId().value());
                    lookup.setObject(2, employment.id().value());
                    try (ResultSet row = lookup.executeQuery()) {
                        alreadyPersisted = row.next();
                    }
                }
                if (!alreadyPersisted) {
                    try (PreparedStatement p = c.prepareStatement(insert)) {
                        bindInsert(p, employment);
                        p.executeUpdate();
                    }
                } else {
                    try (PreparedStatement p = c.prepareStatement(update)) {
                        p.setObject(1, employment.workerId().value());
                        p.setObject(2, employment.organization().value());
                        p.setObject(3, employment.position() == null ? null : employment.position().value());
                        p.setString(4, employment.type().name());
                        p.setString(5, employment.status().name());
                        p.setObject(6, employment.startDate());
                        p.setObject(7, employment.endDate());
                        p.setString(8, employment.terminationReason());
                        p.setTimestamp(9, Timestamp.from(employment.updatedAt()));
                        p.setInt(10, employment.getVersion());
                        p.setObject(11, employment.tenantId().value());
                        p.setObject(12, employment.id().value());
                        p.setInt(13, employment.getVersion() - 1);
                        if (p.executeUpdate() != 1) {
                            throw new IllegalStateException("Employment was concurrently modified or is not owned by this tenant");
                        }
                    }
                }
                try (PreparedStatement delete = c.prepareStatement(
                        "DELETE FROM workforce_employment_position_assignments WHERE tenant_id=? AND employment_id=?")) {
                    delete.setObject(1, employment.tenantId().value());
                    delete.setObject(2, employment.id().value());
                    delete.executeUpdate();
                }
                String assignmentSql = "INSERT INTO workforce_employment_position_assignments (tenant_id, employment_id, sequence_no, position_id, effective_from, effective_to) VALUES (?,?,?,?,?,?)";
                try (PreparedStatement p = c.prepareStatement(assignmentSql)) {
                    int sequence = 0;
                    for (PositionAssignment assignment : employment.positionAssignments()) {
                        p.setObject(1, employment.tenantId().value());
                        p.setObject(2, employment.id().value());
                        p.setInt(3, sequence++);
                        p.setObject(4, assignment.position().value());
                        p.setObject(5, assignment.effectiveFrom());
                        p.setObject(6, assignment.effectiveTo());
                        p.addBatch();
                    }
                    p.executeBatch();
                }
                c.commit();
                return CompletableFuture.completedFuture(employment);
            } catch (SQLException | RuntimeException failure) {
                c.rollback();
                throw failure;
            }
        } catch (SQLException e) {
            throw failure("save employment", e);
        }
    }

    @Override
    public CompletionStage<Optional<Employment>> findById(TenantId tenantId, EmploymentId employmentId) {
        Objects.requireNonNull(tenantId, "tenantId");
        Objects.requireNonNull(employmentId, "employmentId");
        return query("SELECT " + COLUMNS + " FROM workforce_employments WHERE tenant_id=? AND id=?",
                p -> { p.setObject(1, tenantId.value()); p.setObject(2, employmentId.value()); });
    }

    /** Legacy unscoped lookup; tenant-facing use cases must call the tenant-scoped overload. */
    @Override
    public CompletionStage<Optional<Employment>> findById(EmploymentId id) {
        Objects.requireNonNull(id, "id");
        return query("SELECT " + COLUMNS + " FROM workforce_employments WHERE id=?", p -> p.setObject(1, id.value()));
    }

    @Override
    public CompletionStage<List<Employment>> findByWorkerId(TenantId tenantId, WorkerId workerId) {
        Objects.requireNonNull(tenantId, "tenantId");
        Objects.requireNonNull(workerId, "workerId");
        return queryList("SELECT " + COLUMNS + " FROM workforce_employments WHERE tenant_id=? AND worker_id=? ORDER BY start_date, id",
                p -> { p.setObject(1, tenantId.value()); p.setObject(2, workerId.value()); });
    }

    @Override
    public CompletionStage<List<Employment>> findByOrganizationRef(TenantId tenantId, OrganizationRef organizationRef) {
        Objects.requireNonNull(tenantId, "tenantId");
        Objects.requireNonNull(organizationRef, "organizationRef");
        return queryList("SELECT " + COLUMNS + " FROM workforce_employments WHERE tenant_id=? AND organization_id=? ORDER BY start_date, id",
                p -> { p.setObject(1, tenantId.value()); p.setObject(2, organizationRef.value()); });
    }

    /** Legacy unscoped query; tenant-facing use cases must call the tenant-scoped overload. */
    @Override
    public CompletionStage<List<Employment>> findByWorkerId(WorkerId workerId) {
        Objects.requireNonNull(workerId, "workerId");
        return queryList("SELECT " + COLUMNS + " FROM workforce_employments WHERE worker_id=? ORDER BY start_date, id",
                p -> p.setObject(1, workerId.value()));
    }

    /** Legacy unscoped query; tenant-facing use cases must call the tenant-scoped overload. */
    @Override
    public CompletionStage<List<Employment>> findByOrganizationRef(OrganizationRef organizationRef) {
        Objects.requireNonNull(organizationRef, "organizationRef");
        return queryList("SELECT " + COLUMNS + " FROM workforce_employments WHERE organization_id=? ORDER BY start_date, id",
                p -> p.setObject(1, organizationRef.value()));
    }

    @Override
    public CompletionStage<Boolean> existsById(EmploymentId id) {
        return exists("SELECT 1 FROM workforce_employments WHERE id=?", p -> p.setObject(1, id.value()));
    }

    @Override
    public CompletionStage<Boolean> existsById(TenantId tenantId, EmploymentId id) {
        Objects.requireNonNull(tenantId, "tenantId");
        return exists("SELECT 1 FROM workforce_employments WHERE tenant_id=? AND id=?",
                p -> { p.setObject(1, tenantId.value()); p.setObject(2, id.value()); });
    }

    @Override
    public CompletionStage<Void> delete(Employment employment) {
        Objects.requireNonNull(employment, "employment");
        return deleteById(employment.tenantId(), employment.id());
    }

    @Override
    public CompletionStage<Void> deleteById(EmploymentId id) {
        Objects.requireNonNull(id, "id");
        execute("DELETE FROM workforce_employments WHERE id=?", p -> p.setObject(1, id.value()));
        return CompletableFuture.completedFuture(null);
    }

    @Override
    public CompletionStage<Void> deleteById(TenantId tenantId, EmploymentId id) {
        Objects.requireNonNull(tenantId, "tenantId");
        Objects.requireNonNull(id, "id");
        execute("DELETE FROM workforce_employments WHERE tenant_id=? AND id=?",
                p -> { p.setObject(1, tenantId.value()); p.setObject(2, id.value()); });
        return CompletableFuture.completedFuture(null);
    }

    private CompletionStage<Optional<Employment>> query(String sql, Binder binder) {
        List<Employment> rows = queryList(sql, binder).toCompletableFuture().join();
        return CompletableFuture.completedFuture(rows.stream().findFirst());
    }

    private CompletionStage<List<Employment>> queryList(String sql, Binder binder) {
        try (Connection c = dataSource.getConnection(); PreparedStatement p = c.prepareStatement(sql)) {
            binder.bind(p);
            List<Employment> result = new ArrayList<>();
            try (ResultSet r = p.executeQuery()) {
                while (r.next()) result.add(map(c, r));
            }
            return CompletableFuture.completedFuture(List.copyOf(result));
        } catch (SQLException e) {
            throw failure("read employment", e);
        }
    }

    private static Employment map(Connection c, ResultSet r) throws SQLException {
        UUID id = r.getObject("id", UUID.class);
        UUID tenantId = r.getObject("tenant_id", UUID.class);
        UUID workerId = r.getObject("worker_id", UUID.class);
        UUID positionId = r.getObject("position_id", UUID.class);
        List<PositionAssignment> assignments = new ArrayList<>();
        try (PreparedStatement p = c.prepareStatement(
                "SELECT position_id, effective_from, effective_to FROM workforce_employment_position_assignments WHERE tenant_id=? AND employment_id=? ORDER BY sequence_no")) {
            p.setObject(1, tenantId);
            p.setObject(2, id);
            try (ResultSet a = p.executeQuery()) {
                while (a.next()) {
                    assignments.add(new PositionAssignment(
                            PositionRef.of(a.getObject("position_id", UUID.class)),
                            a.getObject("effective_from", LocalDate.class),
                            a.getObject("effective_to", LocalDate.class)));
                }
            }
        }
        return Employment.reconstitute(
                EmploymentId.of(id), TenantId.of(tenantId), WorkerId.of(workerId),
                OrganizationRef.of(r.getObject("organization_id", UUID.class)),
                positionId == null ? null : PositionRef.of(positionId),
                EmploymentType.valueOf(r.getString("employment_type")),
                EmploymentStatus.valueOf(r.getString("status")),
                r.getObject("start_date", LocalDate.class),
                r.getObject("end_date", LocalDate.class),
                r.getString("termination_reason"), assignments,
                r.getTimestamp("created_at").toInstant(), r.getTimestamp("updated_at").toInstant(),
                r.getInt("version"));
    }

    private CompletionStage<Boolean> exists(String sql, Binder binder) {
        try (Connection c = dataSource.getConnection(); PreparedStatement p = c.prepareStatement(sql)) {
            binder.bind(p);
            try (ResultSet r = p.executeQuery()) {
                return CompletableFuture.completedFuture(r.next());
            }
        } catch (SQLException e) {
            throw failure("check employment existence", e);
        }
    }

    private void execute(String sql, Binder binder) {
        try (Connection c = dataSource.getConnection(); PreparedStatement p = c.prepareStatement(sql)) {
            binder.bind(p);
            p.executeUpdate();
        } catch (SQLException e) {
            throw failure("delete employment", e);
        }
    }

    private static void bindInsert(PreparedStatement p, Employment e) throws SQLException {
        p.setObject(1, e.id().value());
        p.setObject(2, e.tenantId().value());
        p.setObject(3, e.workerId().value());
        p.setObject(4, e.organization().value());
        p.setObject(5, e.position() == null ? null : e.position().value());
        p.setString(6, e.type().name());
        p.setString(7, e.status().name());
        p.setObject(8, e.startDate());
        p.setObject(9, e.endDate());
        p.setString(10, e.terminationReason());
        p.setTimestamp(11, Timestamp.from(e.createdAt()));
        p.setTimestamp(12, Timestamp.from(e.updatedAt()));
        p.setInt(13, e.getVersion());
    }

    private static IllegalStateException failure(String operation, SQLException cause) {
        return new IllegalStateException("Unable to " + operation + ": " + cause.getMessage(), cause);
    }

    @FunctionalInterface
    private interface Binder { void bind(PreparedStatement statement) throws SQLException; }
}
