package no.nav.pensjonopptjening.godkjenning.innsyn.domain

import com.fasterxml.jackson.annotation.JsonCreator
import tools.jackson.databind.JsonNode

@JvmInline
value class År(val value: Int) {
    init {
        require(value in 1901..2099) { "Året må være mellom 1901 og 2099" }
    }

    companion object {
        @JvmStatic
        @JsonCreator(mode = JsonCreator.Mode.DELEGATING)
        fun fraJson(json: JsonNode): År {
            require(json.isIntegralNumber && json.canConvertToInt()) { "Året må være et heltall" }
            return År(json.asInt())
        }
    }
}
