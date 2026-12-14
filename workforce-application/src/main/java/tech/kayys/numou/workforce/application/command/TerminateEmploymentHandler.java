package tech.kayys.numou.workforce.application.command;

import io.smallrye.mutiny.Uni;
import tech.kayys.numou.foundation.application.command.CommandHandler;
import tech.kayys.numou.foundation.application.event.EventPublisher;
import tech.kayys.numou.foundation.application.result.ApplicationError;
import tech.kayys.numou.foundation.application.result.Result;
import tech.kayys.numou.workforce.application.port.WorkforceTenantContextProvider;
import tech.kayys.numou.workforce.domain.employment.EmploymentId;
import tech.kayys.numou.workforce.spi.port.EmploymentRepository;

import java.util.Objects;

public final class TerminateEmploymentHandler
        implements CommandHandler<TerminateEmploymentCommand, Result<EmploymentId>> {

    private final EmploymentRepository employmentRepository;
    private final EventPublisher eventPublisher;
    private final WorkforceTenantContextProvider tenantContextProvider;

    public TerminateEmploymentHandler(
            EmploymentRepository employmentRepository,
            EventPublisher eventPublisher,
            WorkforceTenantContextProvider tenantContextProvider) {
        this.employmentRepository = Objects.requireNonNull(employmentRepository);
        this.eventPublisher = Objects.requireNonNull(eventPublisher);
        this.tenantContextProvider = Objects.requireNonNull(tenantContextProvider);
    }

    @Override
    public Uni<Result<EmploymentId>> handle(TerminateEmploymentCommand command) {
        var tenantContext = tenantContextProvider.current();
        return Uni.createFrom()
                .completionStage(employmentRepository.findById(tenantContext.tenantId(), command.employmentId()))
                .onItem()
                .transformToUni(opt -> {
                    if (opt.isEmpty()) {
                        return Uni.createFrom().item(
                                Result.failure(
                                        ApplicationError.of(
                                                "EMPLOYMENT_NOT_FOUND",
                                                "Employment not found: " + command.employmentId().value()
                                        )
                                )
                        );
                    }

                    var employment = opt.get();
                    try {
                        employment.terminate(command.effectiveDate(), command.reason());
                    } catch (Exception e) {
                        return Uni.createFrom().item(
                                Result.failure(ApplicationError.of("TERMINATION_FAILED", e.getMessage()))
                        );
                    }

                    return Uni.createFrom()
                            .completionStage(employmentRepository.save(employment))
                            .onItem()
                            .transformToUni(saved -> eventPublisher
                                    .publish(saved.pullDomainEvents())
                                    .replaceWith(Result.success(saved.id())));
                });
    }
}
