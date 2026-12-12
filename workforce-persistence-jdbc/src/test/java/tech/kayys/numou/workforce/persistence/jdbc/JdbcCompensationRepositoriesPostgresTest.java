package tech.kayys.numou.workforce.persistence.jdbc;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.postgresql.ds.PGSimpleDataSource;
import tech.kayys.numou.foundation.domain.valueobject.Currency;
import tech.kayys.numou.foundation.domain.valueobject.Money;
import tech.kayys.numou.workforce.domain.compensation.*;
import tech.kayys.numou.workforce.domain.employment.EmploymentId;
import tech.kayys.numou.workforce.domain.paycomponent.PayComponentId;

import javax.sql.DataSource;
import java.io.IOException;
import java.io.InputStream;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.sql.Connection;
import java.sql.SQLException;
import java.sql.Statement;
import java.time.LocalDate;
import java.util.UUID;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@Testcontainers
class JdbcCompensationRepositoriesPostgresTest {

    @Container
    static final PostgreSQLContainer<?> POSTGRES = new PostgreSQLContainer<>("postgres:16-alpine");

    private DataSource dataSource;
    private JdbcCompensationTermsRepository termsRepository;
    private JdbcCompensationTermsCorrectionRepository correctionRepository;
    private JdbcCompensationRevisionStore revisionStore;

    @BeforeEach
    void setUp() throws Exception {
        dataSource = dataSource();
        try (Connection c = dataSource.getConnection(); Statement s = c.createStatement()) {
            s.execute("DROP TABLE IF EXISTS workforce_compensation_corrections CASCADE");
            s.execute("DROP TABLE IF EXISTS workforce_compensation_components CASCADE");
            s.execute("DROP TABLE IF EXISTS workforce_compensation_terms CASCADE");
            s.execute("DROP TABLE IF EXISTS platform_outbox CASCADE");
            s.execute("""
                    CREATE TABLE platform_outbox (
                        entry_id UUID PRIMARY KEY, event_id UUID NOT NULL UNIQUE, tenant_id UUID,
                        event_type TEXT NOT NULL, payload JSONB NOT NULL, created_at TIMESTAMPTZ NOT NULL,
                        available_at TIMESTAMPTZ NOT NULL, attempts INTEGER NOT NULL DEFAULT 0,
                        locked_until TIMESTAMPTZ, published_at TIMESTAMPTZ, last_error TEXT
                    )
                    """);
            s.execute("DROP FUNCTION IF EXISTS workforce_reject_compensation_correction_mutation() CASCADE");
            s.execute("DROP FUNCTION IF EXISTS reject_compensation_audit_insert() CASCADE");
            s.execute(migrationSql());
        }
        termsRepository = new JdbcCompensationTermsRepository(dataSource);
        correctionRepository = new JdbcCompensationTermsCorrectionRepository(dataSource);
        revisionStore = new JdbcCompensationRevisionStore(dataSource);
    }

    @Test
    void persistsAndReconstitutesTermsAndComponentsWithoutDomainEvents() {
        EmploymentId employmentId = EmploymentId.generate();
        CompensationTerms terms = terms(employmentId, LocalDate.of(2026, 1, 1));
        terms.addComponent(new CompensationComponent(
                PayComponentId.generate(),
                Money.of(new BigDecimal("125000.50"), Currency.of("IDR")),
                CompensationComponentType.EARNING));

        termsRepository.save(terms).toCompletableFuture().join();

        CompensationTerms restored = termsRepository.findById(terms.getId()).toCompletableFuture().join().orElseThrow();
        assertThat(restored.getId()).isEqualTo(terms.getId());
        assertThat(restored.employmentId()).isEqualTo(employmentId);
        assertThat(restored.basePay()).isEqualTo(terms.basePay());
        assertThat(restored.payFrequency()).isEqualTo(PayFrequency.MONTHLY);
        assertThat(restored.components()).containsExactlyElementsOf(terms.components());
        assertThat(restored.status()).isEqualTo(CompensationTermsStatus.ACTIVE);
        assertThat(restored.getDomainEvents()).isEmpty();
        assertThat(termsRepository.findEffective(employmentId, LocalDate.of(2026, 1, 1))
                .toCompletableFuture().join()).contains(restored);
    }

