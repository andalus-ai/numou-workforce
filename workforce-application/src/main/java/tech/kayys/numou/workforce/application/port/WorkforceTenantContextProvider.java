package tech.kayys.numou.workforce.application.port;

/**
 * Resolves the authenticated actor and verified active tenant for the current
 * application operation. Implementations belong to inbound/platform adapters;
 * application services must not infer tenant identity from business aggregates.
 */
@FunctionalInterface
public interface WorkforceTenantContextProvider {
    WorkforceTenantContext current();
}
