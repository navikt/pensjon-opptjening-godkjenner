package no.nav.pensjonopptjening.godkjenning.bestilling.application

import no.nav.pensjonopptjening.godkjenning.bestilling.domain.Mottaker
import no.nav.pensjonopptjening.godkjenning.shared.downstream.Bestillingsreferanse
import no.nav.pensjonopptjening.godkjenning.shared.downstream.Miljømål
import no.nav.pensjonopptjening.godkjenning.shared.downstream.Mål
import no.nav.pensjonopptjening.godkjenning.shared.downstream.Målkatalog
import no.nav.pensjonopptjening.godkjenning.shared.downstream.OmsorgKlient
import no.nav.pensjonopptjening.godkjenning.shared.downstream.PoppKlient
import no.nav.pensjonopptjening.godkjenning.shared.logging.AppLogger

sealed interface Utførelsesresultat {
    val statusCode: Int?

    data class Fullført(override val statusCode: Int? = null) : Utførelsesresultat
    data class Feilet(val årsak: String, override val statusCode: Int? = null) : Utførelsesresultat
}

interface Bestillingsutfører {
    fun utfør(krav: Utførelseskrav): Utførelsesresultat
}

class StandardBestillingsutfører(
    private val poppKlient: PoppKlient,
    private val målkatalog: Målkatalog,
    private val omsorgKlient: OmsorgKlient,
) : Bestillingsutfører {

    private val log = AppLogger(StandardBestillingsutfører::class)

    override fun utfør(krav: Utførelseskrav): Utførelsesresultat =
        utførSkrivekall(krav).also {
            when (it) {
                is Utførelsesresultat.Fullført -> log.info("Eksternt kall fullført for bestilling ${krav.bestilling.id}")
                is Utførelsesresultat.Feilet -> log.warn("Eksternt kall feilet for bestilling ${krav.bestilling.id}")
            }
        }

    private fun utførSkrivekall(krav: Utførelseskrav): Utførelsesresultat {
        val bestilling = krav.bestilling
        val kall = bestilling.kall.validert
        val metode = org.springframework.http.HttpMethod.valueOf(kall.method.name)
        val mål = velgMål(målkatalog.forMiljø(bestilling.opphav.miljø), kall.mottaker)
        val referanse = Bestillingsreferanse(bestilling.id, bestilling.bestillingsdigest.sha256)

        val statusCode = when (kall.mottaker) {
            Mottaker.POPP -> poppKlient.utførSkrivekall(
                mål, metode, kall.path, kall.query, kall.body, kall.contentType, referanse, bestilling.opprettelse.bestiller,
            )
            Mottaker.OMSORG_BESTEM, Mottaker.OMSORG_START_INNLESNING, Mottaker.OMSORG_HJELPESTONAD -> omsorgKlient.utførSkrivekall(
                mål, metode, kall.path, kall.query, kall.body, kall.contentType, krav.aktør, referanse,
            )
        }
        val status = statusCode.value()
        return if (statusCode.is2xxSuccessful) Utførelsesresultat.Fullført(status)
        else Utførelsesresultat.Feilet("${kall.mottaker.name} svarte med HTTP $status", status)
    }

    private fun velgMål(miljømål: Miljømål, mottaker: Mottaker): Mål = when (mottaker) {
        Mottaker.POPP -> miljømål.popp
        Mottaker.OMSORG_BESTEM -> miljømål.omsorgBestem
        Mottaker.OMSORG_START_INNLESNING -> miljømål.omsorgStartInnlesning
        Mottaker.OMSORG_HJELPESTONAD -> miljømål.omsorgHjelpestønad
    }
}
