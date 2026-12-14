package no.nav.pensjonopptjening.godkjenning.shared.http

@JvmInline
value class RelativePath private constructor(val value: String) {
    companion object {
        fun fra(raw: String): RelativePath = RelativePath(raw.trim().also {
            require(it.startsWith("/")) { "Path må starte med /" }
            require(".." !in it) { "Path kan ikke inneholde .." }
            require('\r' !in it && '\n' !in it) { "Path kan ikke inneholde linjeskift" }
        })
    }
}

@JvmInline
value class QueryString private constructor(val value: String) {
    companion object {
        fun fra(raw: String): QueryString = requireNotNull(fraValgfri(raw)) { "Query kan ikke være blank" }

        fun fraValgfri(raw: String?): QueryString? {
            if (raw == null) return null
            require('\r' !in raw && '\n' !in raw) { "Query kan ikke inneholde linjeskift" }
            return raw.takeUnless(String::isBlank)?.let(::QueryString)
        }
    }
}

sealed interface RequestBody {
    fun asByteArray(): ByteArray?

    data object Empty : RequestBody {
        override fun asByteArray(): ByteArray? = null
    }

    class Bytes(value: ByteArray) : RequestBody {
        private val value = value.copyOf()

        override fun asByteArray(): ByteArray = value.copyOf()

        override fun equals(other: Any?): Boolean = other is Bytes && value.contentEquals(other.value)
        override fun hashCode(): Int = value.contentHashCode()
    }
}
