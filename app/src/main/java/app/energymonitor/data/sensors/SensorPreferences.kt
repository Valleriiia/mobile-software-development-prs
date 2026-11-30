package app.energymonitor.data.sensors

import app.energymonitor.domain.SensorType
import app.energymonitor.domain.ThresholdRule

interface SensorPreferences {
    fun loadSelected(): Set<SensorType>?
    fun saveSelected(types: Set<SensorType>)
    fun loadRules(): Map<SensorType, ThresholdRule>
    fun saveRules(rules: Map<SensorType, ThresholdRule>)
}
