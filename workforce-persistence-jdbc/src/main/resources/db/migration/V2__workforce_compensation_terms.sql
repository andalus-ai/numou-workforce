-- PostgreSQL-enforced, inclusive effective-date integrity for compensation terms.
-- btree_gist enables equality over employment_id in the exclusion constraint.
CREATE EXTENSION IF NOT EXISTS btree_gist;

CREATE TABLE workforce_compensation_terms (
    id UUID PRIMARY KEY,
    employment_id UUID NOT NULL,
    base_pay_amount NUMERIC(24, 8) NOT NULL CHECK (base_pay_amount >= 0),
    currency_code CHAR(3) NOT NULL CHECK (currency_code ~ '^[A-Z]{3}$'),
    pay_frequency VARCHAR(24) NOT NULL,
    effective_from DATE NOT NULL,
    effective_to DATE,
    status VARCHAR(16) NOT NULL CHECK (status IN ('ACTIVE', 'ENDED')),
    created_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,
    CHECK (effective_to IS NULL OR effective_to >= effective_from),
    CHECK ((status = 'ACTIVE' AND effective_to IS NULL) OR (status = 'ENDED' AND effective_to IS NOT NULL)),
    CONSTRAINT uq_workforce_compensation_employment_id UNIQUE (employment_id, id),
    CONSTRAINT ex_workforce_compensation_no_overlap
        EXCLUDE USING gist (
            employment_id WITH =,
            daterange(effective_from, CASE WHEN effective_to IS NULL THEN NULL ELSE effective_to + 1 END, '[)') WITH &&
        )
);

CREATE INDEX ix_workforce_compensation_employment_dates
    ON workforce_compensation_terms (employment_id, effective_from DESC);

CREATE TABLE workforce_compensation_components (
    compensation_terms_id UUID NOT NULL REFERENCES workforce_compensation_terms(id) ON DELETE CASCADE,
    component_id UUID NOT NULL,
    amount NUMERIC(24, 8) NOT NULL CHECK (amount >= 0),
    currency_code CHAR(3) NOT NULL CHECK (currency_code ~ '^[A-Z]{3}$'),
    component_type VARCHAR(16) NOT NULL CHECK (component_type IN ('EARNING', 'DEDUCTION')),
    PRIMARY KEY (compensation_terms_id, component_id)
);

CREATE TABLE workforce_compensation_corrections (
    correction_id UUID PRIMARY KEY,
    employment_id UUID NOT NULL,
    superseded_terms_id UUID NOT NULL,
    replacement_terms_id UUID NOT NULL,
    effective_from DATE NOT NULL,
    reason VARCHAR(1000) NOT NULL CHECK (length(btrim(reason)) > 0),
    recorded_by VARCHAR(200) NOT NULL CHECK (length(btrim(recorded_by)) > 0),
    recorded_at TIMESTAMPTZ NOT NULL,
    CONSTRAINT fk_workforce_correction_superseded
        FOREIGN KEY (employment_id, superseded_terms_id)
        REFERENCES workforce_compensation_terms (employment_id, id),
    CONSTRAINT fk_workforce_correction_replacement
        FOREIGN KEY (employment_id, replacement_terms_id)
        REFERENCES workforce_compensation_terms (employment_id, id),
    CONSTRAINT ck_workforce_compensation_correction_distinct_terms
        CHECK (superseded_terms_id <> replacement_terms_id),
    CONSTRAINT uq_workforce_compensation_correction_link
        UNIQUE (employment_id, superseded_terms_id, replacement_terms_id)
);

CREATE INDEX ix_workforce_compensation_corrections_employment
    ON workforce_compensation_corrections (employment_id, recorded_at, correction_id);

-- Corrections are immutable audit facts. The application role should not be
-- granted table-owner privileges; this trigger also prevents accidental DML.
CREATE FUNCTION workforce_reject_compensation_correction_mutation()
RETURNS trigger LANGUAGE plpgsql AS $$
BEGIN
    RAISE EXCEPTION 'workforce compensation correction records are append-only';
END;
$$;

CREATE TRIGGER trg_workforce_compensation_corrections_immutable
    BEFORE UPDATE OR DELETE ON workforce_compensation_corrections
    FOR EACH ROW EXECUTE FUNCTION workforce_reject_compensation_correction_mutation();
