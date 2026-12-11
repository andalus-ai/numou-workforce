package tech.kayys.numou.workforce.adapter.memory;

import tech.kayys.numou.workforce.domain.compensation.CompensationTerms;
import tech.kayys.numou.workforce.domain.compensation.CompensationTermsId;
import tech.kayys.numou.workforce.domain.employment.EmploymentId;
import tech.kayys.numou.workforce.spi.port.CompensationTermsRepository;

import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionStage;
import java.util.concurrent.ConcurrentHashMap;

public class InMemoryCompensationTermsRepository implements CompensationTermsRepository {

    private final Map<CompensationTermsId, CompensationTerms> store = new ConcurrentHashMap<>();

    @Override
    public synchronized CompletionStage<CompensationTerms> save(CompensationTerms terms) {
        boolean overlaps = store.values().stream()
                .filter(existing -> !existing.getId().equals(terms.getId()))
                .filter(existing -> existing.employmentId().equals(terms.employmentId()))
                .anyMatch(existing -> intervalsOverlap(
                        existing.effectiveFrom(), existing.effectiveTo(),
                        terms.effectiveFrom(), terms.effectiveTo()
                ));
        if (overlaps) {
            return CompletableFuture.failedFuture(
                    new IllegalStateException("Compensation terms overlap an existing revision"));
        }
        store.put(terms.getId(), terms);
        return CompletableFuture.completedFuture(terms);
    }

    private boolean intervalsOverlap(LocalDate firstStart, LocalDate firstEnd,
                                     LocalDate secondStart, LocalDate secondEnd) {
        boolean firstEndsAfterSecondStarts = firstEnd == null || !firstEnd.isBefore(secondStart);
        boolean secondEndsAfterFirstStarts = secondEnd == null || !secondEnd.isBefore(firstStart);
        return firstEndsAfterSecondStarts && secondEndsAfterFirstStarts;
    }

    @Override
    public CompletionStage<Optional<CompensationTerms>> findById(CompensationTermsId id) {
        return CompletableFuture.completedFuture(Optional.ofNullable(store.get(id)));
    }

    @Override
    public CompletionStage<Boolean> existsById(CompensationTermsId id) {
        return CompletableFuture.completedFuture(store.containsKey(id));
    }

    @Override
    public CompletionStage<Void> delete(CompensationTerms e) {
        store.remove(e.getId());
        return CompletableFuture.completedFuture(null);
    }

    @Override
    public CompletionStage<Void> deleteById(CompensationTermsId id) {
        store.remove(id);
        return CompletableFuture.completedFuture(null);
    }

    @Override
    public CompletionStage<List<CompensationTerms>> findByEmployment(EmploymentId employmentId) {
        List<CompensationTerms> list = store.values().stream()
                .filter(t -> t.employmentId().equals(employmentId))
                .toList();
        return CompletableFuture.completedFuture(list);
    }

    @Override
    public CompletionStage<Optional<CompensationTerms>> findEffective(EmploymentId employmentId, LocalDate date) {
        Optional<CompensationTerms> opt = store.values().stream()
                .filter(t -> t.employmentId().equals(employmentId) && t.isEffectiveOn(date))
                .findFirst();
        return CompletableFuture.completedFuture(opt);
    }
}
