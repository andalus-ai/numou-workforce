package tech.kayys.numou.workforce.persistence.jdbc;

import tech.kayys.numou.workforce.domain.compensation.CompensationComponent;
import tech.kayys.numou.workforce.domain.compensation.CompensationTerms;
import tech.kayys.numou.workforce.domain.compensation.CompensationTermsCorrection;
import tech.kayys.numou.workforce.domain.compensation.CompensationTermsStatus;
import tech.kayys.numou.workforce.spi.port.CompensationRevisionStore;
import tech.kayys.numou.foundation.domain.event.DomainEvent;
import java.util.List;

import javax.sql.DataSource;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.time.LocalDate;
import java.util.Objects;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionStage;

/**
 * PostgreSQL unit of work for a correction: close the superseded interval,
 * insert the replacement and its components, and append the audit record
 * on one connection and transaction.
 */
public final class JdbcCompensationRevisionStore implements CompensationRevisionStore {
    private final DataSource dataSource;

    public JdbcCompensationRevisionStore(DataSource dataSource) {
        this.dataSource = Objects.requireNonNull(dataSource, "dataSource");
    }

    @Override
    public CompletionStage<CompensationTermsCorrection> revise(
            CompensationTerms superseded,
            CompensationTerms replacement,
            CompensationTermsCorrection correction,
            List<DomainEvent> additionalEvents
    ) {
        validate(superseded, replacement, correction);
        Objects.requireNonNull(additionalEvents, "additionalEvents");
        try (Connection connection = dataSource.getConnection()) {
            connection.setAutoCommit(false);
            try {
                lockAndVerifySuperseded(connection, superseded);
                LocalDate oldEnd = correction.effectiveFrom().minusDays(1);
                superseded.end(oldEnd);
                updateSuperseded(connection, superseded);
                insertReplacement(connection, replacement);
                insertComponents(connection, replacement);
                appendCorrection(connection, correction);
                java.util.ArrayList<DomainEvent> events = new java.util.ArrayList<>(additionalEvents);
                events.addAll(superseded.pullDomainEvents());
                events.add(correction);
                appendPlatformOutbox(connection, events);
                connection.commit();
                return CompletableFuture.completedFuture(correction);
            } catch (SQLException | RuntimeException failure) {
                rollback(connection, failure);
                throw failure;
            }
        } catch (SQLException failure) {
            throw persistenceFailure("commit compensation revision", failure);
        }
    }

    private static void validate(
            CompensationTerms superseded,
            CompensationTerms replacement,
            CompensationTermsCorrection correction
    ) {
        Objects.requireNonNull(superseded, "superseded");
        Objects.requireNonNull(replacement, "replacement");
        Objects.requireNonNull(correction, "correction");
        if (!superseded.employmentId().equals(replacement.employmentId())
                || !superseded.employmentId().equals(correction.employmentId())) {
            throw new IllegalArgumentException("All compensation revision records must belong to the same employment");
        }
        if (!superseded.getId().equals(correction.supersededTermsId())
                || !replacement.getId().equals(correction.replacementTermsId())) {
            throw new IllegalArgumentException("Correction references do not match the supplied compensation terms");
        }
        if (!replacement.effectiveFrom().equals(correction.effectiveFrom())) {
            throw new IllegalArgumentException("Replacement effective date must match correction effective date");
        }
        if (superseded.status() != CompensationTermsStatus.ACTIVE
                || replacement.status() != CompensationTermsStatus.ACTIVE
                || replacement.effectiveTo() != null) {
            throw new IllegalStateException("Revision requires active superseded and replacement terms");
        }
        if (!correction.effectiveFrom().isAfter(superseded.effectiveFrom())) {
            throw new IllegalArgumentException("Correction must take effect after the superseded terms start");
        }
        if (superseded.effectiveTo() != null) {
            throw new IllegalArgumentException("Superseded terms already have an end date");
        }
    }

    private static void lockAndVerifySuperseded(Connection connection, CompensationTerms superseded)
            throws SQLException {
        try (PreparedStatement statement = connection.prepareStatement("""
                SELECT employment_id, effective_from, effective_to, status
                FROM workforce_compensation_terms
                WHERE id = ?
                FOR UPDATE
                """)) {
            statement.setObject(1, superseded.getId().value());
            try (ResultSet row = statement.executeQuery()) {
                if (!row.next()) {
                    throw new IllegalStateException("Superseded compensation terms no longer exist");
                }
                if (!row.getObject("employment_id", java.util.UUID.class).equals(superseded.employmentId().value())
                        || !row.getDate("effective_from").toLocalDate().equals(superseded.effectiveFrom())
                        || row.getDate("effective_to") != null
                        || !CompensationTermsStatus.ACTIVE.name().equals(row.getString("status"))) {
                    throw new IllegalStateException("Superseded compensation terms changed since they were loaded");
                }
            }
        }
    }

