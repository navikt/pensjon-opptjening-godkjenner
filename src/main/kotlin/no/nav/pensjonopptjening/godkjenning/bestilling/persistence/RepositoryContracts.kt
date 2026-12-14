package no.nav.pensjonopptjening.godkjenning.bestilling.persistence

sealed interface UpdateResult {
    data object Changed : UpdateResult
    data object NotChanged : UpdateResult
}

fun Int.toUpdateResult(): UpdateResult =
    when (this) {
        1 -> UpdateResult.Changed
        0 -> UpdateResult.NotChanged
        else -> error("Forventet maks én oppdatert rad, fikk $this")
    }
