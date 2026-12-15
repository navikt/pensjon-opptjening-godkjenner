CREATE TABLE bestilling
(
    id                      BIGINT GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    miljo                   VARCHAR(5)  NOT NULL,
    avsender_klient_id      UUID        NOT NULL,
    bestillingsstatus       VARCHAR(40) NOT NULL DEFAULT 'NY',
    utloper_at              TIMESTAMPTZ NOT NULL,
    skrivekall_json         JSON        NOT NULL,
    bestillingsdigest       CHAR(64)    NOT NULL,
    utforelsesstatus        VARCHAR(20) NOT NULL DEFAULT 'IKKE_STARTET',
    utfort_av               VARCHAR(20),
    utforelse_startet_at    TIMESTAMPTZ,
    utforelse_avsluttet_at  TIMESTAMPTZ,
    utforelse_http_status   INTEGER,
    utforelse_feil          VARCHAR(500),
    overstyrt_av            VARCHAR(20),
    overstyrt_at            TIMESTAMPTZ,
    overstyringsbegrunnelse VARCHAR(1000),
    opprettet_av            VARCHAR(20) NOT NULL,
    opprettet_at            TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,
    endret_av               VARCHAR(20) NOT NULL,
    endret_at               TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP
);

CREATE INDEX idx_bestilling_miljo_status_opprettet ON bestilling (miljo, bestillingsstatus, opprettet_at DESC, id);

CREATE INDEX idx_bestilling_miljo_id ON bestilling (miljo, id);

CREATE OR REPLACE FUNCTION oppdater_bestilling_endret_at()
    RETURNS TRIGGER AS
$$
BEGIN
    IF NEW.endret_at IS NOT DISTINCT FROM OLD.endret_at THEN
        NEW.endret_at := CURRENT_TIMESTAMP;
    END IF;
    RETURN NEW;
END;
$$ LANGUAGE plpgsql;

CREATE TRIGGER bestilling_oppdater_endret_at
    BEFORE UPDATE
    ON bestilling
    FOR EACH ROW
EXECUTE FUNCTION oppdater_bestilling_endret_at();

CREATE OR REPLACE FUNCTION hindre_endring_av_bestillingsopphav()
    RETURNS TRIGGER AS
$$
BEGIN
    IF NEW.miljo IS DISTINCT FROM OLD.miljo
        OR NEW.avsender_klient_id IS DISTINCT FROM OLD.avsender_klient_id THEN
        RAISE EXCEPTION 'Bestillingens miljø og avsenderklient kan ikke endres';
    END IF;
    RETURN NEW;
END;
$$ LANGUAGE plpgsql;

CREATE TRIGGER bestilling_opphav_uendret
    BEFORE UPDATE OF miljo, avsender_klient_id
    ON bestilling
    FOR EACH ROW
EXECUTE FUNCTION hindre_endring_av_bestillingsopphav();

CREATE OR REPLACE FUNCTION hindre_endring_av_bestillingslogg()
    RETURNS TRIGGER AS
$$
BEGIN
    RAISE EXCEPTION 'Loggrader kan ikke endres eller slettes';
END;
$$ LANGUAGE plpgsql;

CREATE TABLE bestillingslogg
(
    id                BIGINT GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
    bestilling_id     BIGINT      NOT NULL REFERENCES bestilling (id),
    aktor             VARCHAR(20) NOT NULL,
    hendelse          VARCHAR(50) NOT NULL,
    detaljer          TEXT,
    bestillingsdigest CHAR(64)    NOT NULL,
    opprettet_at      TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP
);

CREATE INDEX idx_bestillingslogg_bestilling_opprettet ON bestillingslogg (bestilling_id, opprettet_at DESC);

CREATE INDEX idx_bestillingslogg_bestilling_hendelse_tid ON bestillingslogg (bestilling_id, hendelse, opprettet_at DESC);

CREATE TRIGGER bestillingslogg_kun_tillegg
    BEFORE UPDATE OR DELETE
    ON bestillingslogg
    FOR EACH ROW
EXECUTE FUNCTION hindre_endring_av_bestillingslogg();
