package no.nav.pensjonopptjening.godkjenning.shared.logging

import io.micrometer.core.instrument.Counter
import io.micrometer.core.instrument.Metrics
import org.slf4j.LoggerFactory
import kotlin.reflect.KClass
import org.slf4j.Logger

private val fnrRegex = "(\\d{6})\\d{5}".toRegex()
private fun maskFnr(text: String): String {
    return fnrRegex.replace(text, "$1*****")
}

/** Holder fødselsnummer ute av ordinær logg, samtidig som sikker logg kan brukes til feilsøking og telling per loggnivå gir grunnlag for varsling. */
class AppLogger(eier: KClass<*>) {

    companion object {
        private fun logCounter(level: String): Counter {
            return Counter.builder("godkjenning_log_events_total").tag("level", level).description("Antall logg-events per nivå").register(Metrics.globalRegistry)
        }

        private val infoCounter = logCounter("info")
        private val warnCounter = logCounter("warn")
        private val errorCounter = logCounter("error")
    }

    private val logg = LoggerFactory.getLogger(eier.java)

    fun info(msg: String) {
        infoCounter.increment()
        logg.info(maskFnr(msg))
        secureLog.info(msg)
    }

    fun warn(msg: String) {
        warnCounter.increment()
        logg.warn(maskFnr(msg))
        secureLog.warn(msg)
    }

    fun error(msg: String, ex: Throwable? = null) {
        errorCounter.increment()
        logg.error(maskFnr(msg))
        if (ex == null) {
            secureLog.error(msg)
        } else {
            secureLog.error("{}\n{}", msg, ex.stacksporUtenMeldinger())
        }
    }
}

private fun Throwable.stacksporUtenMeldinger(): String = generateSequence(this) { it.cause }
    .take(32)
    .distinct()
    .joinToString("\nCaused by: ") { feil ->
        feil.stackTrace.joinToString("\n", prefix = "${feil.javaClass.name}\n") { "\tat $it" }
    }

internal val secureLog: Logger = LoggerFactory.getLogger("secure")
