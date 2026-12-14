-- Employment ownership is anchored to a tenant-bound Worker.
-- The composite FK prevents an employment from referencing a worker in another tenant.
CREATE TABLE workforce_employments (
    id UUID PRIMARY KEY,
    tenant_id UUID NOT NULL,
    worker_id UUID NOT NULL,
    organization_id UUID NOT NULL,
    position_id UUID,
    employment_type VARCHAR(32) NOT NULL,
    status VARCHAR(16) NOT NULL CHECK (status IN ('ACTIVE', 'SUSPENDED', 'TERMINATED')),
    start_date DATE NOT NULL,
    end_date DATE,
    termination_reason VARCHAR(500),
    created_at TIMESTAMPTZ NOT NULL,
    updated_at TIMESTAMPTZ NOT NULL,
    version INTEGER NOT NULL CHECK (version >= 0),
    CONSTRAINT uq_workforce_employment_tenant_id UNIQUE (tenant_id, id),
    CONSTRAINT fk_workforce_employment_worker
        FOREIGN KEY (tenant_id, worker_id)
        REFERENCES workforce_workers (tenant_id, id)
        ON DELETE RESTRICT,
    CONSTRAINT ck_workforce_employment_dates
        CHECK (end_date IS NULL OR end_date >= start_date),
    CONSTRAINT ck_workforce_employment_termination
        CHECK (
            (status = 'TERMINATED' AND end_date IS NOT NULL AND termination_reason IS NOT NULL
                AND length(btrim(termination_reason)) > 0)
            OR
            (status <> 'TERMINATED' AND end_date IS NULL AND termination_reason IS NULL)
        )
);

CREATE INDEX ix_workforce_employment_tenant_worker
    ON workforce_employments (tenant_id, worker_id, start_date DESC);
CREATE INDEX ix_workforce_employment_tenant_organization
    ON workforce_employments (tenant_id, organization_id, start_date DESC);

CREATE TABLE workforce_employment_position_assignments (
    tenant_id UUID NOT NULL,
    employment_id UUID NOT NULL,
    sequence_no INTEGER NOT NULL CHECK (sequence_no >= 0),
    position_id UUID NOT NULL,
    effective_from DATE NOT NULL,
    effective_to DATE,
    PRIMARY KEY (tenant_id, employment_id, sequence_no),
    CONSTRAINT fk_workforce_position_assignment_employment
        FOREIGN KEY (tenant_id, employment_id)
        REFERENCES workforce_employments (tenant_id, id)
        ON DELETE CASCADE,
    CONSTRAINT ck_workforce_position_assignment_dates
        CHECK (effective_to IS NULL OR effective_to >= effective_from),
    CONSTRAINT uq_workforce_position_assignment_start
        UNIQUE (tenant_id, employment_id, effective_from)
);

CREATE INDEX ix_workforce_position_assignment_history
    ON workforce_employment_position_assignments (tenant_id, employment_id, effective_from);
