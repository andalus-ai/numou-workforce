package tech.kayys.numou.workforce.persistence.jdbc;

import tech.kayys.numou.foundation.domain.valueobject.Currency;
import tech.kayys.numou.foundation.domain.valueobject.Money;
import tech.kayys.numou.workforce.domain.compensation.*;
import tech.kayys.numou.workforce.domain.employment.EmploymentId;
import tech.kayys.numou.workforce.domain.paycomponent.PayComponentId;
import tech.kayys.numou.workforce.spi.port.CompensationTermsRepository;

import javax.sql.DataSource;
import java.sql.*;
import java.time.LocalDate;
import java.util.*;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionStage;

/** PostgreSQL repository with transactional component replacement and exclusion-constraint protection. */
public final class JdbcCompensationTermsRepository implements CompensationTermsRepository {
    private static final String SELECT_COLUMNS =
            "id, employment_id, base_pay_amount, currency_code, pay_frequency, effective_from, effective_to, status";
    private final DataSource dataSource;

    public JdbcCompensationTermsRepository(DataSource dataSource) {
        this.dataSource = Objects.requireNonNull(dataSource, "dataSource");
    }

    @Override
    public CompletionStage<CompensationTerms> save(CompensationTerms terms) {
        Objects.requireNonNull(terms, "terms");
        String upsert = """
                INSERT INTO workforce_compensation_terms
                    (id, employment_id, base_pay_amount, currency_code, pay_frequency, effective_from, effective_to, status)
                VALUES (?, ?, ?, ?, ?, ?, ?, ?)
                ON CONFLICT (id) DO UPDATE SET
                    employment_id = EXCLUDED.employment_id,
                    base_pay_amount = EXCLUDED.base_pay_amount,
                    currency_code = EXCLUDED.currency_code,
                    pay_frequency = EXCLUDED.pay_frequency,
                    effective_from = EXCLUDED.effective_from,
                    effective_to = EXCLUDED.effective_to,
                    status = EXCLUDED.status,
                    updated_at = CURRENT_TIMESTAMP
                """;
        try (Connection c = dataSource.getConnection()) {
            c.setAutoCommit(false);
            try {
                try (PreparedStatement p = c.prepareStatement(upsert)) {
                    p.setObject(1, terms.getId().value());
                    p.setObject(2, terms.employmentId().value());
                    p.setBigDecimal(3, terms.basePay().amount());
                    p.setString(4, terms.basePay().currency().code());
                    p.setString(5, terms.payFrequency().name());
                    p.setDate(6, java.sql.Date.valueOf(terms.effectiveFrom()));
                    p.setDate(7, terms.effectiveTo() == null ? null : java.sql.Date.valueOf(terms.effectiveTo()));
                    p.setString(8, terms.status().name());
                    p.executeUpdate();
                }
                try (PreparedStatement delete = c.prepareStatement(
                        "DELETE FROM workforce_compensation_components WHERE compensation_terms_id = ?")) {
                    delete.setObject(1, terms.getId().value());
                    delete.executeUpdate();
                }
                try (PreparedStatement insert = c.prepareStatement("""
                        INSERT INTO workforce_compensation_components
                            (compensation_terms_id, component_id, amount, currency_code, component_type)
                        VALUES (?, ?, ?, ?, ?)
                        """)) {
                    for (CompensationComponent component : terms.components()) {
                        insert.setObject(1, terms.getId().value());
                        insert.setObject(2, component.componentId().value());
                        insert.setBigDecimal(3, component.amount().amount());
                        insert.setString(4, component.amount().currency().code());
                        insert.setString(5, component.type().name());
                        insert.addBatch();
                    }
                    insert.executeBatch();
                }
                c.commit();
                return CompletableFuture.completedFuture(terms);
            } catch (SQLException | RuntimeException e) {
                rollback(c, e);
                throw e;
            }
        } catch (SQLException e) {
            throw failure("save compensation terms", e);
        }
    }

    @Override
    public CompletionStage<Optional<CompensationTerms>> findById(CompensationTermsId id) {
        Objects.requireNonNull(id, "id");
        return queryOne("SELECT " + SELECT_COLUMNS + " FROM workforce_compensation_terms WHERE id = ?",
                p -> p.setObject(1, id.value()));
    }

    @Override
    public CompletionStage<Boolean> existsById(CompensationTermsId id) {
        Objects.requireNonNull(id, "id");
        try (Connection c = dataSource.getConnection();
             PreparedStatement p = c.prepareStatement("SELECT 1 FROM workforce_compensation_terms WHERE id = ?")) {
            p.setObject(1, id.value());
            try (ResultSet r = p.executeQuery()) {
                return CompletableFuture.completedFuture(r.next());
            }
        } catch (SQLException e) {
            throw failure("check compensation terms existence", e);
        }
    }

