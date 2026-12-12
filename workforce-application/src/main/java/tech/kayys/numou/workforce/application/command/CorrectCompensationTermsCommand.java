package tech.kayys.numou.workforce.application.command;

import tech.kayys.numou.foundation.application.command.Command;
import tech.kayys.numou.foundation.domain.valueobject.Money;
import tech.kayys.numou.workforce.domain.compensation.CompensationTermsId;
import tech.kayys.numou.workforce.domain.compensation.PayFrequency;

import java.time.LocalDate;
import java.util.Objects;

/** Requests an audited replacement of an existing compensation revision. */
public record CorrectCompensationTermsCommand(
        CompensationTermsId supersededTermsId,
        Money replacementBasePay,
        PayFrequency replacementPayFrequency,
        LocalDate effectiveFrom,
        String reason,
        String recordedBy
) implements Command {
    public CorrectCompensationTermsCommand {
        Objects.requireNonNull(supersededTermsId, "supersededTermsId must not be null");
        Objects.requireNonNull(replacementBasePay, "replacementBasePay must not be null");
        Objects.requireNonNull(replacementPayFrequency, "replacementPayFrequency must not be null");
        Objects.requireNonNull(effectiveFrom, "effectiveFrom must not be null");
        reason = requireText(reason, "reason", 1000);
        recordedBy = requireText(recordedBy, "recordedBy", 200);
    }

    private static String requireText(String value, String field, int maxLength) {
        Objects.requireNonNull(value, field + " must not be null");
        String normalized = value.trim();
        if (normalized.isEmpty() || normalized.length() > maxLength) {
            throw new IllegalArgumentException(field + " must contain 1 to " + maxLength + " characters");
        }
        return normalized;
    }
}
