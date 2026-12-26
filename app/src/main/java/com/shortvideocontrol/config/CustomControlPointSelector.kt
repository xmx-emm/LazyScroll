package com.shortvideocontrol.config

import com.shortvideocontrol.accessibility.PageLayout
import java.util.Locale

/** Pure scope matching and precedence rules for overlapping custom control points. */
internal object CustomControlPointSelector {

    const val GLOBAL_APP = "*"

    fun normalizeAppPackage(value: String): String {
        val normalized = value.trim()
            .substringBefore(':')
            .trim()
            .lowercase(Locale.ROOT)
        return normalized.ifEmpty { GLOBAL_APP }
    }

    fun matchingForContext(
        points: List<CustomControlPoint>,
        appPackage: String,
        layout: PageLayout,
    ): List<CustomControlPoint> = rankedMatches(points, appPackage, layout)
        .map { it.value }

    fun selectByKeyCode(
        points: List<CustomControlPoint>,
        keyCode: Int,
        appPackage: String,
        layout: PageLayout,
    ): CustomControlPoint? = rankedMatches(points, appPackage, layout)
        .firstOrNull { it.value.boundKeyCode == keyCode }
        ?.value

    private fun rankedMatches(
        points: List<CustomControlPoint>,
        appPackage: String,
        layout: PageLayout,
    ): List<IndexedValue<CustomControlPoint>> {
        val activePackage = normalizeConcretePackage(appPackage)
        return points.withIndex()
            .filter { (_, point) ->
                matchesPackage(point.appPackage, activePackage) &&
                        (point.pageLayout == PageLayout.UNKNOWN || point.pageLayout == layout)
            }
            .sortedWith(
                compareBy<IndexedValue<CustomControlPoint>>(
                    { packageSpecificity(it.value) },
                    { pageSpecificity(it.value) },
                    { it.index },
                ).reversed()
            )
    }

    private fun matchesPackage(configuredPackage: String, activePackage: String): Boolean {
        val configured = normalizeAppPackage(configuredPackage)
        return configured == GLOBAL_APP ||
                (activePackage.isNotEmpty() && configured == activePackage)
    }

    private fun packageSpecificity(point: CustomControlPoint): Int =
        if (normalizeAppPackage(point.appPackage) == GLOBAL_APP) 0 else 1

    private fun pageSpecificity(point: CustomControlPoint): Int =
        if (point.pageLayout == PageLayout.UNKNOWN) 0 else 1

    private fun normalizeConcretePackage(value: String): String = value.trim()
        .substringBefore(':')
        .trim()
        .lowercase(Locale.ROOT)
}
