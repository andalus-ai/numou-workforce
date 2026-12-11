package tech.kayys.numou.workforce.spi.port;

import tech.kayys.numou.workforce.domain.compensation.CompensationTermsCorrection;
import tech.kayys.numou.workforce.domain.employment.EmploymentId;

import java.util.List;
import java.util.concurrent.CompletionStage;

/**
 * Append-only store for compensation correction audit events.
 *
 * <p>Implementations must reject duplicate correction IDs and must never
 * update or delete an accepted correction record.
 */
public interface CompensationTermsCorrectionRepository {

    CompletionStage<CompensationTermsCorrection> append(CompensationTermsCorrection correction);

    CompletionStage<List<CompensationTermsCorrection>> findByEmployment(EmploymentId employmentId);
}
