package com.example.dailyrecorder.data

/**
 * Aggregations used by the accounting chart screen. Amounts that cannot be
 * parsed are skipped, and blank categories are grouped under the default one.
 */
object AccountingChartStats {

    fun categoryOf(entry: AccountingEntry): String =
        entry.category.trim().ifBlank { AccountingRepository.DEFAULT_CATEGORY }

    /** All-time spending per category. */
    fun categoryTotals(entries: List<AccountingEntry>): Map<String, Double> {
        val totals = mutableMapOf<String, Double>()
        entries.forEach { entry ->
            val amount = entry.amount.toDoubleOrNull() ?: return@forEach
            val category = categoryOf(entry)
            totals[category] = (totals[category] ?: 0.0) + amount
        }
        return totals
    }

    /** Spending per date, optionally limited to [category]. */
    fun dailyTotals(
        entries: List<AccountingEntry>,
        category: String? = null
    ): Map<String, Double> {
        val totals = mutableMapOf<String, Double>()
        entries.forEach { entry ->
            if (!matches(entry, category)) return@forEach
            val amount = entry.amount.toDoubleOrNull() ?: return@forEach
            totals[entry.date] = (totals[entry.date] ?: 0.0) + amount
        }
        return totals
    }

    /** Spending per `yyyy-MM`, optionally limited to [category]. */
    fun monthlyTotals(
        entries: List<AccountingEntry>,
        category: String? = null
    ): Map<String, Double> {
        val totals = mutableMapOf<String, Double>()
        entries.forEach { entry ->
            if (!matches(entry, category)) return@forEach
            val amount = entry.amount.toDoubleOrNull() ?: return@forEach
            val month = entry.date.take(7)
            totals[month] = (totals[month] ?: 0.0) + amount
        }
        return totals
    }

    private fun matches(entry: AccountingEntry, category: String?): Boolean =
        category == null || categoryOf(entry) == category
}
