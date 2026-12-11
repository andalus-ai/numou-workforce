package tech.kayys.numou.workforce.adapter.memory;

import org.junit.jupiter.api.Test;
import tech.kayys.numou.workforce.domain.compensation.CompensationTermsCorrection;
import tech.kayys.numou.workforce.domain.compensation.CompensationTermsId;
import tech.kayys.numou.workforce.domain.employment.EmploymentId;

import java.time.LocalDate;
import java.util.concurrent.CompletionException;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class InMemoryCompensationTermsCorrectionRepositoryTest {

    @Test
    void append_persistsImmutableAuditRecordAndScopesQueriesByEmployment() {
        InMemoryCompensationTermsCorrectionRepository repository =
                new InMemoryCompensationTermsCorrectionRepository();
        EmploymentId employmentId = EmploymentId.generate();
        CompensationTermsCorrection correction = correction(employmentId);

        repository.append(correction).toCompletableFuture().join();

        assertThat(repository.findByEmployment(employmentId).toCompletableFuture().join())
                .containsExactly(correction);
        assertThat(repository.findByEmployment(EmploymentId.generate()).toCompletableFuture().join())
                .isEmpty();
    }

    @Test
    void append_rejectsDuplicateCorrectionLink() {
        InMemoryCompensationTermsCorrectionRepository repository =
                new InMemoryCompensationTermsCorrectionRepository();
        EmploymentId employmentId = EmploymentId.generate();
        CompensationTermsId oldTerms = CompensationTermsId.generate();
        CompensationTermsId newTerms = CompensationTermsId.generate();
        CompensationTermsCorrection correction = new CompensationTermsCorrection(
                java.util.UUID.randomUUID(), employmentId, oldTerms, newTerms,
                LocalDate.of(2026, 3, 1), "Correction", "operator", java.time.Instant.now());
        repository.append(correction).toCompletableFuture().join();

        CompensationTermsCorrection duplicate = new CompensationTermsCorrection(
                java.util.UUID.randomUUID(), employmentId, oldTerms, newTerms,
                LocalDate.of(2026, 3, 1), "Duplicate request", "operator", java.time.Instant.now());

        assertThatThrownBy(() -> repository.append(duplicate).toCompletableFuture().join())
                .isInstanceOf(CompletionException.class)
                .hasCauseInstanceOf(IllegalStateException.class);
        assertThat(repository.findByEmployment(employmentId).toCompletableFuture().join())
                .containsExactly(correction);
    }

    private CompensationTermsCorrection correction(EmploymentId employmentId) {
        return CompensationTermsCorrection.record(
                employmentId, CompensationTermsId.generate(), CompensationTermsId.generate(),
                LocalDate.of(2026, 3, 1), "Retroactive compensation correction", "hr-admin"
        );
    }
}
