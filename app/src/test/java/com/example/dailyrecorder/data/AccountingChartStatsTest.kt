package com.example.dailyrecorder.data

import org.junit.Assert.assertEquals
import org.junit.Test

class AccountingChartStatsTest {

    private val entries = listOf(
        AccountingEntry("早餐", "10", "餐饮", "2026-10-01"),
        AccountingEntry("午餐", "15.5", "餐饮", "2026-10-02"),
        AccountingEntry("地铁", "20", "交通", "2026-10-02"),
        AccountingEntry("旧书", "5", "", "2026-09-30"),
        AccountingEntry("坏数据", "不是数字", "餐饮", "2026-10-03")
    )

    @Test
    fun `category totals group by type and put blank categories in the default one`() {
        assertEquals(
            mapOf(
                "餐饮" to 25.5,
                "交通" to 20.0,
                AccountingRepository.DEFAULT_CATEGORY to 5.0
            ),
            AccountingChartStats.categoryTotals(entries)
        )
    }

    @Test
    fun `daily totals sum all categories`() {
        assertEquals(
            mapOf(
                "2026-10-01" to 10.0,
                "2026-10-02" to 35.5,
                "2026-09-30" to 5.0
            ),
            AccountingChartStats.dailyTotals(entries)
        )
    }

    @Test
    fun `daily totals can be limited to one category`() {
        assertEquals(
            mapOf(
                "2026-10-01" to 10.0,
                "2026-10-02" to 15.5
            ),
            AccountingChartStats.dailyTotals(entries, "餐饮")
        )
    }

    @Test
    fun `monthly totals can be limited to one category`() {
        assertEquals(
            mapOf("2026-10" to 25.5),
            AccountingChartStats.monthlyTotals(entries, "餐饮")
        )
    }

    @Test
    fun `all category totals include every month`() {
        assertEquals(
            mapOf("2026-09" to 5.0, "2026-10" to 45.5),
            AccountingChartStats.monthlyTotals(entries)
        )
    }
}
