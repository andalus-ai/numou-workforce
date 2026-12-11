package tech.kayys.numou.workforce.adapter.memory;

import org.junit.jupiter.api.Test;
import tech.kayys.numou.foundation.domain.valueobject.Currency;
import tech.kayys.numou.foundation.domain.valueobject.Money;
import tech.kayys.numou.workforce.domain.compensation.CompensationTerms;
import tech.kayys.numou.workforce.domain.compensation.CompensationTermsId;
import tech.kayys.numou.workforce.domain.compensation.PayFrequency;
import tech.kayys.numou.workforce.domain.employment.EmploymentId;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.concurrent.CompletionException;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class InMemoryCompensationTermsRepositoryTest {

    private static final Money BASE_PAY = Money.of(BigDecimal.valueOf(1_000_000), Currency.of("IDR"));

    @Test
    void save_rejectsOverlappingIntervalsForSameEmployment() {
        InMemoryCompensationTermsRepository repository = new InMemoryCompensationTermsRepository();
        EmploymentId employmentId = EmploymentId.generate();
        CompensationTerms first = terms(employmentId, LocalDate.of(2026, 1, 1));
        first.end(LocalDate.of(2026, 6, 30));
        repository.save(first).toCompletableFuture().join();

        CompensationTerms overlapping = terms(employmentId, LocalDate.of(2026, 6, 30));

        assertThatThrownBy(() -> repository.save(overlapping).toCompletableFuture().join())
                .isInstanceOf(CompletionException.class)
                .hasCauseInstanceOf(IllegalStateException.class);
        assertThat(repository.findByEmployment(employmentId).toCompletableFuture().join())
                .containsExactly(first);
    }

    @Test
    void save_allowsAdjacentNonOverlappingIntervals() {
        InMemoryCompensationTermsRepository repository = new InMemoryCompensationTermsRepository();
        EmploymentId employmentId = EmploymentId.generate();
        CompensationTerms first = terms(employmentId, LocalDate.of(2026, 1, 1));
        first.end(LocalDate.of(2026, 6, 30));
        CompensationTerms next = terms(employmentId, LocalDate.of(2026, 7, 1));

        repository.save(first).toCompletableFuture().join();
        repository.save(next).toCompletableFuture().join();

        assertThat(repository.findByEmployment(employmentId).toCompletableFuture().join())
                .containsExactlyInAnyOrder(first, next);
        assertThat(repository.findEffective(employmentId, LocalDate.of(2026, 6, 30))
                .toCompletableFuture().join()).contains(first);
        assertThat(repository.findEffective(employmentId, LocalDate.of(2026, 7, 1))
                .toCompletableFuture().join()).contains(next);
    }

    @Test
    void save_allowsOverlappingIntervalsForDifferentEmployments() {
        InMemoryCompensationTermsRepository repository = new InMemoryCompensationTermsRepository();

        EmploymentId firstEmployment = EmploymentId.generate();
        EmploymentId secondEmployment = EmploymentId.generate();
        repository.save(terms(firstEmployment, LocalDate.of(2026, 1, 1)))
                .toCompletableFuture().join();
        repository.save(terms(secondEmployment, LocalDate.of(2026, 1, 1)))
                .toCompletableFuture().join();

        assertThat(repository.findByEmployment(firstEmployment).toCompletableFuture().join()).hasSize(1);
        assertThat(repository.findByEmployment(secondEmployment).toCompletableFuture().join()).hasSize(1);
    }

    private CompensationTerms terms(EmploymentId employmentId, LocalDate effectiveFrom) {
        return CompensationTerms.create(
                CompensationTermsId.generate(),
                employmentId,
                BASE_PAY,
                PayFrequency.MONTHLY,
                effectiveFrom
        );
    }
}
