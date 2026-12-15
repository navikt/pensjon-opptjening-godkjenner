CREATE TABLE innsynslogg
(
    id                  BIGINT GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    miljo               VARCHAR(5)   NOT NULL,
    avsender_klient_id  UUID         NOT NULL,
    aktor               VARCHAR(20)  NOT NULL,
    funksjon            VARCHAR(100) NOT NULL,
    subjekt_type        VARCHAR(30),
    subjekt             VARCHAR(100),
    subjekt_ressurstype VARCHAR(100),
    begrunnelse         VARCHAR(1000),
    korrelasjons_id     VARCHAR(100) NOT NULL,
    status              VARCHAR(20)  NOT NULL,
    feilarsak           VARCHAR(100),
    registrert_at       TIMESTAMPTZ  NOT NULL DEFAULT CURRENT_TIMESTAMP,
    avsluttet_at        TIMESTAMPTZ
);

CREATE INDEX idx_innsynslogg_miljo_registrert ON innsynslogg (miljo, registrert_at DESC);

CREATE INDEX idx_innsynslogg_miljo_aktor_tid ON innsynslogg (miljo, lower(aktor), registrert_at DESC);

CREATE INDEX idx_innsynslogg_miljo_subjekt_tid ON innsynslogg (miljo, subjekt, registrert_at DESC) WHERE subjekt IS NOT NULL;

CREATE INDEX idx_innsynslogg_miljo_korrelasjon ON innsynslogg (miljo, korrelasjons_id);

CREATE INDEX idx_innsynslogg_miljo_status_tid ON innsynslogg (miljo, status, registrert_at DESC);

CREATE OR REPLACE FUNCTION hindre_endring_av_innsynslogg()
    RETURNS TRIGGER AS
$$
BEGIN
    IF TG_OP = 'UPDATE'
        AND OLD.status = 'INTENSJON'
        AND NEW.status IN ('FULLFORT', 'FEILET')
        AND NEW.avsluttet_at IS NOT NULL
        AND (
            (NEW.status = 'FULLFORT' AND NEW.feilarsak IS NULL)
            OR (NEW.status = 'FEILET' AND NEW.feilarsak IS NOT NULL)
        )
        AND NEW.id = OLD.id
        AND NEW.miljo = OLD.miljo
        AND NEW.avsender_klient_id = OLD.avsender_klient_id
        AND NEW.aktor = OLD.aktor
        AND NEW.funksjon = OLD.funksjon
        AND NEW.subjekt_type IS NOT DISTINCT FROM OLD.subjekt_type
        AND NEW.subjekt IS NOT DISTINCT FROM OLD.subjekt
        AND NEW.subjekt_ressurstype IS NOT DISTINCT FROM OLD.subjekt_ressurstype
        AND NEW.begrunnelse IS NOT DISTINCT FROM OLD.begrunnelse
        AND NEW.korrelasjons_id = OLD.korrelasjons_id
        AND NEW.registrert_at = OLD.registrert_at
    THEN
        RETURN NEW;
    END IF;
    RAISE EXCEPTION 'Innsynsloggen kan bare avsluttes én gang fra INTENSJON til FULLFORT eller FEILET, og kan ikke slettes';
END;
$$ LANGUAGE plpgsql;

CREATE TRIGGER innsynslogg_kun_tillegg
    BEFORE UPDATE OR DELETE
    ON innsynslogg
    FOR EACH ROW
EXECUTE FUNCTION hindre_endring_av_innsynslogg();
