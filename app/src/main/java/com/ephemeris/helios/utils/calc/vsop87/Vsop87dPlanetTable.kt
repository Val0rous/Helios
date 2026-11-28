package com.ephemeris.helios.utils.calc.vsop87

import kotlin.math.cos

/**
 * Heliocentric spherical ecliptic coordinates referred to the dynamical ecliptic
 * and equinox of date (VSOP87D frame).
 *
 * @property lonRad Heliocentric longitude $L$ in radians (not necessarily wrapped to $[0, 2\pi)$).
 * @property latRad Heliocentric latitude $B$ in radians.
 * @property radiusAu Heliocentric radius vector $R$ in Astronomical Units (AU).
 */
internal data class HeliocentricCoords(
    val lonRad: Double,
    val latRad: Double,
    val radiusAu: Double,
)

/**
 * Packed VSOP87D Poisson-series table for a single planet.
 *
 * Each element `series[p]` corresponds to $\tau^p$ (where $\tau = (\mathrm{JDE} - 2451545.0) / 365250.0$
 * is Julian millennia from J2000.0) and stores flat `[A, B, C]` triplets for
 * $\sum A \cos(B + C \tau)$.
 */
internal interface Vsop87dPlanetTable {
    val l: Array<DoubleArray>
    val b: Array<DoubleArray>
    val r: Array<DoubleArray>

    fun evaluate(tau: Double): HeliocentricCoords = HeliocentricCoords(
        lonRad = evaluateFlatSeries(l, tau),
        latRad = evaluateFlatSeries(b, tau),
        radiusAu = evaluateFlatSeries(r, tau),
    )
}

internal fun evaluateFlatSeries(series: Array<DoubleArray>, tau: Double): Double {
    var result = 0.0
    for (p in series.size - 1 downTo 0) {
        val terms = series[p]
        var sum = 0.0
        var i = 0
        while (i < terms.size) {
            sum += terms[i] * cos(terms[i + 1] + terms[i + 2] * tau)
            i += 3
        }
        result = result * tau + sum
    }
    return result
}
