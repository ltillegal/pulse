package com.ludens.pulse.data

import java.time.LocalDate
import java.time.MonthDay

/// Android Full pricing. Regular €5; €3 during the winter holidays
/// (15 December - 15 January, inclusive).
object FullPricing {
    const val REGULAR_EUR = 5
    const val HOLIDAY_EUR = 3
    const val CONTACT_EMAIL = "alek.ludens@gmail.com"

    private val holidayStart = MonthDay.of(12, 15)
    private val holidayEnd = MonthDay.of(1, 15)

    fun isHoliday(date: LocalDate = LocalDate.now()): Boolean {
        val day = MonthDay.from(date)
        return !day.isBefore(holidayStart) || !day.isAfter(holidayEnd)
    }

    fun priceEur(date: LocalDate = LocalDate.now()): Int =
        if (isHoliday(date)) HOLIDAY_EUR else REGULAR_EUR

    fun buyUrl(date: LocalDate = LocalDate.now()): String =
        "https://www.paypal.com/donate/?business=0eskimo0%40gmail.com" +
            "&item_name=OndaPlayer%20Full&currency_code=EUR&amount=${priceEur(date)}"
}
