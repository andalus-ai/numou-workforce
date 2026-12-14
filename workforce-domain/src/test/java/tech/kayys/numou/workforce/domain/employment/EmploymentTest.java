package tech.kayys.numou.workforce.domain.employment;

import org.junit.jupiter.api.Test;
import tech.kayys.numou.foundation.domain.tenant.TenantId;
import tech.kayys.numou.workforce.domain.employment.event.EmploymentStarted;
import tech.kayys.numou.workforce.domain.employment.event.EmploymentSuspended;
import tech.kayys.numou.workforce.domain.employment.event.EmploymentTerminated;
import tech.kayys.numou.workforce.domain.employment.event.PositionAssigned;
import tech.kayys.numou.workforce.domain.worker.WorkerId;

import java.time.LocalDate;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class EmploymentTest {

    @Test
    void shouldStartEmploymentAndEmitEvent() {
        var id = EmploymentId.generate();
        var workerId = WorkerId.generate();
        var orgRef = OrganizationRef.of(UUID.randomUUID());
        var posRef = PositionRef.of(UUID.randomUUID());
        var startDate = LocalDate.of(2026, 1, 1);

        var employment = Employment.start(id, TenantId.generate(), workerId, orgRef, posRef, EmploymentType.PERMANENT, startDate);

        assertThat(employment.id()).isEqualTo(id);
        assertThat(employment.workerId()).isEqualTo(workerId);
        assertThat(employment.organization()).isEqualTo(orgRef);
        assertThat(employment.position()).isEqualTo(posRef);
        assertThat(employment.status()).isEqualTo(EmploymentStatus.ACTIVE);

        var events = employment.pullDomainEvents();
        assertThat(events).hasSize(1);
        assertThat(events.get(0)).isInstanceOf(EmploymentStarted.class);
    }

    @Test
    void shouldSuspendResumeAndTerminateEmployment() {
        var employment = newEmployment();
        employment.pullDomainEvents();

        employment.suspend("  Unpaid sabbatical  ");
        assertThat(employment.status()).isEqualTo(EmploymentStatus.SUSPENDED);
        var suspendedEvents = employment.pullDomainEvents();
        assertThat(suspendedEvents).hasSize(1);
        assertThat(suspendedEvents.get(0)).isInstanceOf(EmploymentSuspended.class);

        employment.resume();
        assertThat(employment.status()).isEqualTo(EmploymentStatus.ACTIVE);

        employment.terminate(LocalDate.of(2026, 12, 31), "  Contract completed  ");
        assertThat(employment.status()).isEqualTo(EmploymentStatus.TERMINATED);
        assertThat(employment.endDate()).isEqualTo(LocalDate.of(2026, 12, 31));
        assertThat(employment.terminationReason()).isEqualTo("Contract completed");
        assertThat(employment.pullDomainEvents())
                .filteredOn(event -> event instanceof EmploymentTerminated)
                .hasSize(1);
    }

    @Test
    void shouldRejectBlankOrOversizedSuspensionReasonWithoutChangingState() {
        var employment = newEmployment();

        assertThatThrownBy(() -> employment.suspend("  "))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> employment.suspend("x".repeat(501)))
                .isInstanceOf(IllegalArgumentException.class);

        assertThat(employment.status()).isEqualTo(EmploymentStatus.ACTIVE);
        assertThat(employment.getVersion()).isZero();
        assertThat(employment.pullDomainEvents()).hasSize(1);
    }

    @Test
    void shouldRejectInvalidTerminationReasonWithoutChangingState() {
        var employment = newEmployment();

        assertThatThrownBy(() -> employment.terminate(LocalDate.of(2026, 12, 31), " "))
                .isInstanceOf(IllegalArgumentException.class);

        assertThat(employment.status()).isEqualTo(EmploymentStatus.ACTIVE);
        assertThat(employment.endDate()).isNull();
        assertThat(employment.terminationReason()).isNull();
        assertThat(employment.getVersion()).isZero();
    }

    @Test
    void shouldRejectTerminationBeforeStartDate() {
        var employment = Employment.start(
                EmploymentId.generate(),
                TenantId.generate(),
                WorkerId.generate(),
                OrganizationRef.of(UUID.randomUUID()),
                PositionRef.of(UUID.randomUUID()),
                EmploymentType.PERMANENT,
                LocalDate.of(2026, 6, 1)
        );

        assertThatThrownBy(() -> employment.terminate(LocalDate.of(2026, 5, 1), "Invalid date"))
                .isInstanceOf(IllegalArgumentException.class);
        assertThat(employment.status()).isEqualTo(EmploymentStatus.ACTIVE);
        assertThat(employment.endDate()).isNull();
    }

    @Test
    void shouldRejectChangesAfterTerminationAndDuplicateTermination() {
        var employment = newEmployment();
        employment.terminate(LocalDate.of(2026, 12, 31), "Contract completed");

        assertThatThrownBy(() -> employment.terminate(LocalDate.of(2026, 12, 31), "Duplicate"))
                .isInstanceOf(IllegalStateException.class);
        assertThatThrownBy(() -> employment.changePosition(PositionRef.of(UUID.randomUUID())))
                .isInstanceOf(IllegalStateException.class);
    }

    @Test
    void shouldNotIncrementVersionWhenPositionDoesNotChange() {
        var position = PositionRef.of(UUID.randomUUID());
        var employment = Employment.start(
                EmploymentId.generate(),
                WorkerId.generate(),
                OrganizationRef.of(UUID.randomUUID()),
                position,
                EmploymentType.PERMANENT,
                LocalDate.of(2026, 1, 1)
        );

        employment.changePosition(position);

        assertThat(employment.position()).isEqualTo(position);
        assertThat(employment.getVersion()).isZero();
    }


    @Test
    void shouldPreserveEffectiveDatedPositionHistoryAndEmitEvent() {
        var originalPosition = PositionRef.of(UUID.randomUUID());
        var nextPosition = PositionRef.of(UUID.randomUUID());
        var employment = Employment.start(
                EmploymentId.generate(),
                WorkerId.generate(),
                OrganizationRef.of(UUID.randomUUID()),
                originalPosition,
                EmploymentType.PERMANENT,
                LocalDate.of(2026, 1, 1)
        );
        employment.pullDomainEvents();

        employment.changePosition(nextPosition, LocalDate.of(2026, 6, 1));

        assertThat(employment.position()).isEqualTo(nextPosition);
        assertThat(employment.positionAssignments()).containsExactly(
                new PositionAssignment(originalPosition, LocalDate.of(2026, 1, 1), LocalDate.of(2026, 5, 31)),
                new PositionAssignment(nextPosition, LocalDate.of(2026, 6, 1), null)
        );
        assertThat(employment.positionOn(LocalDate.of(2026, 5, 31))).contains(originalPosition);
        assertThat(employment.positionOn(LocalDate.of(2026, 6, 1))).contains(nextPosition);
        assertThat(employment.positionOn(LocalDate.of(2025, 12, 31))).isEmpty();
        assertThat(employment.pullDomainEvents())
                .singleElement()
                .isInstanceOf(PositionAssigned.class);
        assertThat(employment.getVersion()).isEqualTo(1);
    }

    @Test
    void shouldRejectBackdatedPositionAssignmentWithoutMutatingHistory() {
        var employment = newEmployment();
        var originalHistory = employment.positionAssignments();

        assertThatThrownBy(() -> employment.changePosition(
                PositionRef.of(UUID.randomUUID()), LocalDate.of(2025, 12, 31)))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> employment.changePosition(
                PositionRef.of(UUID.randomUUID()), LocalDate.of(2026, 1, 1)))
                .isInstanceOf(IllegalArgumentException.class);

        assertThat(employment.positionAssignments()).isEqualTo(originalHistory);
        assertThat(employment.getVersion()).isZero();
        assertThat(employment.pullDomainEvents()).hasSize(1);
    }

    @Test
    void shouldClosePositionAssignmentOnEmploymentTermination() {
        var employment = newEmployment();

        employment.terminate(LocalDate.of(2026, 12, 31), "Contract completed");

        assertThat(employment.positionAssignments())
                .singleElement()
                .satisfies(assignment -> assertThat(assignment.effectiveTo())
                        .isEqualTo(LocalDate.of(2026, 12, 31)));
        assertThat(employment.positionOn(LocalDate.of(2026, 12, 31))).isPresent();
        assertThat(employment.positionOn(LocalDate.of(2027, 1, 1))).isEmpty();
    }

    @Test
    void shouldRejectTerminationBeforeLatestPositionAssignment() {
        var employment = newEmployment();
        employment.changePosition(PositionRef.of(UUID.randomUUID()), LocalDate.of(2026, 7, 1));

        assertThatThrownBy(() -> employment.terminate(
                LocalDate.of(2026, 6, 30), "Contract completed"))
                .isInstanceOf(IllegalArgumentException.class);

        assertThat(employment.status()).isEqualTo(EmploymentStatus.ACTIVE);
        assertThat(employment.endDate()).isNull();
        assertThat(employment.positionAssignments()).hasSize(2);
    }

    private static Employment newEmployment() {
        return Employment.start(
                EmploymentId.generate(),
                TenantId.generate(),
                WorkerId.generate(),
                OrganizationRef.of(UUID.randomUUID()),
                PositionRef.of(UUID.randomUUID()),
                EmploymentType.FIXED_TERM,
                LocalDate.of(2026, 1, 1)
        );
    }
}
