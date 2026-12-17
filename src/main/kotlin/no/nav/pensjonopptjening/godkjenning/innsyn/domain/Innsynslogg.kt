package no.nav.pensjonopptjening.godkjenning.innsyn.domain

import java.time.Instant
import no.nav.pensjonopptjening.godkjenning.shared.domain.Begrunnelse
import no.nav.pensjonopptjening.godkjenning.shared.identitet.FnrValue
import no.nav.pensjonopptjening.godkjenning.shared.identitet.Navident
import no.nav.pensjonopptjening.godkjenning.shared.identitet.PoppPersonIdValue
import no.nav.pensjonopptjening.godkjenning.shared.miljo.Opphav

data class Innsynslogg(
    val id: Long,
    val handlingId: String,
    val opphav: Opphav,
    val actor: Navident,
    val subjekt: InnsynsSubjekt?,
    val begrunnelse: Begrunnelse?,
    val startetAt: Instant,
    val oppdatertAt: Instant,
    val kall: List<Innsynskall>,
)

data class Innsynskall(
    val kallId: String,
    val funksjon: Innsynsfunksjon,
    val utfall: Innsynsutfall,
    val parametere: Map<String, String> = emptyMap(),
    val startetAt: Instant,
)

data class RegistrertKall(
    val logg: Innsynslogg,
    val kallId: String,
)

enum class Innsynsstatus {
    INTENSJON,
    FULLFORT,
    FEILET;

    companion object {
        fun fraNavnEllerNull(navn: String): Innsynsstatus? = entries.firstOrNull { it.name == navn }
    }
}

enum class Innsynsfeilårsak {
    IDENTITETSAVVIK,
    NEDSTROMS_HTTP_FEIL,
    NEDSTROMS_UTILGJENGELIG,
    UGYLDIG_SVAR,
    UKJENT_FEIL;

    companion object {
        fun fraNavnEllerNull(navn: String): Innsynsfeilårsak? = entries.firstOrNull { it.name == navn }
    }
}

sealed interface Innsynsutfall {
    val status: Innsynsstatus

    data object Intensjon : Innsynsutfall {
        override val status: Innsynsstatus = Innsynsstatus.INTENSJON
    }

    data class Fullført(val avsluttetAt: Instant) : Innsynsutfall {
        override val status: Innsynsstatus = Innsynsstatus.FULLFORT
    }

    data class Feilet(val avsluttetAt: Instant, val årsak: Innsynsfeilårsak) : Innsynsutfall {
        override val status: Innsynsstatus = Innsynsstatus.FEILET
    }
}

sealed interface InnsynsSubjekt {
    /** Person identifisert med fødselsnummer. Brukes når flyten allerede har fødselsnummer. */
    data class Fnr(val ident: FnrValue) : InnsynsSubjekt

    /** Person identifisert med POPPs interne person-ID. Brukes når flyten opererer på person-ID uten å slå opp fødselsnummer. */
    data class PoppPersonId(val id: PoppPersonIdValue) : InnsynsSubjekt

    /** Enkeltbehandling i fagsystemet, identifisert med behandlings-ID. */
    data class Behandling(val id: RessursId) : InnsynsSubjekt

    /** Andre identifiserbare objekter enn person og behandling, for eksempel PGI-hendelser (`PGI_HENDELSE`), PGI-jobber (`PGI`) eller filer (`FIL`). */
    data class Ressurs(val type: Ressurstype, val id: RessursId) : InnsynsSubjekt
}

enum class InnsynsSubjektType {
    FNR,
    PERSON_ID,
    BEHANDLING,
    RESSURS;

    companion object {
        fun fraNavnEllerNull(navn: String): InnsynsSubjektType? = entries.firstOrNull { it.name == navn }
    }
}

