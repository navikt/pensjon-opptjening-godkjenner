DROP TABLE innsynslogg;
DROP FUNCTION IF EXISTS hindre_endring_av_innsynslogg();

CREATE TABLE innsynslogg (
    id                  BIGINT GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    handling_id         VARCHAR(100)  NOT NULL,
    miljo               VARCHAR(5)    NOT NULL,
    avsender_klient_id  UUID          NOT NULL,
    aktor               VARCHAR(20)   NOT NULL,
    subjekt_type        VARCHAR(100),
    subjekt             VARCHAR(100),
    begrunnelse         VARCHAR(1000),
    startet_at          TIMESTAMPTZ   NOT NULL DEFAULT statement_timestamp(),
    oppdatert_at        TIMESTAMPTZ   NOT NULL DEFAULT statement_timestamp(),
    kall                JSONB         NOT NULL DEFAULT '[]'::jsonb,
    CONSTRAINT uq_innsynslogg_handling UNIQUE NULLS NOT DISTINCT (
        handling_id, miljo, avsender_klient_id, aktor, subjekt_type, subjekt
    )
);

CREATE INDEX idx_innsynslogg_miljo_startet ON innsynslogg (miljo, startet_at DESC);
CREATE INDEX idx_innsynslogg_miljo_aktor_startet ON innsynslogg (miljo, LOWER(aktor), startet_at DESC);
CREATE INDEX idx_innsynslogg_miljo_subjekt_startet ON innsynslogg (miljo, subjekt, startet_at DESC) WHERE subjekt IS NOT NULL;

CREATE FUNCTION hindre_endring_av_innsynslogg()
    RETURNS TRIGGER AS
$$
BEGIN
    IF TG_OP = 'UPDATE'
        AND NEW.id = OLD.id
        AND NEW.handling_id = OLD.handling_id
        AND NEW.miljo = OLD.miljo
        AND NEW.avsender_klient_id = OLD.avsender_klient_id
        AND NEW.aktor = OLD.aktor
        AND NEW.subjekt_type IS NOT DISTINCT FROM OLD.subjekt_type
        AND NEW.subjekt IS NOT DISTINCT FROM OLD.subjekt
        AND (OLD.begrunnelse IS NULL OR NEW.begrunnelse = OLD.begrunnelse)
        AND NEW.startet_at = OLD.startet_at
        AND NEW.oppdatert_at >= OLD.oppdatert_at
        AND jsonb_typeof(NEW.kall) = 'array'
        AND jsonb_array_length(NEW.kall) >= jsonb_array_length(OLD.kall)
    THEN
        RETURN NEW;
    END IF;
    RAISE EXCEPTION 'Innsynsloggen kan bare oppdateres med nye eller avsluttede kall, og kan ikke slettes';
END;
$$ LANGUAGE plpgsql;

CREATE TRIGGER trg_innsynslogg_hindre_endring
    BEFORE UPDATE OR DELETE
    ON innsynslogg
    FOR EACH ROW
EXECUTE FUNCTION hindre_endring_av_innsynslogg();
