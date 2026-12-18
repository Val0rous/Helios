package com.ephemeris.helios.utils

import com.ephemeris.helios.R

sealed class TimeMachineFilter(val label: Int) {
    object Hour : TimeMachineFilter(R.string.hour)
    object Day : TimeMachineFilter(R.string.day)
    object Year : TimeMachineFilter(R.string.year)

    fun next(): TimeMachineFilter = when (this) {
        Day -> Hour
        Hour -> Year
        Year -> Day
    }

    companion object {
        val entries get() = listOf(Day, Hour, Year)
    }
}