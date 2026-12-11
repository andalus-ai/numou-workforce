package tech.kayys.numou.workforce.domain.compensation;

import tech.kayys.numou.foundation.domain.entity.AbstractAggregateRoot;
import tech.kayys.numou.foundation.domain.valueobject.Money;
import tech.kayys.numou.workforce.domain.compensation.event.CompensationTermsCreated;
import tech.kayys.numou.workforce.domain.compensation.event.CompensationTermsEnded;
import tech.kayys.numou.workforce.domain.employment.EmploymentId;
import tech.kayys.numou.workforce.domain.paycomponent.PayComponentId;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

/**
 * Agreed, effective-dated compensation terms for one employment relationship.
 *
 * <p>Historical terms remain queryable after they are ended. A new terms
 * revision must start after the previous revision's inclusive end date.
 */
public final class CompensationTerms extends AbstractAggregateRoot<CompensationTermsId> {

    private final EmploymentId employmentId;
    private final Money basePay;
    private final PayFrequency payFrequency;
    private final List<CompensationComponent> components;
    private final LocalDate effectiveFrom;
    private LocalDate effectiveTo;
    private CompensationTermsStatus status;

    private CompensationTerms(
            CompensationTermsId id,
            EmploymentId employmentId,
            Money basePay,
            PayFrequency payFrequency,
            LocalDate effectiveFrom
    ) {
        super(Objects.requireNonNull(id, "id must not be null"));
        this.employmentId = Objects.requireNonNull(employmentId, "employmentId must not be null");
        this.basePay = Objects.requireNonNull(basePay, "basePay must not be null");
        if (basePay.isNegative()) {
            throw new IllegalArgumentException("Base pay cannot be negative");
        }
        this.payFrequency = Objects.requireNonNull(payFrequency, "payFrequency must not be null");
        this.effectiveFrom = Objects.requireNonNull(effectiveFrom, "effectiveFrom must not be null");
        this.status = CompensationTermsStatus.ACTIVE;
        this.components = new ArrayList<>();
    }

    public static CompensationTerms create(
            CompensationTermsId id,
            EmploymentId employmentId,
            Money basePay,
            PayFrequency payFrequency,
            LocalDate effectiveFrom
    ) {
        CompensationTerms terms = new CompensationTerms(id, employmentId, basePay, payFrequency, effectiveFrom);
        terms.raise(new CompensationTermsCreated(id, employmentId, basePay, payFrequency, effectiveFrom));
        return terms;
    }

    /**
     * Reconstitutes persisted state without leaving creation or end events pending.
     */
    public static CompensationTerms reconstitute(
            CompensationTermsId id,
            EmploymentId employmentId,
            Money basePay,
            PayFrequency payFrequency,
            LocalDate effectiveFrom,
            LocalDate effectiveTo,
            CompensationTermsStatus status,
            List<CompensationComponent> components
    ) {
        Objects.requireNonNull(status, "status must not be null");
        CompensationTerms terms = new CompensationTerms(id, employmentId, basePay, payFrequency, effectiveFrom);
        for (CompensationComponent component : Objects.requireNonNull(components, "components must not be null")) {
            terms.addComponent(component);
        }
        if (status == CompensationTermsStatus.ENDED) {
            if (effectiveTo == null) {
                throw new IllegalArgumentException("Ended compensation terms require an end date");
            }
            terms.end(effectiveTo);
        } else if (effectiveTo != null) {
            throw new IllegalArgumentException("Active compensation terms cannot have an end date");
        }
        terms.pullDomainEvents();
        return terms;
    }

    public void addComponent(CompensationComponent component) {
        Objects.requireNonNull(component, "component must not be null");
        requireActive("add component");
        if (!basePay.currency().equals(component.amount().currency())) {
            throw new IllegalArgumentException("Compensation component currency must match base pay currency");
        }
        if (components.stream().anyMatch(existing -> existing.componentId().equals(component.componentId()))) {
            throw new IllegalArgumentException("Compensation component already exists: " + component.componentId());
        }
        components.add(component);
    }

    public void removeComponent(PayComponentId componentId) {
        Objects.requireNonNull(componentId, "componentId must not be null");
        requireActive("remove component");
        components.removeIf(c -> c.componentId().equals(componentId));
    }

    public void end(LocalDate effectiveTo) {
        Objects.requireNonNull(effectiveTo, "effectiveTo must not be null");
        requireActive("end");
        if (effectiveTo.isBefore(effectiveFrom)) {
            throw new IllegalArgumentException("End date cannot precede effective date");
        }
        this.effectiveTo = effectiveTo;
        this.status = CompensationTermsStatus.ENDED;
        raise(new CompensationTermsEnded(getId(), employmentId, effectiveTo));
    }

    /**
     * Tests the business-date interval, independent of the record's current
     * lifecycle status. Ended terms remain effective for their historical dates.
     */
    public boolean isEffectiveOn(LocalDate date) {
        Objects.requireNonNull(date, "date must not be null");
        return !date.isBefore(effectiveFrom)
                && (effectiveTo == null || !date.isAfter(effectiveTo));
    }

    private void requireActive(String operation) {
        if (status != CompensationTermsStatus.ACTIVE) {
            throw new IllegalStateException("Cannot " + operation + " non-active compensation terms");
        }
    }

    public EmploymentId employmentId() {
        return employmentId;
    }

    public Money basePay() {
        return basePay;
    }

    public PayFrequency payFrequency() {
        return payFrequency;
    }

    public List<CompensationComponent> components() {
        return List.copyOf(components);
    }

    public LocalDate effectiveFrom() {
        return effectiveFrom;
    }

    public LocalDate effectiveTo() {
        return effectiveTo;
    }

    public CompensationTermsStatus status() {
        return status;
    }
}