@JvmInline
value class Innsynsfunksjon private constructor(val value: String) {
    companion object {
        val POL_INNSYN = fra("POL_INNSYN")
        val PERSON_SOK = fra("PERSON_SOK")
        val PERSON_HENT = fra("PERSON_HENT")
        val INNTEKT_HENT = fra("INNTEKT_HENT")
        val PERSON_FODSELSAAR_OPPRETT = fra("PERSON_FODSELSAAR_OPPRETT")
        val PERSON_FODSELSAAR_UGYLDIGGJOR = fra("PERSON_FODSELSAAR_UGYLDIGGJOR")
        val PGI_HENT_KUN_LES = fra("PGI_HENT_KUN_LES")
        val PGI_HENT_LAGRE = fra("PGI_HENT_LAGRE")
        val PGI_SYNKRONISERING_SJEKK = fra("PGI_SYNKRONISERING_SJEKK")
        val PGI_SYNKRONISERING_HENTLOGG_PERSON = fra("PGI_SYNKRONISERING_HENTLOGG_PERSON")
        val PGI_OPPFOLGING_LEGGTIL = fra("PGI_OPPFOLGING_LEGGTIL")
        val PGI_FEILINFO_SETT_STATUS = fra("PGI_FEILINFO_SETT_STATUS")
        val PGI_HENDELSE_HENT = fra("PGI_HENDELSE_HENT")
        val PGI_FEILET_LIST = fra("PGI_FEILET_LIST")
        val PGI_FEILET_HANDLING_LIST = fra("PGI_FEILET_HANDLING_LIST")
        val PGI_FEILET_UTFOR_HANDLING = fra("PGI_FEILET_UTFOR_HANDLING")
        val PGI_STATUS = fra("PGI_STATUS")
        val PGI_SYNKRONISERING_STATUS = fra("PGI_SYNKRONISERING_STATUS")
        val PGI_OPPFOLGING_LIST = fra("PGI_OPPFOLGING_LIST")
        val PGI_OPPFOLGING_HANDLING_LIST = fra("PGI_OPPFOLGING_HANDLING_LIST")
        val PGI_OPPFOLGING_UTFOR_HANDLING = fra("PGI_OPPFOLGING_UTFOR_HANDLING")
        val PGI_ENDRINGSLOGG_HENT = fra("PGI_ENDRINGSLOGG_HENT")
        val PGI_SEKVENSNUMMER_SETT = fra("PGI_SEKVENSNUMMER_SETT")
        val PGI_SEKVENSNUMMER_SETT_FORSTE = fra("PGI_SEKVENSNUMMER_SETT_FORSTE")
        val PGI_SEKVENSNUMMER_SLETT = fra("PGI_SEKVENSNUMMER_SLETT")
        val PGI_SEKVENSNUMMER_OPPDATER_STATUS = fra("PGI_SEKVENSNUMMER_OPPDATER_STATUS")
        val PGI_SYNKRONISERING_SETT_ID = fra("PGI_SYNKRONISERING_SETT_ID")
        val PGI_SYNKRONISERING_OPPDATER_STATUS = fra("PGI_SYNKRONISERING_OPPDATER_STATUS")

        fun fra(raw: String): Innsynsfunksjon = Innsynsfunksjon(raw.trim().also {
            require(it.isNotEmpty() && it.length <= 100) { "Ugyldig innsynsfunksjon" }
        })
    }
}

@JvmInline
value class KorrelasjonsId private constructor(val value: String) {
    companion object {
        fun fra(raw: String): KorrelasjonsId = KorrelasjonsId(raw.trim().also {
            require(it.isNotEmpty() && it.length <= 100) { "Ugyldig korrelasjons-ID" }
        })
    }
}

@JvmInline
value class Ressurstype private constructor(val value: String) {
    companion object {
        fun fra(raw: String): Ressurstype = Ressurstype(raw.trim().also {
            require(it.isNotEmpty() && it.length <= 100) { "Ugyldig ressurstype" }
        })
    }
}

@JvmInline
value class RessursId private constructor(val value: String) {
    companion object {
        fun fra(raw: String): RessursId = RessursId(raw.trim().also {
            require(it.isNotEmpty() && it.length <= 100) { "Ugyldig ressurs-ID" }
        })
    }
}
