package tech.kayys.numou.workforce.adapter.memory;

import tech.kayys.numou.workforce.domain.compensation.CompensationTermsCorrection;
import tech.kayys.numou.workforce.domain.employment.EmploymentId;
import tech.kayys.numou.workforce.spi.port.CompensationTermsCorrectionRepository;

import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionStage;
import java.util.concurrent.ConcurrentHashMap;

public class InMemoryCompensationTermsCorrectionRepository implements CompensationTermsCorrectionRepository {

    private final Map<java.util.UUID, CompensationTermsCorrection> records = new ConcurrentHashMap<>();

    @Override
    public synchronized CompletionStage<CompensationTermsCorrection> append(CompensationTermsCorrection correction) {
        if (records.containsKey(correction.correctionId())) {
            return CompletableFuture.failedFuture(
                    new IllegalStateException("Compensation correction already recorded: " + correction.correctionId()));
        }
        boolean duplicateLink = records.values().stream().anyMatch(existing ->
                existing.employmentId().equals(correction.employmentId())
                        && existing.supersededTermsId().equals(correction.supersededTermsId())
                        && existing.replacementTermsId().equals(correction.replacementTermsId()));
        if (duplicateLink) {
            return CompletableFuture.failedFuture(
                    new IllegalStateException("This compensation revision correction is already recorded"));
        }
        records.put(correction.correctionId(), correction);
        return CompletableFuture.completedFuture(correction);
    }

    @Override
    public CompletionStage<List<CompensationTermsCorrection>> findByEmployment(EmploymentId employmentId) {
        List<CompensationTermsCorrection> result = records.values().stream()
                .filter(record -> record.employmentId().equals(employmentId))
                .sorted(Comparator.comparing(CompensationTermsCorrection::recordedAt)
                        .thenComparing(CompensationTermsCorrection::correctionId))
                .toList();
        return CompletableFuture.completedFuture(result);
    }
}
