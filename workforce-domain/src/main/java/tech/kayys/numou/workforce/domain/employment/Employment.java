package tech.kayys.numou.workforce.domain.employment;

import tech.kayys.numou.foundation.domain.entity.AbstractAggregateRoot;
import tech.kayys.numou.workforce.domain.employment.event.EmploymentResumed;
import tech.kayys.numou.workforce.domain.employment.event.EmploymentStarted;
import tech.kayys.numou.workforce.domain.employment.event.EmploymentSuspended;
import tech.kayys.numou.workforce.domain.employment.event.EmploymentTerminated;
import tech.kayys.numou.workforce.domain.employment.event.PositionAssigned;
import tech.kayys.numou.workforce.domain.worker.WorkerId;

import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.Optional;

/**
 * Employment aggregate root representing the formal or operational relationship
 * between a Worker and an Organization.
 */
public final class Employment extends AbstractAggregateRoot<EmploymentId> {

    private static final int MAX_LIFECYCLE_REASON_LENGTH = 500;

    private final WorkerId workerId;
    private final OrganizationRef organization;
    private PositionRef position;
    private final EmploymentType type;

    private EmploymentStatus status;
    private final LocalDate startDate;
    private LocalDate endDate;
    private String terminationReason;
    private final List<PositionAssignment> positionAssignments = new ArrayList<>();

    private Employment(
            EmploymentId id,
            WorkerId workerId,
            OrganizationRef organization,
            PositionRef position,
            EmploymentType type,
            LocalDate startDate
    ) {
        super(id);
        this.workerId = Objects.requireNonNull(workerId, "WorkerId must not be null");
        this.organization = Objects.requireNonNull(organization, "OrganizationRef must not be null");
        this.position = position;
        this.type = Objects.requireNonNull(type, "EmploymentType must not be null");
        this.startDate = Objects.requireNonNull(startDate, "StartDate must not be null");
        this.status = EmploymentStatus.ACTIVE;
        if (position != null) {
            this.positionAssignments.add(PositionAssignment.open(position, startDate));
        }
    }

    public static Employment start(
            EmploymentId id,
            WorkerId workerId,
            OrganizationRef organization,
            PositionRef position,
            EmploymentType type,
            LocalDate startDate
    ) {
        Objects.requireNonNull(id, "EmploymentId must not be null");
        Employment employment = new Employment(id, workerId, organization, position, type, startDate);
        employment.raise(new EmploymentStarted(id, workerId, organization, position, type, startDate));
        return employment;
    }

    public void suspend(String reason) {
        if (status != EmploymentStatus.ACTIVE) {
            throw new IllegalStateException("Only active employment can be suspended");
        }

        String validatedReason = requireReason(reason, "Suspension reason");
        this.status = EmploymentStatus.SUSPENDED;
        this.updatedAt = Instant.now();
        incrementVersion();
        raise(new EmploymentSuspended(id, workerId, validatedReason));
    }

    public void resume() {
        if (status != EmploymentStatus.SUSPENDED) {
            throw new IllegalStateException("Only suspended employment can be resumed");
        }

        this.status = EmploymentStatus.ACTIVE;
        this.updatedAt = Instant.now();
        incrementVersion();
        raise(new EmploymentResumed(id, workerId));
    }

    public void terminate(LocalDate effectiveDate, String reason) {
        Objects.requireNonNull(effectiveDate, "Termination effective date must not be null");
        String validatedReason = requireReason(reason, "Termination reason");

        if (status == EmploymentStatus.TERMINATED) {
            throw new IllegalStateException("Employment is already terminated");
        }

        if (effectiveDate.isBefore(startDate)) {
            throw new IllegalArgumentException("Termination date cannot be before start date");
        }

        PositionAssignment latestAssignment = latestPositionAssignment();
        if (latestAssignment != null && effectiveDate.isBefore(latestAssignment.effectiveFrom())) {
            throw new IllegalArgumentException("Termination date cannot precede the latest position assignment");
        }

        if (latestAssignment != null && latestAssignment.effectiveTo() == null) {
            replaceLatestAssignment(latestAssignment.closeOn(effectiveDate));
        }

        this.status = EmploymentStatus.TERMINATED;
        this.endDate = effectiveDate;
        this.terminationReason = validatedReason;
        this.updatedAt = Instant.now();
        incrementVersion();
        raise(new EmploymentTerminated(id, workerId, effectiveDate, validatedReason));
    }

