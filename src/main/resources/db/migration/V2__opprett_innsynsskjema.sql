CREATE TABLE innsynslogg
(
    id                  BIGINT GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    miljo               VARCHAR(5)   NOT NULL,
    avsender_klient_id  UUID         NOT NULL,
    aktor               VARCHAR(20)  NOT NULL,
    operasjon           VARCHAR(30)  NOT NULL,
    funksjon            VARCHAR(100) NOT NULL,
    subjekt_type        VARCHAR(30),
    subjekt             VARCHAR(100),
    subjekt_ressurstype VARCHAR(100),
    begrunnelse         VARCHAR(1000),
    korrelasjons_id     VARCHAR(100) NOT NULL,
    registrert_at       TIMESTAMPTZ  NOT NULL DEFAULT CURRENT_TIMESTAMP
);

CREATE INDEX idx_innsynslogg_miljo_registrert ON innsynslogg (miljo, registrert_at DESC);

CREATE INDEX idx_innsynslogg_miljo_aktor_tid ON innsynslogg (miljo, lower(aktor), registrert_at DESC);

CREATE INDEX idx_innsynslogg_miljo_subjekt_tid ON innsynslogg (miljo, subjekt, registrert_at DESC) WHERE subjekt IS NOT NULL;

CREATE INDEX idx_innsynslogg_miljo_korrelasjon ON innsynslogg (miljo, korrelasjons_id);

CREATE OR REPLACE FUNCTION hindre_endring_av_innsynslogg()
    RETURNS TRIGGER AS
$$
BEGIN
    RAISE EXCEPTION 'Innsynsloggen kan ikke endres eller slettes';
END;
$$ LANGUAGE plpgsql;

CREATE TRIGGER innsynslogg_kun_tillegg
    BEFORE UPDATE OR DELETE
    ON innsynslogg
    FOR EACH ROW
EXECUTE FUNCTION hindre_endring_av_innsynslogg();