    @Override
    public CompletionStage<Void> delete(CompensationTerms terms) {
        Objects.requireNonNull(terms, "terms");
        return deleteById(terms.getId());
    }

    @Override
    public CompletionStage<Void> deleteById(CompensationTermsId id) {
        Objects.requireNonNull(id, "id");
        try (Connection c = dataSource.getConnection();
             PreparedStatement p = c.prepareStatement("DELETE FROM workforce_compensation_terms WHERE id = ?")) {
            p.setObject(1, id.value());
            p.executeUpdate();
            return CompletableFuture.completedFuture(null);
        } catch (SQLException e) {
            throw failure("delete compensation terms", e);
        }
    }

    @Override
    public CompletionStage<List<CompensationTerms>> findByEmployment(EmploymentId employmentId) {
        Objects.requireNonNull(employmentId, "employmentId");
        return queryMany("SELECT " + SELECT_COLUMNS
                + " FROM workforce_compensation_terms WHERE employment_id = ? ORDER BY effective_from, id",
                p -> p.setObject(1, employmentId.value()));
    }

    @Override
    public CompletionStage<Optional<CompensationTerms>> findEffective(EmploymentId employmentId, LocalDate date) {
        Objects.requireNonNull(employmentId, "employmentId");
        Objects.requireNonNull(date, "date");
        return queryOne("SELECT " + SELECT_COLUMNS
                + " FROM workforce_compensation_terms WHERE employment_id = ? AND effective_from <= ?"
                + " AND (effective_to IS NULL OR effective_to >= ?)",
                p -> {
                    p.setObject(1, employmentId.value());
                    p.setDate(2, java.sql.Date.valueOf(date));
                    p.setDate(3, java.sql.Date.valueOf(date));
                });
    }

    private CompletionStage<Optional<CompensationTerms>> queryOne(String sql, Binder binder) {
        try (Connection c = dataSource.getConnection(); PreparedStatement p = c.prepareStatement(sql)) {
            binder.bind(p);
            try (ResultSet r = p.executeQuery()) {
                return CompletableFuture.completedFuture(r.next() ? Optional.of(map(c, r)) : Optional.empty());
            }
        } catch (SQLException e) {
            throw failure("read compensation terms", e);
        }
    }

    private CompletionStage<List<CompensationTerms>> queryMany(String sql, Binder binder) {
        try (Connection c = dataSource.getConnection(); PreparedStatement p = c.prepareStatement(sql)) {
            binder.bind(p);
            List<CompensationTerms> result = new ArrayList<>();
            try (ResultSet r = p.executeQuery()) {
                while (r.next()) result.add(map(c, r));
            }
            return CompletableFuture.completedFuture(List.copyOf(result));
        } catch (SQLException e) {
            throw failure("list compensation terms", e);
        }
    }

    private static CompensationTerms map(Connection c, ResultSet r) throws SQLException {
        CompensationTerms terms = CompensationTerms.reconstitute(
                CompensationTermsId.of(r.getObject("id", UUID.class)),
                EmploymentId.of(r.getObject("employment_id", UUID.class)),
                Money.of(r.getBigDecimal("base_pay_amount"), Currency.of(r.getString("currency_code").trim())),
                PayFrequency.valueOf(r.getString("pay_frequency")),
                r.getDate("effective_from").toLocalDate(),
                r.getDate("effective_to") == null ? null : r.getDate("effective_to").toLocalDate(),
                CompensationTermsStatus.valueOf(r.getString("status")),
                loadComponents(c, r.getObject("id", UUID.class))
        );
        return terms;
    }

    private static List<CompensationComponent> loadComponents(Connection c, UUID termsId) throws SQLException {
        List<CompensationComponent> components = new ArrayList<>();
        try (PreparedStatement p = c.prepareStatement("""
                SELECT component_id, amount, currency_code, component_type
                FROM workforce_compensation_components WHERE compensation_terms_id = ? ORDER BY component_id
                """)) {
            p.setObject(1, termsId);
            try (ResultSet r = p.executeQuery()) {
                while (r.next()) {
                    components.add(new CompensationComponent(
                            PayComponentId.of(r.getObject("component_id", UUID.class)),
                            Money.of(r.getBigDecimal("amount"), Currency.of(r.getString("currency_code").trim())),
                            CompensationComponentType.valueOf(r.getString("component_type"))
                    ));
                }
            }
        }
        return components;
    }

    private static void rollback(Connection c, Exception original) {
        try { c.rollback(); } catch (SQLException rollbackFailure) { original.addSuppressed(rollbackFailure); }
    }

    private static IllegalStateException failure(String operation, SQLException cause) {
        String detail = "SQLState=" + cause.getSQLState() + ", " + cause.getMessage();
        return new IllegalStateException("Unable to " + operation + ": " + detail, cause);
    }

    @FunctionalInterface
    private interface Binder { void bind(PreparedStatement statement) throws SQLException; }
}
