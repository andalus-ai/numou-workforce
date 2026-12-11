package tech.kayys.numou.workforce.domain.compensation;

import tech.kayys.numou.foundation.domain.event.DomainEvent;
import tech.kayys.numou.workforce.domain.employment.EmploymentId;

import java.time.Instant;
import java.time.LocalDate;
import java.util.Objects;
import java.util.UUID;

/**
 * Immutable audit link documenting that a new compensation revision corrects
 * a prior revision from a stated business date. It never mutates either terms
 * aggregate; both revisions remain available for historical investigation.
 */
public record CompensationTermsCorrection(
        UUID correctionId,
        EmploymentId employmentId,
        CompensationTermsId supersededTermsId,
        CompensationTermsId replacementTermsId,
        LocalDate effectiveFrom,
        String reason,
        String recordedBy,
        Instant recordedAt
) implements DomainEvent {

    public CompensationTermsCorrection {
        Objects.requireNonNull(correctionId, "correctionId must not be null");
        Objects.requireNonNull(employmentId, "employmentId must not be null");
        Objects.requireNonNull(supersededTermsId, "supersededTermsId must not be null");
        Objects.requireNonNull(replacementTermsId, "replacementTermsId must not be null");
        Objects.requireNonNull(effectiveFrom, "effectiveFrom must not be null");
        Objects.requireNonNull(recordedAt, "recordedAt must not be null");
        if (supersededTermsId.equals(replacementTermsId)) {
            throw new IllegalArgumentException("Replacement terms must differ from superseded terms");
        }
        reason = requireText(reason, "reason", 1000);
        recordedBy = requireText(recordedBy, "recordedBy", 200);
    }

    public static CompensationTermsCorrection record(
            EmploymentId employmentId,
            CompensationTermsId supersededTermsId,
            CompensationTermsId replacementTermsId,
            LocalDate effectiveFrom,
            String reason,
            String recordedBy
    ) {
        return new CompensationTermsCorrection(
                UUID.randomUUID(), employmentId, supersededTermsId, replacementTermsId,
                effectiveFrom, reason, recordedBy, Instant.now()
        );
    }

    private static String requireText(String value, String field, int maxLength) {
        Objects.requireNonNull(value, field + " must not be null");
        String normalized = value.trim();
        if (normalized.isEmpty() || normalized.length() > maxLength) {
            throw new IllegalArgumentException(field + " must contain 1 to " + maxLength + " characters");
        }
        return normalized;
    }

    @Override
    public UUID eventId() {
        return correctionId;
    }

    @Override
    public Instant occurredAt() {
        return recordedAt;
    }

    @Override
    public String eventType() {
        return "workforce.compensation.terms-corrected";
    }
}
