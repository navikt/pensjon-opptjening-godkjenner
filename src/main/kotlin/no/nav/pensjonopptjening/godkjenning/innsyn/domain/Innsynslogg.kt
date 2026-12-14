package no.nav.pensjonopptjening.godkjenning.innsyn.domain

import java.time.Instant
import no.nav.pensjonopptjening.godkjenning.shared.domain.Begrunnelse
import no.nav.pensjonopptjening.godkjenning.shared.identitet.FnrValue
import no.nav.pensjonopptjening.godkjenning.shared.identitet.Navident
import no.nav.pensjonopptjening.godkjenning.shared.identitet.PoppPersonIdValue

data class Innsynslogg(
    val id: Long,
    val actor: Navident,
    val hendelse: Innsynshendelse,
    val korrelasjonsId: KorrelasjonsId,
    val registrertAt: Instant,
) {
    data class Ny(
        val actor: Navident,
        val hendelse: Innsynshendelse,
        val korrelasjonsId: KorrelasjonsId,
    )

    enum class Operasjon { PERSONINNSYN, DATAUTTREKK, ADMINISTRATIV_LESING }
}

sealed interface Innsynshendelse {
    val operasjon: Innsynslogg.Operasjon
    val funksjon: Innsynsfunksjon
    val subjekt: InnsynsSubjekt?
    val begrunnelse: Begrunnelse?

    data class Personinnsyn(
        override val funksjon: Innsynsfunksjon,
        val person: Personreferanse,
        override val begrunnelse: Begrunnelse?,
    ) : Innsynshendelse {
        constructor(
            funksjon: Innsynsfunksjon,
            person: FnrValue,
            begrunnelse: Begrunnelse?,
        ) : this(funksjon, Personreferanse.Fnr(person), begrunnelse)

        override val operasjon = Innsynslogg.Operasjon.PERSONINNSYN
        override val subjekt = person.somSubjekt()
    }

    data class Datauttrekk(
        override val funksjon: Innsynsfunksjon,
        val omfang: Uttrekksomfang,
        override val begrunnelse: Begrunnelse?,
    ) : Innsynshendelse {
        override val operasjon = Innsynslogg.Operasjon.DATAUTTREKK
        override val subjekt = omfang.somSubjekt()
    }

    data class AdministrativLesing(
        override val funksjon: Innsynsfunksjon,
        val ressurs: Innsynsressurs?,
        override val begrunnelse: Begrunnelse?,
    ) : Innsynshendelse {
        override val operasjon = Innsynslogg.Operasjon.ADMINISTRATIV_LESING
        override val subjekt = ressurs?.let(InnsynsSubjekt::Ressurs)
    }
}

sealed interface Uttrekksomfang {
    data class Person(val ident: FnrValue) : Uttrekksomfang
    data class Ressurs(val ressurs: Innsynsressurs) : Uttrekksomfang
    data object IkkePersonbundet : Uttrekksomfang

    fun somSubjekt(): InnsynsSubjekt? = when (this) {
        is Person -> InnsynsSubjekt.Person(ident)
        is Ressurs -> InnsynsSubjekt.Ressurs(ressurs)
        IkkePersonbundet -> InnsynsSubjekt.IkkePersonbundet
    }
}

sealed interface InnsynsSubjekt {
    data class Person(val ident: FnrValue) : InnsynsSubjekt
    data class Ressurs(val ressurs: Innsynsressurs) : InnsynsSubjekt
    data object IkkePersonbundet : InnsynsSubjekt
}

sealed interface Personreferanse {
    data class Fnr(val ident: FnrValue) : Personreferanse
    data class PoppPersonId(val id: PoppPersonIdValue) : Personreferanse

    fun somSubjekt(): InnsynsSubjekt = when (this) {
        is Fnr -> InnsynsSubjekt.Person(ident)
        is PoppPersonId -> InnsynsSubjekt.Ressurs(
            Innsynsressurs.Teknisk(Ressurstype.PERSON_ID, RessursId.fra(id.value)),
        )
    }
}

enum class InnsynsSubjektType {
    PERSON, BEHANDLING, TEKNISK, IKKE_PERSONBUNDET;

    companion object {
        fun fraNavnEllerNull(navn: String): InnsynsSubjektType? = entries.firstOrNull { it.name == navn }
    }
}

sealed interface Innsynsressurs {
    data class Person(val ident: FnrValue) : Innsynsressurs
    data class Behandling(val id: RessursId) : Innsynsressurs
    data class Teknisk(val type: Ressurstype, val id: RessursId) : Innsynsressurs
}

@JvmInline
value class Innsynsfunksjon private constructor(val value: String) {
    companion object {
        val POL_INNSYN = fra("POL_INNSYN")

        fun fra(raw: String): Innsynsfunksjon = Innsynsfunksjon(raw.trim().also {
            require(it.isNotEmpty() && it.length <= 100) { "Ugyldig innsynsfunksjon" }
        })
    }
}

@JvmInline
value class KorrelasjonsId private constructor(val value: String) {
    companion object {
        private val PATTERN = Regex("[A-Za-z0-9._:-]{1,100}")

        fun fra(raw: String): KorrelasjonsId = KorrelasjonsId(raw.trim().also {
            require(PATTERN.matches(it)) { "Ugyldig korrelasjons-id" }
        })
    }
}

@JvmInline
value class RessursId private constructor(val value: String) {
    companion object {
        fun fra(raw: String): RessursId = RessursId(raw.trim().also {
            require(it.length in 1..100) { "Ugyldig ressurs-ID" }
        })
    }
}

@JvmInline
value class Ressurstype private constructor(val value: String) {
    companion object {
        val PERSON_ID = Ressurstype("PERSON_ID")

        fun fra(raw: String): Ressurstype = Ressurstype(raw.trim().also {
            require(it.length in 1..100) { "Ugyldig ressurstype" }
        })
    }
}
