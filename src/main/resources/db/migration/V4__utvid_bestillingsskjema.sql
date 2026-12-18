ALTER TABLE bestilling
    ALTER COLUMN utloper_at DROP NOT NULL,
    ADD COLUMN begrunnelse VARCHAR(1000) GENERATED ALWAYS AS (skrivekall_json ->> 'begrunnelse') STORED,
    ADD COLUMN utdatert_at TIMESTAMPTZ,
    ADD CONSTRAINT bestilling_krever_begrunnelse CHECK (utloper_at IS NOT NULL OR NULLIF(btrim(begrunnelse), '') IS NOT NULL),
    ADD CONSTRAINT bare_avvist_kan_utdateres CHECK (utdatert_at IS NULL OR bestillingsstatus = 'AVIST');

CREATE FUNCTION beskytt_bestillingsgrunnlag() RETURNS TRIGGER AS $$
BEGIN
    IF NEW.skrivekall_json::text IS DISTINCT FROM OLD.skrivekall_json::text
       OR NEW.bestillingsdigest IS DISTINCT FROM OLD.bestillingsdigest
       OR NEW.opprettet_av IS DISTINCT FROM OLD.opprettet_av
       OR NEW.utloper_at IS DISTINCT FROM OLD.utloper_at
       OR OLD.utdatert_at IS NOT NULL THEN
        RAISE EXCEPTION 'Bestillingsgrunnlaget eller en utdatert bestilling kan ikke endres';
    END IF;
    RETURN NEW;
END;
$$ LANGUAGE plpgsql;

CREATE TRIGGER bestilling_beskytt_grunnlag BEFORE UPDATE ON bestilling
    FOR EACH ROW EXECUTE FUNCTION beskytt_bestillingsgrunnlag();

ALTER TABLE bestilling
    ADD COLUMN subjekt_type VARCHAR(100) GENERATED ALWAYS AS (
        CASE WHEN skrivekall_json ->> 'handling' IN ('REGISTRER_FOEDSELSAAR', 'UGYLDIGGJOR_FOEDSELSAAR')
            THEN 'PERSON_ID' END
    ) STORED,
    ADD COLUMN subjekt VARCHAR(100) GENERATED ALWAYS AS (
        CASE skrivekall_json ->> 'handling'
            WHEN 'REGISTRER_FOEDSELSAAR' THEN
                substring(skrivekall_json ->> 'path' FROM '^/person/([1-9][0-9]*)/foedselsaar$')
            WHEN 'UGYLDIGGJOR_FOEDSELSAAR' THEN
                substring(skrivekall_json ->> 'path' FROM '^/person/([1-9][0-9]*)/foedselsaar/[1-9][0-9]*$')
        END
    ) STORED,
    ADD CONSTRAINT bestilling_subjekt_komplett CHECK ((subjekt_type IS NULL) = (subjekt IS NULL));

CREATE INDEX idx_bestilling_miljo_subjekt
    ON bestilling (miljo, subjekt_type, subjekt, id DESC)
    WHERE subjekt IS NOT NULL;

CREATE INDEX idx_bestillingslogg_utførelse_aktor
    ON bestillingslogg (lower(aktor), hendelse, bestilling_id)
    WHERE hendelse IN ('UTFORELSE_STARTET', 'UTFORELSE_FULLFORT', 'UTFORELSE_FEILET');
