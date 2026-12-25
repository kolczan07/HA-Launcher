package pl.mdinstal.launcher

import android.graphics.Color

/** Kolor kafelka zależny od tego, co encja robi. */
enum class Look(private val dark: String, private val pale: String) {
    NEUTRAL("", ""),
    ACTIVE("", ""),
    HEAT("#7A2F1C", "#FFD9CC"),
    COOL("#1B4560", "#CFE6F7"),
    ENERGY("#1F4A35", "#D3EEDD"),
    ALERT("#7A1F2B", "#FAD3D8"),
    MEDIA("#463A78", "#E0DAF9");

    val background: Int
        get() = when (this) {
            NEUTRAL -> Ui.CARD
            ACTIVE -> Ui.ACCENT
            else -> Color.parseColor(if (Ui.light) pale else dark)
        }

    val text: Int get() = if (this == ACTIVE) Ui.ON_ACCENT else Ui.TEXT

    companion object {
        private val WET = setOf("humidity", "moisture", "water", "precipitation", "precipitation_intensity")
        private val POWER = setOf("power", "energy", "current", "voltage", "battery", "apparent_power", "energy_storage")
        private val HARMLESS = setOf("connectivity", "power", "plug", "running", "light", "update", "battery_charging")

        fun of(entity: Entity?): Look {
            if (entity == null || !entity.available) return NEUTRAL
            val kind = entity.text("device_class")
            return when (entity.domain) {
                "light", "switch", "input_boolean" -> if (entity.isOn) ACTIVE else NEUTRAL
                "climate", "water_heater" -> when {
                    entity.state == "off" -> NEUTRAL
                    entity.state == "cool" || entity.text("hvac_action") == "cooling" -> COOL
                    else -> HEAT
                }
                "media_player" -> if (entity.state == "playing") MEDIA else NEUTRAL
                "lock" -> if (EntityRows.active(entity)) ALERT else NEUTRAL
                "cover" -> if (EntityRows.active(entity) && !EntityRows.isShade(entity)) ALERT else NEUTRAL
                "binary_sensor" -> if (entity.isOn && kind !in HARMLESS) ALERT else NEUTRAL
                "weather" -> COOL
                "sensor", "number", "input_number" -> when {
                    kind == "temperature" || entity.unit == "°C" -> temperature(entity.state.toDoubleOrNull())
                    kind in WET -> COOL
                    kind in POWER -> ENERGY
                    else -> NEUTRAL
                }
                else -> NEUTRAL
            }
        }

        /** Ciepła woda i zasilanie na czerwono, mróz na niebiesko, pokojowa bez koloru. */
        private fun temperature(value: Double?) = when {
            value == null -> NEUTRAL
            value >= 30 -> HEAT
            value < 10 -> COOL
            else -> NEUTRAL
        }

        fun icon(id: String, entity: Entity?): Int {
            val kind = entity?.text("device_class")
            val open = entity != null && EntityRows.active(entity)
            return when (id.substringBefore('.')) {
                "light" -> R.drawable.ic_bulb
                "switch" -> if (kind == "outlet") R.drawable.ic_plug else R.drawable.ic_power
                "input_boolean" -> R.drawable.ic_power
                "climate" -> if (of(entity) == COOL) R.drawable.ic_cool else R.drawable.ic_radiator
                "water_heater" -> R.drawable.ic_boiler
                "weather" -> Weather.icon(entity?.state ?: "")
                "media_player" -> R.drawable.ic_music
                "camera" -> R.drawable.ic_camera
                "lock" -> if (open) R.drawable.ic_lock_open else R.drawable.ic_lock
                "cover" -> when {
                    entity != null && EntityRows.isShade(entity) -> if (open) R.drawable.ic_shade_open else R.drawable.ic_shade
                    kind == "garage" -> if (open) R.drawable.ic_garage_open else R.drawable.ic_garage
                    else -> if (open) R.drawable.ic_gate_open else R.drawable.ic_gate
                }
                "binary_sensor" -> when (kind) {
                    "door", "opening" -> if (open) R.drawable.ic_door_open else R.drawable.ic_door
                    "garage_door" -> if (open) R.drawable.ic_garage_open else R.drawable.ic_garage
                    "window" -> if (open) R.drawable.ic_window_open else R.drawable.ic_window
                    "motion", "occupancy", "presence" -> R.drawable.ic_motion
                    else -> R.drawable.ic_alert
                }
                "sensor", "number", "input_number" -> when {
                    kind == "battery" -> R.drawable.ic_battery
                    kind == "temperature" || entity?.unit == "°C" -> R.drawable.ic_thermo
                    kind in WET -> R.drawable.ic_humidity
                    kind in POWER -> R.drawable.ic_energy
                    id.startsWith("sensor") -> R.drawable.ic_gauge
                    else -> R.drawable.ic_tune
                }
                "scene" -> R.drawable.ic_scene
                "script" -> R.drawable.ic_script
                else -> R.drawable.ic_tap
            }
        }
    }
}
