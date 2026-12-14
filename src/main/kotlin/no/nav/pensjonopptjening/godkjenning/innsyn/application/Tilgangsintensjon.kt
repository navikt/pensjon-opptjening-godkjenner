package no.nav.pensjonopptjening.godkjenning.innsyn.application

import java.util.UUID
import no.nav.pensjonopptjening.godkjenning.innsyn.domain.Innsynsfunksjon
import no.nav.pensjonopptjening.godkjenning.innsyn.domain.Innsynshendelse
import no.nav.pensjonopptjening.godkjenning.innsyn.domain.Innsynslogg
import no.nav.pensjonopptjening.godkjenning.innsyn.domain.Innsynsressurs
import no.nav.pensjonopptjening.godkjenning.innsyn.domain.KorrelasjonsId
import no.nav.pensjonopptjening.godkjenning.innsyn.domain.RessursId
import no.nav.pensjonopptjening.godkjenning.innsyn.domain.Ressurstype
import no.nav.pensjonopptjening.godkjenning.innsyn.domain.Uttrekksomfang
import no.nav.pensjonopptjening.godkjenning.innsyn.persistence.InnsynsloggRepository
import no.nav.pensjonopptjening.godkjenning.shared.domain.Begrunnelse
import no.nav.pensjonopptjening.godkjenning.shared.identitet.FnrValue
import no.nav.pensjonopptjening.godkjenning.shared.identitet.PoppPersonIdValue
import no.nav.pensjonopptjening.godkjenning.shared.miljo.Opphav
import no.nav.pensjonopptjening.godkjenning.shared.security.Kaller

sealed interface Tilgangsintensjon {
    class PolInnsyn(val personId: PoppPersonIdValue, val fnr: FnrValue, val begrunnelse: Begrunnelse) : Tilgangsintensjon
}

class RegistrertIntensjon<out I : Tilgangsintensjon> private constructor(
    val id: Long,
    val intensjon: I,
    val opphav: Opphav,
) {
    class Register(private val repository: InnsynsloggRepository) {
        fun <I : Tilgangsintensjon> registrer(kaller: Kaller, intensjon: I): RegistrertIntensjon<I> {
            val lagretLogg = repository.lagre(
                Innsynslogg.Ny(
                    actor = kaller.actor,
                    hendelse = intensjon.somHendelse(),
                    korrelasjonsId = KorrelasjonsId.fra(UUID.randomUUID().toString()),
                ),
                kaller.opphav,
            )

            return RegistrertIntensjon(
                id = lagretLogg.id,
                intensjon = intensjon,
                opphav = kaller.opphav,
            )
        }
    }
}

private fun Tilgangsintensjon.somHendelse(): Innsynshendelse = when (this) {
    is Tilgangsintensjon.PolInnsyn -> Innsynshendelse.Datauttrekk(
        funksjon = Innsynsfunksjon.POL_INNSYN,
        omfang = Uttrekksomfang.Ressurs(Innsynsressurs.Teknisk(Ressurstype.PERSON_ID, RessursId.fra(personId.value))),
        begrunnelse = begrunnelse,
    )
}
