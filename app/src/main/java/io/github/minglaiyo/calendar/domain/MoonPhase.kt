package io.github.minglaiyo.calendar.domain

import java.time.LocalDate
import kotlin.math.cos

/**
 * 月相（本地近似计算，不需要网络）。
 *
 * 以 2000-01-06 18:14 UTC 的平均新月为锚点，按朔望月 29.530588853 天
 * 推算相位。真月球运动受近地点/黄纬影响会有约 ±1 天偏差，
 * 对"今天是满月还是上弦月"这类展示足够；黄历小部件与黄历页共用同一份结果。
 */
data class MoonPhase(
    /** 八相中文名：新月/蛾眉月/上弦月/盈凸月/满月/亏凸月/下弦月/残月。 */
    val label: String,
    /** 月面照亮百分比 0..100。 */
    val illuminationPercent: Int,
    /** 相位 0..1（0=新月、0.25=上弦、0.5=满月、0.75=下弦）。 */
    val fraction: Double,
) {
    companion object {
        private const val SYNODIC_MONTH = 29.530588853
        private val REFERENCE_NEW_MOON = LocalDate.of(2000, 1, 6).toEpochDay()
        private val LABELS = listOf(
            "新月", "蛾眉月", "上弦月", "盈凸月",
            "满月", "亏凸月", "下弦月", "残月",
        )

        fun of(date: LocalDate): MoonPhase {
            val days = (date.toEpochDay() - REFERENCE_NEW_MOON).toDouble()
            val phase = ((days / SYNODIC_MONTH) % 1.0 + 1.0) % 1.0
            val illumination = ((1.0 - cos(2.0 * Math.PI * phase)) / 2.0 * 100.0)
                .toInt().coerceIn(0, 100)
            val index = ((phase * 8.0 + 0.5).toInt()) % 8
            return MoonPhase(LABELS[index], illumination, phase)
        }
    }
}