    @Test
    void persistsEndTransitionAndKeepsHistoricalEffectiveLookup() {
        EmploymentId employmentId = EmploymentId.generate();
        CompensationTerms terms = terms(employmentId, LocalDate.of(2026, 1, 1));
        terms.end(LocalDate.of(2026, 6, 30));
        termsRepository.save(terms).toCompletableFuture().join();

        CompensationTerms restored = termsRepository.findById(terms.getId()).toCompletableFuture().join().orElseThrow();
        assertThat(restored.status()).isEqualTo(CompensationTermsStatus.ENDED);
        assertThat(restored.effectiveTo()).isEqualTo(LocalDate.of(2026, 6, 30));
        assertThat(termsRepository.findEffective(employmentId, LocalDate.of(2026, 6, 30))
                .toCompletableFuture().join()).contains(restored);
        assertThat(termsRepository.findEffective(employmentId, LocalDate.of(2026, 7, 1))
                .toCompletableFuture().join()).isEmpty();
    }

    @Test
    void databaseExclusionConstraintRejectsConcurrentOrBypassedOverlap() {
        EmploymentId employmentId = EmploymentId.generate();
        CompensationTerms first = terms(employmentId, LocalDate.of(2026, 1, 1));
        first.end(LocalDate.of(2026, 6, 30));
        termsRepository.save(first).toCompletableFuture().join();

        CompensationTerms overlapping = terms(employmentId, LocalDate.of(2026, 6, 30));
        assertThatThrownBy(() -> termsRepository.save(overlapping).toCompletableFuture().join())
                .isInstanceOf(IllegalStateException.class)
                .hasRootCauseInstanceOf(SQLException.class);
        assertThat(termsRepository.findByEmployment(employmentId).toCompletableFuture().join())
                .containsExactly(first);
    }

    @Test
    void allowsAdjacentTermsAndSameDatesForDifferentEmployments() {
        EmploymentId employmentId = EmploymentId.generate();
        CompensationTerms first = terms(employmentId, LocalDate.of(2026, 1, 1));
        first.end(LocalDate.of(2026, 6, 30));
        CompensationTerms next = terms(employmentId, LocalDate.of(2026, 7, 1));
        CompensationTerms otherEmployment = terms(EmploymentId.generate(), LocalDate.of(2026, 1, 1));

        termsRepository.save(first).toCompletableFuture().join();
        termsRepository.save(next).toCompletableFuture().join();
        termsRepository.save(otherEmployment).toCompletableFuture().join();

        assertThat(termsRepository.findByEmployment(employmentId).toCompletableFuture().join())
                .containsExactly(first, next);
        assertThat(termsRepository.findByEmployment(otherEmployment.employmentId()).toCompletableFuture().join())
                .containsExactly(otherEmployment);
    }

    @Test
    void correctionRepositoryIsEmploymentScopedUniqueAndAppendOnly() throws Exception {
        EmploymentId employmentId = EmploymentId.generate();
        CompensationTerms previous = terms(employmentId, LocalDate.of(2026, 1, 1));
        previous.end(LocalDate.of(2026, 6, 30));
        CompensationTerms replacement = terms(employmentId, LocalDate.of(2026, 7, 1));
        termsRepository.save(previous).toCompletableFuture().join();
        termsRepository.save(replacement).toCompletableFuture().join();

        CompensationTermsCorrection correction = CompensationTermsCorrection.record(
                employmentId, previous.getId(), replacement.getId(),
                LocalDate.of(2026, 7, 1), "Retroactive grade correction", "hr-operator");
        correctionRepository.append(correction).toCompletableFuture().join();

        assertThat(correctionRepository.findByEmployment(employmentId).toCompletableFuture().join())
                .containsExactly(correction);
        assertThat(correctionRepository.findByEmployment(EmploymentId.generate()).toCompletableFuture().join())
                .isEmpty();
        assertThatThrownBy(() -> correctionRepository.append(new CompensationTermsCorrection(
                UUID.randomUUID(), employmentId, previous.getId(), replacement.getId(),
                LocalDate.of(2026, 7, 1), "Duplicate link", "hr-operator", java.time.Instant.now()))
                .toCompletableFuture().join())
                .isInstanceOf(IllegalStateException.class)
                .hasRootCauseInstanceOf(SQLException.class);

        assertThatThrownBy(() -> {
            try (Connection c = dataSource.getConnection();
                 Statement s = c.createStatement()) {
                s.executeUpdate("DELETE FROM workforce_compensation_corrections WHERE correction_id = '"
                        + correction.correctionId() + "'");
            }
        }).isInstanceOf(SQLException.class)
          .hasMessageContaining("append-only");
    }


