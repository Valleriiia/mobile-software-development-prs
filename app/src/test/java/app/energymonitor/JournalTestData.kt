package app.energymonitor

import app.energymonitor.domain.JournalEntry
import app.energymonitor.domain.JournalTime
import app.energymonitor.domain.MeterType

/** Фабрика запису: потужність = U · I · cos(fi), тож значення легко перерахувати вручну. */
internal fun journalEntry(
    label: String = "Серверна",
    time: String = "2026-12-01T10:00:00Z",
    voltage: Double = 230.0,
    current: Double = 10.0,
    powerFactor: Double = 0.9,
    type: MeterType = MeterType.SERVER_ROOM
) = JournalEntry(label, JournalTime.parse(time)!!, voltage, current, powerFactor, type)
