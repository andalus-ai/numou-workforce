package tech.kayys.numou.workforce.spi.port;

import tech.kayys.numou.workforce.domain.compensation.CompensationTerms;
import tech.kayys.numou.workforce.domain.compensation.CompensationTermsCorrection;
import tech.kayys.numou.foundation.domain.event.DomainEvent;
import java.util.List;

import java.util.concurrent.CompletionStage;

/**
 * Atomic persistence boundary for a compensation revision.
 * Implementations must commit the superseded interval, replacement terms,
 * component rows and correction audit record together or roll all of them back.
 */
public interface CompensationRevisionStore {
    CompletionStage<CompensationTermsCorrection> revise(
            CompensationTerms superseded,
            CompensationTerms replacement,
            CompensationTermsCorrection correction,
            List<DomainEvent> additionalEvents
    );
}
