package no.nav.pensjonopptjening.godkjenning.bestilling.domain

import no.nav.pensjonopptjening.godkjenning.shared.identitet.Navident
import java.time.Instant

sealed interface Utførelse {
    val status: LagretBestilling.Utførelsesstatus

    sealed interface Påbegynt : Utførelse {
        val startetAt: Instant
        val utfører: Navident
    }

    sealed interface Avsluttet : Påbegynt {
        val avsluttetAt: Instant
        val httpStatus: Int?
    }

    data object IkkeStartet : Utførelse {
        override val status = LagretBestilling.Utførelsesstatus.IKKE_STARTET
    }

    @ConsistentCopyVisibility
    data class Kjører private constructor(
        override val startetAt: Instant,
        override val utfører: Navident,
        private val marker: Unit = Unit,
    ) : Påbegynt {
        constructor(startetAt: Instant, utførtAv: String) : this(startetAt, Navident.fra(utførtAv))

        override val status = LagretBestilling.Utførelsesstatus.KJORER
    }

    @ConsistentCopyVisibility
    data class Fullført private constructor(
        override val startetAt: Instant,
        override val avsluttetAt: Instant,
        override val utfører: Navident,
        override val httpStatus: Int?,
        private val marker: Unit = Unit,
    ) : Avsluttet {
        constructor(startetAt: Instant, fullførtAt: Instant, utførtAv: String, httpStatus: Int?) :
                this(startetAt, fullførtAt, Navident.fra(utførtAv), httpStatus)

        init {
            require(!avsluttetAt.isBefore(startetAt)) { "Fullføring kan ikke skje før utførelse startet" }
            require(httpStatus == null || httpStatus in 100..599) { "Ugyldig HTTP-status" }
        }

        override val status = LagretBestilling.Utførelsesstatus.FULLFORT
    }

    @ConsistentCopyVisibility
    data class Feilet private constructor(
        override val startetAt: Instant,
        override val avsluttetAt: Instant,
        override val utfører: Navident,
        override val httpStatus: Int?,
        val feil: String,
        private val marker: Unit = Unit,
    ) : Avsluttet {
        constructor(startetAt: Instant, feiletAt: Instant, utførtAv: String, httpStatus: Int?, feil: String) :
                this(startetAt, feiletAt, Navident.fra(utførtAv), httpStatus, feil)

        init {
            require(!avsluttetAt.isBefore(startetAt)) { "Feil kan ikke registreres før utførelse startet" }
            require(httpStatus == null || httpStatus in 100..599) { "Ugyldig HTTP-status" }
            require(feil.isNotBlank() && feil.length <= MAKS_FEILLENGDE) { "Ugyldig feilbeskrivelse" }
        }

        override val status = LagretBestilling.Utførelsesstatus.FEILET

        companion object {
            const val MAKS_FEILLENGDE = 500
        }
    }

    companion object {
        fun from(
            status: LagretBestilling.Utførelsesstatus,
            startetAt: Instant?,
            avsluttetAt: Instant?,
            utførtAv: String?,
            httpStatus: Int?,
            feil: String?,
        ): Utførelse = when (status) {
            LagretBestilling.Utførelsesstatus.IKKE_STARTET -> {
                requireNoExecutionData(status, startetAt, avsluttetAt, utførtAv, httpStatus, feil)
                IkkeStartet
            }

            LagretBestilling.Utførelsesstatus.KJORER -> {
                requireNoTerminalData(status, avsluttetAt, httpStatus, feil)
                Kjører(
                    requireNotNull(startetAt) { "KJORER mangler starttidspunkt" },
                    requireNotNull(utførtAv) { "KJORER mangler utfører" },
                )
            }

            LagretBestilling.Utførelsesstatus.FULLFORT -> {
                require(feil == null) { "FULLFORT kan ikke ha feilbeskrivelse" }
                Fullført(
                    requireNotNull(startetAt) { "FULLFORT mangler starttidspunkt" },
                    requireNotNull(avsluttetAt) { "FULLFORT mangler fullføringstidspunkt" },
                    requireNotNull(utførtAv) { "FULLFORT mangler utfører" },
                    httpStatus,
                )
            }

            LagretBestilling.Utførelsesstatus.FEILET -> {
                Feilet(
                    requireNotNull(startetAt) { "FEILET mangler starttidspunkt" },
                    requireNotNull(avsluttetAt) { "FEILET mangler feiltidspunkt" },
                    requireNotNull(utførtAv) { "FEILET mangler utfører" },
                    httpStatus,
                    requireNotNull(feil) { "FEILET mangler feilbeskrivelse" },
                )
            }
        }

        private fun requireNoExecutionData(
            status: LagretBestilling.Utførelsesstatus,
            startetAt: Instant?,
            avsluttetAt: Instant?,
            utførtAv: String?,
            httpStatus: Int?,
            feil: String?,
        ) {
            require(startetAt == null && avsluttetAt == null && utførtAv == null && httpStatus == null && feil == null) { "$status kan ikke ha utførelsesdata" }
        }

        private fun requireNoTerminalData(
            status: LagretBestilling.Utførelsesstatus,
            avsluttetAt: Instant?,
            httpStatus: Int?,
            feil: String?,
        ) {
            require(avsluttetAt == null && httpStatus == null && feil == null) { "$status kan ikke ha terminaldata" }
        }
    }
}
