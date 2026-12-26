package com.example.core.engine

import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.temporal.ChronoUnit

/**
 * Controls seasonal Holiday / Christmas theme availability across Android and Desktop.
 * Active from launch until January 1, 2027 (local calendar date strictly before 2027-01-01)
 * so the seasonal theme automatically retires on New Year's Day 2027.
 */
object HolidayThemePolicy {
    val EXPIRY_DATE: LocalDate = LocalDate.of(2027, 1, 1)
    const val EXPIRATION_LABEL: String = "Active until Jan 1, 2027"

    val NEW_YEAR_START_DATE: LocalDate = LocalDate.of(2027, 1, 1)
    val NEW_YEAR_END_DATE: LocalDate = LocalDate.of(2027, 1, 15)
    const val NEW_YEAR_LABEL: String = "Gold & Confetti Edition • Active Jan 1–14, 2027"

    fun isChristmasSeasonAvailable(
        nowEpochMs: Long = System.currentTimeMillis(),
        zoneId: ZoneId = ZoneId.systemDefault()
    ): Boolean {
        val currentDate = Instant.ofEpochMilli(nowEpochMs).atZone(zoneId).toLocalDate()
        return currentDate.isBefore(EXPIRY_DATE)
    }

    /**
     * Returns true when the New Year gold/confetti theme is in its seasonal window (Jan 1–14, 2027).
     * Users can also manually enable it early from Settings.
     */
    fun isNewYearSeasonAvailable(
        nowEpochMs: Long = System.currentTimeMillis(),
        zoneId: ZoneId = ZoneId.systemDefault()
    ): Boolean {
        val currentDate = Instant.ofEpochMilli(nowEpochMs).atZone(zoneId).toLocalDate()
        return !currentDate.isBefore(NEW_YEAR_START_DATE) && currentDate.isBefore(NEW_YEAR_END_DATE)
    }

    fun remainingDaysUntilExpiry(
        nowEpochMs: Long = System.currentTimeMillis(),
        zoneId: ZoneId = ZoneId.systemDefault()
    ): Long {
        val currentDate = Instant.ofEpochMilli(nowEpochMs).atZone(zoneId).toLocalDate()
        if (!currentDate.isBefore(EXPIRY_DATE)) return 0L
        return ChronoUnit.DAYS.between(currentDate, EXPIRY_DATE).coerceAtLeast(0L)
    }
}
