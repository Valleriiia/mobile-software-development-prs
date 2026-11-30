package app.energymonitor.data.sensors

import android.content.Context
import app.energymonitor.domain.SensorType
import app.energymonitor.domain.ThresholdRule

class SharedPreferencesSensorPreferences(context: Context) : SensorPreferences {

    private val prefs = context.getSharedPreferences(FILE_NAME, Context.MODE_PRIVATE)

    override fun loadSelected(): Set<SensorType>? =
        prefs.getStringSet(KEY_SELECTED, null)?.mapNotNull { name ->
            SensorType.values().firstOrNull { it.name == name }
        }?.toSet()

    override fun saveSelected(types: Set<SensorType>) {
        prefs.edit().putStringSet(KEY_SELECTED, types.map { it.name }.toSet()).apply()
    }

    override fun loadRules(): Map<SensorType, ThresholdRule> =
        SensorType.values()
            .filter { prefs.getBoolean(customKey(it), false) }
            .associateWith { ThresholdRule(readBound(minKey(it)), readBound(maxKey(it))) }

    override fun saveRules(rules: Map<SensorType, ThresholdRule>) {
        val editor = prefs.edit()
        SensorType.values().forEach { type ->
            val rule = rules[type]
            if (rule == null) {
                editor.remove(customKey(type)).remove(minKey(type)).remove(maxKey(type))
            } else {
                editor.putBoolean(customKey(type), true)
                writeBound(editor, minKey(type), rule.min)
                writeBound(editor, maxKey(type), rule.max)
            }
        }
        editor.apply()
    }

    private fun readBound(key: String): Double? =
        if (prefs.contains(key)) java.lang.Double.longBitsToDouble(prefs.getLong(key, 0L)) else null

    private fun writeBound(editor: android.content.SharedPreferences.Editor, key: String, value: Double?) {
        if (value == null) editor.remove(key) else editor.putLong(key, java.lang.Double.doubleToRawLongBits(value))
    }

    private fun customKey(type: SensorType) = "custom_${type.name}"
    private fun minKey(type: SensorType) = "min_${type.name}"
    private fun maxKey(type: SensorType) = "max_${type.name}"

    private companion object {
        const val FILE_NAME = "sensor_panel"
        const val KEY_SELECTED = "selected"
    }
}
