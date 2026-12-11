package tech.kayys.numou.workforce.domain.compensation;

import org.junit.jupiter.api.Test;
import tech.kayys.numou.workforce.domain.employment.EmploymentId;

import java.time.Instant;
import java.time.LocalDate;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class CompensationTermsCorrectionTest {

    @Test
    void record_normalizesAuditFieldsAndEmitsVersionedEventType() {
        CompensationTermsCorrection correction = CompensationTermsCorrection.record(
                EmploymentId.generate(),
                CompensationTermsId.generate(),
                CompensationTermsId.generate(),
                LocalDate.of(2026, 3, 1),
                "  Backdated allowance correction  ",
                "  payroll-admin-42 "
        );

        assertThat(correction.reason()).isEqualTo("Backdated allowance correction");
        assertThat(correction.recordedBy()).isEqualTo("payroll-admin-42");
        assertThat(correction.recordedAt()).isNotNull();
        assertThat(correction.eventType()).isEqualTo("workforce.compensation.terms-corrected");
    }

    @Test
    void constructor_rejectsSameSupersededAndReplacementTerms() {
        CompensationTermsId termsId = CompensationTermsId.generate();

        assertThatThrownBy(() -> new CompensationTermsCorrection(
                UUID.randomUUID(), EmploymentId.generate(), termsId, termsId,
                LocalDate.of(2026, 3, 1), "Correction", "operator", Instant.now()))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void constructor_rejectsMissingAuditReasonAndActor() {
        CompensationTermsId oldId = CompensationTermsId.generate();
        CompensationTermsId newId = CompensationTermsId.generate();

        assertThatThrownBy(() -> new CompensationTermsCorrection(
                UUID.randomUUID(), EmploymentId.generate(), oldId, newId,
                LocalDate.of(2026, 3, 1), "  ", "operator", Instant.now()))
                .isInstanceOf(IllegalArgumentException.class);

        assertThatThrownBy(() -> new CompensationTermsCorrection(
                UUID.randomUUID(), EmploymentId.generate(), oldId, newId,
                LocalDate.of(2026, 3, 1), "Correction", " ", Instant.now()))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void constructor_rejectsOversizedAuditText() {
        assertThatThrownBy(() -> new CompensationTermsCorrection(
                UUID.randomUUID(), EmploymentId.generate(),
                CompensationTermsId.generate(), CompensationTermsId.generate(),
                LocalDate.of(2026, 3, 1), "x".repeat(1001), "operator", Instant.now()))
                .isInstanceOf(IllegalArgumentException.class);
    }
}
