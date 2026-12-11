package tech.kayys.numou.workforce.domain.employment.event;

import tech.kayys.numou.foundation.domain.event.DomainEvent;
import tech.kayys.numou.workforce.domain.employment.EmploymentId;
import tech.kayys.numou.workforce.domain.employment.PositionRef;
import tech.kayys.numou.workforce.domain.worker.WorkerId;

import java.time.Instant;
import java.time.LocalDate;
import java.util.UUID;

/**
 * Raised when an employment receives a new effective-dated position assignment.
 */
public record PositionAssigned(
        UUID eventId,
        Instant occurredAt,
        EmploymentId employmentId,
        WorkerId workerId,
        PositionRef previousPosition,
        PositionRef newPosition,
        LocalDate effectiveFrom
) implements DomainEvent {

    public PositionAssigned(
            EmploymentId employmentId,
            WorkerId workerId,
            PositionRef previousPosition,
            PositionRef newPosition,
            LocalDate effectiveFrom
    ) {
        this(UUID.randomUUID(), Instant.now(), employmentId, workerId,
                previousPosition, newPosition, effectiveFrom);
    }

    @Override
    public String eventType() {
        return "workforce.employment.position-assigned";
    }
}
