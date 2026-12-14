package no.nav.pensjonopptjening.godkjenning.shared.identitet

@JvmInline
value class Navident private constructor(val value: String) {
    companion object {
        private val format = Regex("[A-Za-z][A-Za-z0-9._-]{0,19}")

        fun fraEllerNull(verdi: String): Navident? = verdi.takeIf(format::matches)?.let(::Navident)

        fun fra(raw: String): Navident = requireNotNull(fraEllerNull(raw.trim())) { "Ugyldig NAVident" }
    }
}

@JvmInline
value class FnrValue private constructor(val value: String) {
    companion object {
        private val format = Regex("[0-9]{11}")

        fun fraUtrimmetEllerNull(raw: String): FnrValue? = raw.takeIf(format::matches)?.let(::FnrValue)

        fun fra(raw: String): FnrValue = requireNotNull(fraUtrimmetEllerNull(raw.trim())) { "Ugyldig FNR" }
    }
}

@JvmInline
value class PoppPersonIdValue private constructor(val value: String) {
    companion object {
        private val format = Regex("[0-9]+")

        fun fra(raw: String): PoppPersonIdValue {
            val verdi = raw.trim()
            val nummer = verdi.takeIf(format::matches)?.toLongOrNull()
            require(nummer != null && nummer > 0) { "Ugyldig POPP person-ID" }
            return PoppPersonIdValue(verdi)
        }
    }
}
