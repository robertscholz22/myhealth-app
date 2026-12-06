package com.myhealth.domain.util

import kotlin.math.roundToInt

/** Display-layer unit preference (Plan 08, Task 8.6). Database & engines stay strictly SI/metric. */
enum class UnitSystem { METRIC, IMPERIAL }

object UnitFormatter {

    private const val LB_PER_KG = 2.2046226218
    private const val MI_PER_KM = 0.6213711922
    private const val IN_PER_CM = 0.3937007874
    private const val FL_OZ_PER_ML = 0.0338140227

    fun weightValue(kg: Double, system: UnitSystem): Double =
        if (system == UnitSystem.IMPERIAL) kg * LB_PER_KG else kg

    fun weightUnit(system: UnitSystem): String =
        if (system == UnitSystem.IMPERIAL) "lb" else "kg"

    fun distanceValue(km: Double, system: UnitSystem): Double =
        if (system == UnitSystem.IMPERIAL) km * MI_PER_KM else km

    fun distanceUnit(system: UnitSystem): String =
        if (system == UnitSystem.IMPERIAL) "mi" else "km"

    fun lengthValue(cm: Double, system: UnitSystem): Double =
        if (system == UnitSystem.IMPERIAL) cm * IN_PER_CM else cm

    fun lengthUnit(system: UnitSystem): String =
        if (system == UnitSystem.IMPERIAL) "in" else "cm"

    fun waterLabel(ml: Int, system: UnitSystem): String =
        if (system == UnitSystem.IMPERIAL) "${(ml * FL_OZ_PER_ML).roundToInt()} fl oz" else "$ml ml"
}
