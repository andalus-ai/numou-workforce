package tech.kayys.numou.workforce.application.command;

import io.smallrye.mutiny.Uni;
import tech.kayys.numou.foundation.application.command.CommandHandler;
import tech.kayys.numou.foundation.application.result.ApplicationError;
import tech.kayys.numou.foundation.application.result.Result;
import tech.kayys.numou.foundation.domain.event.DomainEvent;
import tech.kayys.numou.workforce.domain.compensation.CompensationTerms;
import tech.kayys.numou.workforce.domain.compensation.CompensationTermsCorrection;
import tech.kayys.numou.workforce.domain.compensation.CompensationTermsId;
import tech.kayys.numou.workforce.spi.port.CompensationRevisionStore;
import tech.kayys.numou.workforce.spi.port.CompensationTermsRepository;

import java.util.List;
import java.util.Objects;

/** Coordinates an audited correction through the atomic persistence boundary. */
public final class CorrectCompensationTermsHandler implements
        CommandHandler<CorrectCompensationTermsCommand, Result<CompensationTermsId>> {

    private final CompensationTermsRepository termsRepository;
    private final CompensationRevisionStore revisionStore;

    public CorrectCompensationTermsHandler(
            CompensationTermsRepository termsRepository,
            CompensationRevisionStore revisionStore
    ) {
        this.termsRepository = Objects.requireNonNull(termsRepository);
        this.revisionStore = Objects.requireNonNull(revisionStore);
    }

    @Override
    public Uni<Result<CompensationTermsId>> handle(CorrectCompensationTermsCommand command) {
        return Uni.createFrom().completionStage(termsRepository.findById(command.supersededTermsId()))
                .chain(optional -> {
                    if (optional.isEmpty()) {
                        return Uni.createFrom().item(Result.failure(ApplicationError.of(
                                "COMPENSATION_TERMS_NOT_FOUND", "Superseded compensation terms not found")));
                    }
                    CompensationTerms superseded = optional.get();
                    CompensationTerms replacement;
                    CompensationTermsCorrection correction;
                    try {
                        replacement = CompensationTerms.create(
                                CompensationTermsId.generate(),
                                superseded.employmentId(),
                                command.replacementBasePay(),
                                command.replacementPayFrequency(),
                                command.effectiveFrom());
                        correction = CompensationTermsCorrection.record(
                                superseded.employmentId(),
                                superseded.getId(),
                                replacement.getId(),
                                command.effectiveFrom(),
                                command.reason(),
                                command.recordedBy());
                    } catch (RuntimeException invalid) {
                        return Uni.createFrom().item(Result.failure(ApplicationError.of(
                                "INVALID_COMPENSATION_CORRECTION", invalid.getMessage())));
                    }

                    List<DomainEvent> events = replacement.pullDomainEvents();
                    return Uni.createFrom().completionStage(
                                    revisionStore.revise(superseded, replacement, correction, events))
                            .replaceWith(Result.success(replacement.getId()));
                });
    }
}