    /**
     * Compatibility method for callers that do not yet supply an effective date.
     * New integrations should call {@link #changePosition(PositionRef, LocalDate)}.
     */
    public void changePosition(PositionRef newPosition) {
        changePosition(newPosition, LocalDate.now());
    }

    /**
     * Assigns a position from an effective date while preserving the previous
     * assignment as an immutable, closed interval.
     */
    public void changePosition(PositionRef newPosition, LocalDate effectiveFrom) {
        Objects.requireNonNull(newPosition, "Position must not be null");
        Objects.requireNonNull(effectiveFrom, "Position effective date must not be null");

        if (status == EmploymentStatus.TERMINATED) {
            throw new IllegalStateException("Cannot change position of terminated employment");
        }
        if (effectiveFrom.isBefore(startDate)) {
            throw new IllegalArgumentException("Position effective date cannot be before employment start date");
        }
        if (endDate != null && effectiveFrom.isAfter(endDate)) {
            throw new IllegalArgumentException("Position effective date cannot be after employment end date");
        }
        if (Objects.equals(position, newPosition)) {
            return;
        }

        PositionAssignment previous = latestPositionAssignment();
        if (previous != null && !effectiveFrom.isAfter(previous.effectiveFrom())) {
            throw new IllegalArgumentException("Position assignments must have strictly increasing effective dates");
        }

        PositionRef previousPosition = position;
        if (previous != null) {
            replaceLatestAssignment(previous.closeOn(effectiveFrom.minusDays(1)));
        }
        positionAssignments.add(PositionAssignment.open(newPosition, effectiveFrom));
        this.position = newPosition;
        this.updatedAt = Instant.now();
        incrementVersion();
        raise(new PositionAssigned(id, workerId, previousPosition, newPosition, effectiveFrom));
    }

    /**
     * Returns the position assigned at the supplied business date.
     */
    public Optional<PositionRef> positionOn(LocalDate date) {
        Objects.requireNonNull(date, "Position lookup date must not be null");
        return positionAssignments.stream()
                .filter(assignment -> assignment.contains(date))
                .map(PositionAssignment::position)
                .findFirst();
    }

    /**
     * Returns an immutable snapshot of the employment's complete position history.
     */
    public List<PositionAssignment> positionAssignments() {
        return List.copyOf(positionAssignments);
    }

    private PositionAssignment latestPositionAssignment() {
        return positionAssignments.isEmpty() ? null : positionAssignments.get(positionAssignments.size() - 1);
    }

    private void replaceLatestAssignment(PositionAssignment replacement) {
        positionAssignments.set(positionAssignments.size() - 1, replacement);
    }

    private static String requireReason(String reason, String fieldName) {
        Objects.requireNonNull(reason, fieldName + " must not be null");
        String normalized = reason.trim();
        if (normalized.isEmpty()) {
            throw new IllegalArgumentException(fieldName + " must not be blank");
        }
        if (normalized.length() > MAX_LIFECYCLE_REASON_LENGTH) {
            throw new IllegalArgumentException(
                    fieldName + " must not exceed " + MAX_LIFECYCLE_REASON_LENGTH + " characters"
            );
        }
        return normalized;
    }

    public WorkerId workerId() {
        return workerId;
    }

    public OrganizationRef organization() {
        return organization;
    }

    public PositionRef position() {
        return position;
    }

    public EmploymentType type() {
        return type;
    }

    public EmploymentStatus status() {
        return status;
    }

    public LocalDate startDate() {
        return startDate;
    }

    public LocalDate endDate() {
        return endDate;
    }

    public String terminationReason() {
        return terminationReason;
    }
}