    @Test
    void compensationRevisionCommitsSupersededReplacementAndAuditTogether() {
        EmploymentId employmentId = EmploymentId.generate();
        CompensationTerms previous = terms(employmentId, LocalDate.of(2026, 1, 1));
        termsRepository.save(previous).toCompletableFuture().join();

        CompensationTerms replacement = terms(employmentId, LocalDate.of(2026, 7, 1));
        CompensationTermsCorrection correction = CompensationTermsCorrection.record(
                employmentId, previous.getId(), replacement.getId(),
                replacement.effectiveFrom(), "Corrected salary grade", "hr-operator");

        revisionStore.revise(previous, replacement, correction, replacement.pullDomainEvents()).toCompletableFuture().join();

        CompensationTerms storedPrevious = termsRepository.findById(previous.getId()).toCompletableFuture().join().orElseThrow();
        CompensationTerms storedReplacement = termsRepository.findById(replacement.getId()).toCompletableFuture().join().orElseThrow();
        assertThat(storedPrevious.status()).isEqualTo(CompensationTermsStatus.ENDED);
        assertThat(storedPrevious.effectiveTo()).isEqualTo(LocalDate.of(2026, 6, 30));
        assertThat(storedReplacement.status()).isEqualTo(CompensationTermsStatus.ACTIVE);
        assertThat(storedReplacement.effectiveFrom()).isEqualTo(LocalDate.of(2026, 7, 1));
        assertThat(correctionRepository.findByEmployment(employmentId).toCompletableFuture().join())
                .containsExactly(correction);
        assertThat(outboxCount()).isEqualTo(3);
    }

    @Test
    void compensationRevisionRollsBackEveryWriteWhenAuditAppendFails() throws Exception {
        EmploymentId employmentId = EmploymentId.generate();
        CompensationTerms previous = terms(employmentId, LocalDate.of(2026, 1, 1));
        termsRepository.save(previous).toCompletableFuture().join();
        CompensationTerms replacement = terms(employmentId, LocalDate.of(2026, 7, 1));
        CompensationTermsCorrection correction = CompensationTermsCorrection.record(
                employmentId, previous.getId(), replacement.getId(),
                replacement.effectiveFrom(), "Correction rejected by audit sink", "hr-operator");

        try (Connection c = dataSource.getConnection(); Statement s = c.createStatement()) {
            s.execute("""
                    CREATE FUNCTION reject_compensation_audit_insert()
                    RETURNS trigger LANGUAGE plpgsql AS $
                    BEGIN
                        RAISE EXCEPTION 'simulated audit persistence failure';
                    END;
                    $;
                    CREATE TRIGGER reject_compensation_audit_insert
                    BEFORE INSERT ON workforce_compensation_corrections
                    FOR EACH ROW EXECUTE FUNCTION reject_compensation_audit_insert();
                    """);
        }

        assertThatThrownBy(() -> revisionStore.revise(previous, replacement, correction, replacement.pullDomainEvents())
                .toCompletableFuture().join())
                .isInstanceOf(IllegalStateException.class)
                .hasRootCauseInstanceOf(SQLException.class);

        CompensationTerms persistedPrevious = termsRepository.findById(previous.getId()).toCompletableFuture().join().orElseThrow();
        assertThat(persistedPrevious.status()).isEqualTo(CompensationTermsStatus.ACTIVE);
        assertThat(persistedPrevious.effectiveTo()).isNull();
        assertThat(termsRepository.findById(replacement.getId()).toCompletableFuture().join()).isEmpty();
        assertThat(correctionRepository.findByEmployment(employmentId).toCompletableFuture().join()).isEmpty();
        assertThat(outboxCount()).isZero();
    }

