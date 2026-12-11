package tech.kayys.numou.workforce.domain.employment;

import java.time.LocalDate;
import java.util.Objects;

/**
 * Immutable effective-dated position assignment. Both boundaries are inclusive;
 * a null effectiveTo denotes an open-ended assignment.
 */
public record PositionAssignment(
        PositionRef position,
        LocalDate effectiveFrom,
        LocalDate effectiveTo
) {

    public PositionAssignment {
        Objects.requireNonNull(position, "Position must not be null");
        Objects.requireNonNull(effectiveFrom, "Effective-from date must not be null");
        if (effectiveTo != null && effectiveTo.isBefore(effectiveFrom)) {
            throw new IllegalArgumentException("Effective-to date cannot be before effective-from date");
        }
    }

    public static PositionAssignment open(PositionRef position, LocalDate effectiveFrom) {
        return new PositionAssignment(position, effectiveFrom, null);
    }

    public boolean contains(LocalDate date) {
        Objects.requireNonNull(date, "Date must not be null");
        return !date.isBefore(effectiveFrom) && (effectiveTo == null || !date.isAfter(effectiveTo));
    }

    public PositionAssignment closeOn(LocalDate effectiveTo) {
        if (this.effectiveTo != null) {
            throw new IllegalStateException("Position assignment is already closed");
        }
        return new PositionAssignment(position, effectiveFrom, effectiveTo);
    }
}
