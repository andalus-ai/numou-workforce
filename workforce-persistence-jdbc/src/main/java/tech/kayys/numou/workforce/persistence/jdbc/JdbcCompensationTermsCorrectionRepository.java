package tech.kayys.numou.workforce.persistence.jdbc;

import tech.kayys.numou.workforce.domain.compensation.CompensationTermsCorrection;
import tech.kayys.numou.workforce.domain.compensation.CompensationTermsId;
import tech.kayys.numou.workforce.domain.employment.EmploymentId;
import tech.kayys.numou.workforce.spi.port.CompensationTermsCorrectionRepository;

import javax.sql.DataSource;
import java.sql.*;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionStage;

/** Append-only PostgreSQL storage for compensation correction audit records. */
public final class JdbcCompensationTermsCorrectionRepository implements CompensationTermsCorrectionRepository {
    private final DataSource dataSource;

    public JdbcCompensationTermsCorrectionRepository(DataSource dataSource) {
        this.dataSource = Objects.requireNonNull(dataSource, "dataSource");
    }

    @Override
    public CompletionStage<CompensationTermsCorrection> append(CompensationTermsCorrection correction) {
        Objects.requireNonNull(correction, "correction");
        String sql = """
                INSERT INTO workforce_compensation_corrections
                    (correction_id, employment_id, superseded_terms_id, replacement_terms_id,
                     effective_from, reason, recorded_by, recorded_at)
                VALUES (?, ?, ?, ?, ?, ?, ?, ?)
                """;
        try (Connection c = dataSource.getConnection(); PreparedStatement p = c.prepareStatement(sql)) {
            p.setObject(1, correction.correctionId());
            p.setObject(2, correction.employmentId().value());
            p.setObject(3, correction.supersededTermsId().value());
            p.setObject(4, correction.replacementTermsId().value());
            p.setDate(5, java.sql.Date.valueOf(correction.effectiveFrom()));
            p.setString(6, correction.reason());
            p.setString(7, correction.recordedBy());
            p.setTimestamp(8, Timestamp.from(correction.recordedAt()));
            p.executeUpdate();
            return CompletableFuture.completedFuture(correction);
        } catch (SQLException e) {
            throw failure("append compensation correction", e);
        }
    }

    @Override
    public CompletionStage<List<CompensationTermsCorrection>> findByEmployment(EmploymentId employmentId) {
        Objects.requireNonNull(employmentId, "employmentId");
        String sql = """
                SELECT correction_id, employment_id, superseded_terms_id, replacement_terms_id,
                       effective_from, reason, recorded_by, recorded_at
                FROM workforce_compensation_corrections
                WHERE employment_id = ?
                ORDER BY recorded_at, correction_id
                """;
        try (Connection c = dataSource.getConnection(); PreparedStatement p = c.prepareStatement(sql)) {
            p.setObject(1, employmentId.value());
            List<CompensationTermsCorrection> records = new ArrayList<>();
            try (ResultSet r = p.executeQuery()) {
                while (r.next()) {
                    records.add(new CompensationTermsCorrection(
                            r.getObject("correction_id", UUID.class),
                            EmploymentId.of(r.getObject("employment_id", UUID.class)),
                            CompensationTermsId.of(r.getObject("superseded_terms_id", UUID.class)),
                            CompensationTermsId.of(r.getObject("replacement_terms_id", UUID.class)),
                            r.getDate("effective_from").toLocalDate(),
                            r.getString("reason"),
                            r.getString("recorded_by"),
                            r.getTimestamp("recorded_at").toInstant()
                    ));
                }
            }
            return CompletableFuture.completedFuture(List.copyOf(records));
        } catch (SQLException e) {
            throw failure("read compensation corrections", e);
        }
    }

    private static IllegalStateException failure(String operation, SQLException cause) {
        return new IllegalStateException("Unable to " + operation + ": SQLState="
                + cause.getSQLState() + ", " + cause.getMessage(), cause);
    }
}