    private static void updateSuperseded(Connection connection, CompensationTerms terms) throws SQLException {
        try (PreparedStatement statement = connection.prepareStatement("""
                UPDATE workforce_compensation_terms
                SET effective_to = ?, status = 'ENDED', updated_at = CURRENT_TIMESTAMP
                WHERE id = ? AND status = 'ACTIVE' AND effective_to IS NULL
                """)) {
            statement.setDate(1, java.sql.Date.valueOf(terms.effectiveTo()));
            statement.setObject(2, terms.getId().value());
            if (statement.executeUpdate() != 1) {
                throw new SQLException("Superseded compensation terms were concurrently changed");
            }
        }
    }

    private static void insertReplacement(Connection connection, CompensationTerms terms) throws SQLException {
        try (PreparedStatement statement = connection.prepareStatement("""
                INSERT INTO workforce_compensation_terms
                    (id, employment_id, base_pay_amount, currency_code, pay_frequency,
                     effective_from, effective_to, status)
                VALUES (?, ?, ?, ?, ?, ?, NULL, 'ACTIVE')
                """)) {
            statement.setObject(1, terms.getId().value());
            statement.setObject(2, terms.employmentId().value());
            statement.setBigDecimal(3, terms.basePay().amount());
            statement.setString(4, terms.basePay().currency().code());
            statement.setString(5, terms.payFrequency().name());
            statement.setDate(6, java.sql.Date.valueOf(terms.effectiveFrom()));
            statement.executeUpdate();
        }
    }

    private static void insertComponents(Connection connection, CompensationTerms terms) throws SQLException {
        try (PreparedStatement statement = connection.prepareStatement("""
                INSERT INTO workforce_compensation_components
                    (compensation_terms_id, component_id, amount, currency_code, component_type)
                VALUES (?, ?, ?, ?, ?)
                """)) {
            for (CompensationComponent component : terms.components()) {
                statement.setObject(1, terms.getId().value());
                statement.setObject(2, component.componentId().value());
                statement.setBigDecimal(3, component.amount().amount());
                statement.setString(4, component.amount().currency().code());
                statement.setString(5, component.type().name());
                statement.addBatch();
            }
            statement.executeBatch();
        }
    }

    private static void appendCorrection(Connection connection, CompensationTermsCorrection correction)
            throws SQLException {
        try (PreparedStatement statement = connection.prepareStatement("""
                INSERT INTO workforce_compensation_corrections
                    (correction_id, employment_id, superseded_terms_id, replacement_terms_id,
                     effective_from, reason, recorded_by, recorded_at)
                VALUES (?, ?, ?, ?, ?, ?, ?, ?)
                """)) {
            statement.setObject(1, correction.correctionId());
            statement.setObject(2, correction.employmentId().value());
            statement.setObject(3, correction.supersededTermsId().value());
            statement.setObject(4, correction.replacementTermsId().value());
            statement.setDate(5, java.sql.Date.valueOf(correction.effectiveFrom()));
            statement.setString(6, correction.reason());
            statement.setString(7, correction.recordedBy());
            statement.setTimestamp(8, java.sql.Timestamp.from(correction.recordedAt()));
            statement.executeUpdate();
        }
    }


    /**
     * Writes to the shared platform_outbox table from this exact JDBC connection.
     * This table is provisioned by Numou Core migration V100; Workforce deliberately
     * does not create a parallel outbox schema.
     */
    private static void appendPlatformOutbox(Connection connection, List<DomainEvent> events)
            throws SQLException {
        try (PreparedStatement statement = connection.prepareStatement("""
                INSERT INTO platform_outbox
                    (entry_id, event_id, tenant_id, event_type, payload, created_at, available_at)
                VALUES (?, ?, NULL, ?, CAST(? AS jsonb), ?, ?)
                ON CONFLICT (event_id) DO NOTHING
                """)) {
            for (DomainEvent event : events) {
                statement.setObject(1, event.eventId());
                statement.setObject(2, event.eventId());
                statement.setString(3, event.eventType());
                statement.setString(4, JdbcPlatformOutboxJson.serialize(event));
                statement.setTimestamp(5, java.sql.Timestamp.from(event.occurredAt()));
                statement.setTimestamp(6, java.sql.Timestamp.from(event.occurredAt()));
                statement.addBatch();
            }
            statement.executeBatch();
        }
    }

    private static void rollback(Connection connection, Exception original) {
        try {
            connection.rollback();
        } catch (SQLException rollbackFailure) {
            original.addSuppressed(rollbackFailure);
        }
    }

    private static IllegalStateException persistenceFailure(String operation, SQLException cause) {
        return new IllegalStateException("Unable to " + operation + ": SQLState="
                + cause.getSQLState() + ", " + cause.getMessage(), cause);
    }
}