    @Test
    void compensationRevisionRollsBackWhenSharedOutboxAppendFails() throws Exception {
        EmploymentId employmentId = EmploymentId.generate();
        CompensationTerms previous = terms(employmentId, LocalDate.of(2026, 1, 1));
        termsRepository.save(previous).toCompletableFuture().join();
        CompensationTerms replacement = terms(employmentId, LocalDate.of(2026, 7, 1));
        CompensationTermsCorrection correction = CompensationTermsCorrection.record(
                employmentId, previous.getId(), replacement.getId(),
                replacement.effectiveFrom(), "Outbox unavailable", "hr-operator");

        try (Connection c = dataSource.getConnection(); Statement s = c.createStatement()) {
            s.execute("""
                    CREATE FUNCTION reject_platform_outbox_insert()
                    RETURNS trigger LANGUAGE plpgsql AS $
                    BEGIN
                        RAISE EXCEPTION 'simulated outbox persistence failure';
                    END;
                    $;
                    CREATE TRIGGER reject_platform_outbox_insert
                    BEFORE INSERT ON platform_outbox
                    FOR EACH ROW EXECUTE FUNCTION reject_platform_outbox_insert();
                    """);
        }

        assertThatThrownBy(() -> revisionStore.revise(
                previous, replacement, correction, replacement.pullDomainEvents()).toCompletableFuture().join())
                .isInstanceOf(IllegalStateException.class)
                .hasRootCauseInstanceOf(SQLException.class);

        CompensationTerms persistedPrevious = termsRepository.findById(previous.getId()).toCompletableFuture().join().orElseThrow();
        assertThat(persistedPrevious.status()).isEqualTo(CompensationTermsStatus.ACTIVE);
        assertThat(persistedPrevious.effectiveTo()).isNull();
        assertThat(termsRepository.findById(replacement.getId()).toCompletableFuture().join()).isEmpty();
        assertThat(correctionRepository.findByEmployment(employmentId).toCompletableFuture().join()).isEmpty();
        assertThat(outboxCount()).isZero();
    }

    private long outboxCount() {
        try (Connection c = dataSource.getConnection(); Statement s = c.createStatement();
             var rows = s.executeQuery("SELECT count(*) FROM platform_outbox")) {
            rows.next();
            return rows.getLong(1);
        } catch (SQLException failure) {
            throw new IllegalStateException(failure);
        }
    }

    private static CompensationTerms terms(EmploymentId employmentId, LocalDate start) {
        return CompensationTerms.create(
                CompensationTermsId.generate(),
                employmentId,
                Money.of(new BigDecimal("10000000.00"), Currency.of("IDR")),
                PayFrequency.MONTHLY,
                start);
    }

    private static DataSource dataSource() {
        PGSimpleDataSource source = new PGSimpleDataSource();
        source.setURL(POSTGRES.getJdbcUrl());
        source.setUser(POSTGRES.getUsername());
        source.setPassword(POSTGRES.getPassword());
        return source;
    }

    private static String migrationSql() throws IOException {
        try (InputStream in = JdbcCompensationRepositoriesPostgresTest.class.getResourceAsStream(
                "/db/migration/V2__workforce_compensation_terms.sql")) {
            if (in == null) throw new IllegalStateException("Compensation migration resource is missing");
            return new String(in.readAllBytes(), StandardCharsets.UTF_8);
        }
    }
}
