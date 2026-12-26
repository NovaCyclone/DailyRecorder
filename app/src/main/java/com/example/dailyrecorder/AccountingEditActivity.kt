package com.example.dailyrecorder

import android.app.DatePickerDialog
import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.text.InputFilter
import android.util.TypedValue
import android.view.View
import android.view.ViewGroup
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.Toast
import androidx.appcompat.app.AlertDialog
import androidx.core.content.ContextCompat
import com.example.dailyrecorder.data.AccountingEntry
import com.example.dailyrecorder.data.AccountingRepository
import com.example.dailyrecorder.data.DiaryDates
import com.example.dailyrecorder.databinding.ActivityAccountingEditBinding
import com.example.dailyrecorder.ui.AppearanceCards
import com.example.dailyrecorder.ui.BackgroundUi
import com.example.dailyrecorder.ui.BaseActivity
import com.example.dailyrecorder.ui.MutedTextStyler
import com.example.dailyrecorder.ui.ThemeUi
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import java.util.Calendar

/**
 * Full-page editor for one accounting entry. It mirrors the schedule editor's
 * top bar (cancel / title / delete / save) and manages categories on the fly.
 */
class AccountingEditActivity : BaseActivity() {

    companion object {
        private const val EXTRA_MONTH = "extra_month"
        private const val EXTRA_ENTRY_INDEX = "extra_entry_index"
        private const val EXTRA_DATE = "extra_date"
        const val EXTRA_RESULT_MONTH = "extra_result_month"

        private const val STATE_DATE = "state_date"
        private const val STATE_CATEGORY = "state_category"
        private const val STATE_NAME = "state_name"
        private const val STATE_AMOUNT = "state_amount"

        private val AMOUNT_INPUT_REGEX = Regex("""\d{0,9}(\.\d{0,2})?""")

        /** New bill; [date] preselects the day (for example a day picked in the calendar). */
        fun createNewIntent(context: Context, date: String? = null): Intent =
            Intent(context, AccountingEditActivity::class.java).apply {
                if (date != null && DiaryDates.isValid(date)) putExtra(EXTRA_DATE, date)
            }

        fun editIntent(context: Context, month: String, index: Int): Intent =
            Intent(context, AccountingEditActivity::class.java).apply {
                putExtra(EXTRA_MONTH, month)
                putExtra(EXTRA_ENTRY_INDEX, index)
            }
    }

    private lateinit var binding: ActivityAccountingEditBinding
    private lateinit var repository: AccountingRepository

    private var originalMonth: String? = null
    private var originalIndex: Int = -1
    private var originalEntry: AccountingEntry? = null
    private var currentCategory = AccountingRepository.DEFAULT_CATEGORY
    private var entryDate = DiaryDates.today()
    private var categories: List<String> = emptyList()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityAccountingEditBinding.inflate(layoutInflater)
        setContentView(binding.root)
        applyEdgeToEdge(binding.contentRoot, binding.appBar, handleIme = true)
        repository = AccountingRepository.from(this)
        categories = repository.categoryOptions()

        originalMonth = intent.getStringExtra(EXTRA_MONTH)
        originalIndex = intent.getIntExtra(EXTRA_ENTRY_INDEX, -1)
        originalEntry = originalMonth?.let { month ->
            repository.listEntries(month).getOrNull(originalIndex)
        }
        if (originalMonth != null && originalEntry == null) {
            toast(R.string.accounting_open_failed)
            finish()
            return
        }

        restoreState(savedInstanceState)
        setupToolbar()
        setupFields()
        applyAppearance()
    }

    override fun onResume() {
        super.onResume()
        categories = repository.categoryOptions()
        if (currentCategory.isBlank()) {
            currentCategory = AccountingRepository.DEFAULT_CATEGORY
        }
        // Keep a legacy free-text category available when editing an old entry.
        if (categories.none { category -> category.equals(currentCategory, ignoreCase = true) }) {
            categories = categories + currentCategory
        }
        updateCategoryButton()
        applyAppearance()
        BackgroundUi.applyEditorBackground(this, binding.backgroundImage, binding.backgroundScrim)
    }

    override fun onSaveInstanceState(outState: Bundle) {
        outState.putString(STATE_DATE, entryDate)
        outState.putString(STATE_CATEGORY, currentCategory)
        outState.putString(STATE_NAME, binding.nameInput.text?.toString().orEmpty())
        outState.putString(STATE_AMOUNT, binding.amountInput.text?.toString().orEmpty())
        super.onSaveInstanceState(outState)
    }

    private fun restoreState(savedInstanceState: Bundle?) {
        if (savedInstanceState != null) {
            entryDate = savedInstanceState.getString(STATE_DATE)
                ?.takeIf(DiaryDates::isValid)
                ?: DiaryDates.today()
            currentCategory = savedInstanceState.getString(STATE_CATEGORY)
                ?.takeIf { category -> category.isNotBlank() }
                ?: AccountingRepository.DEFAULT_CATEGORY
            binding.nameInput.setText(savedInstanceState.getString(STATE_NAME).orEmpty())
            binding.amountInput.setText(savedInstanceState.getString(STATE_AMOUNT).orEmpty())
        } else {
            val entry = originalEntry
            if (entry != null) {
                entryDate = entry.date
                currentCategory = entry.category
                    .takeIf { category -> category.isNotBlank() }
                    ?: AccountingRepository.DEFAULT_CATEGORY
                binding.nameInput.setText(entry.name)
                binding.amountInput.setText(entry.amount)
            } else {
                entryDate = intent.getStringExtra(EXTRA_DATE)
                    ?.takeIf(DiaryDates::isValid)
                    ?: DiaryDates.today()
                currentCategory = AccountingRepository.DEFAULT_CATEGORY
            }
        }

        binding.timeValue.text = DiaryDates.displayWithWeekday(entryDate)
        binding.titleText.setText(
            if (originalEntry != null) R.string.accounting_edit_title
            else R.string.accounting_new_title
        )
        binding.deleteButton.visibility =
            if (originalEntry != null) View.VISIBLE else View.GONE
        updateCategoryButton()
    }

    private fun setupToolbar() {
        binding.cancelButton.setOnClickListener { finish() }
        binding.saveButton.setOnClickListener { saveEntry() }
        binding.deleteButton.setOnClickListener { confirmDeleteEntry() }
    }

    private fun setupFields() {
        binding.amountInput.filters = arrayOf(amountInputFilter())
        MutedTextStyler.applyMutedHint(binding.nameInput, this)
        MutedTextStyler.applyMutedHint(binding.amountInput, this)
        binding.timeValue.setOnClickListener { pickDate() }
        binding.categoryButton.setOnClickListener { showCategoryDialog() }
        binding.editCategoryButton.setOnClickListener { showCategoryManageDialog() }
    }

    private fun applyAppearance() {
        ThemeUi.applyTextAppBar(
            this,
            binding.appBar,
            binding.cancelButton,
            binding.titleText,
            binding.deleteButton,
            binding.saveButton
        )

        val subtitle = AppearanceCards.subtitleColor(this)
        listOf(
            binding.nameLabel,
            binding.amountLabel,
            binding.categoryLabel,
            binding.timeLabel
        ).forEach { label -> label.setTextColor(subtitle) }
        binding.editCategoryButton.setTextColor(subtitle)
        binding.categoryButton.setTextColor(AppearanceCards.contentColor(this))
        binding.timeValue.setTextColor(AppearanceCards.contentColor(this))
    }

    // ---------------------------------------------------------------------
    // Category
    // ---------------------------------------------------------------------

    private fun updateCategoryButton() {
        binding.categoryButton.text = currentCategory
    }

    private fun showCategoryDialog() {
        val options = categories.toMutableList()
        if (options.none { category -> category.equals(currentCategory, ignoreCase = true) }) {
            options.add(currentCategory)
        }
        val checked = options.indexOfFirst { category ->
            category.equals(currentCategory, ignoreCase = true)
        }.coerceAtLeast(0)

        MaterialAlertDialogBuilder(this)
            .setTitle(R.string.accounting_category_label)
            .setSingleChoiceItems(options.toTypedArray(), checked) { dialog, which ->
                dialog.dismiss()
                currentCategory = options[which]
                updateCategoryButton()
            }
            .setNegativeButton(R.string.dialog_cancel, null)
            .show()
    }

    private fun showCategoryManageDialog() {
        val options = arrayOf(
            getString(R.string.accounting_category_add),
            getString(R.string.accounting_category_delete)
        )
        MaterialAlertDialogBuilder(this)
            .setTitle(R.string.accounting_category_manage_title)
            .setItems(options) { _, which ->
                if (which == 0) {
                    showAddCategoryDialog()
                } else {
                    showDeleteCategoryDialog()
                }
            }
            .setNegativeButton(R.string.dialog_cancel, null)
            .show()
    }

    private fun showAddCategoryDialog() {
        val input = EditText(this).apply {
            hint = getString(R.string.accounting_category_name_hint)
            setTextColor(ContextCompat.getColor(this@AccountingEditActivity, R.color.diary_text))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 16f)
            setPadding(dp(12), dp(12), dp(12), dp(12))
            background = ContextCompat.getDrawable(
                this@AccountingEditActivity,
                R.drawable.bg_form_field
            )
            maxLines = 1
        }
        MutedTextStyler.applyMutedHint(input, this)
        val container = FrameLayout(this).apply {
            setPadding(dp(24), dp(8), dp(24), 0)
        }
        container.addView(
            input,
            FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            )
        )

        val dialog = MaterialAlertDialogBuilder(this)
            .setTitle(R.string.accounting_category_add_title)
            .setView(container)
            .setPositiveButton(R.string.dialog_confirm, null)
            .setNegativeButton(R.string.dialog_cancel, null)
            .create()
        dialog.setOnShowListener {
            dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener {
                val name = input.text?.toString().orEmpty().trim().replace('|', '｜')
                if (name.isEmpty()) {
                    toast(R.string.accounting_category_empty_name)
                    return@setOnClickListener
                }
                if (!repository.addCategory(name)) {
                    toast(R.string.accounting_category_duplicate)
                    return@setOnClickListener
                }
                categories = repository.categoryOptions()
                currentCategory = categories.firstOrNull { category ->
                    category.equals(name, ignoreCase = true)
                } ?: AccountingRepository.DEFAULT_CATEGORY
                updateCategoryButton()
                dialog.dismiss()
            }
        }
        dialog.show()
    }

    private fun showDeleteCategoryDialog() {
        val customCategories = repository.readCategories()
        if (customCategories.isEmpty()) {
            toast(R.string.accounting_category_no_custom)
            return
        }

        MaterialAlertDialogBuilder(this)
            .setTitle(R.string.accounting_category_delete)
            .setItems(customCategories.toTypedArray()) { _, which ->
                confirmDeleteCategory(customCategories[which])
            }
            .setNegativeButton(R.string.dialog_cancel, null)
            .show()
    }

    private fun confirmDeleteCategory(category: String) {
        MaterialAlertDialogBuilder(this)
            .setTitle(R.string.accounting_category_delete_title)
            .setMessage(
                getString(
                    R.string.accounting_category_delete_message,
                    category,
                    AccountingRepository.DEFAULT_CATEGORY
                )
            )
            .setPositiveButton(R.string.accounting_category_delete_confirm) { _, _ ->
                val deleted = repository.deleteCategory(category)
                categories = repository.categoryOptions()
                if (currentCategory.equals(category, ignoreCase = true)) {
                    currentCategory = AccountingRepository.DEFAULT_CATEGORY
                }
                // Entries under the category were re-written, so refresh the
                // original row used to locate this entry on save.
                originalMonth?.let { month ->
                    originalEntry = repository.listEntries(month).getOrNull(originalIndex)
                }
                updateCategoryButton()
                if (!deleted) {
                    toast(R.string.save_failed)
                }
            }
            .setNegativeButton(R.string.dialog_cancel, null)
            .show()
    }

    // ---------------------------------------------------------------------
    // Date
    // ---------------------------------------------------------------------

    private fun pickDate() {
        val calendar = Calendar.getInstance().apply {
            set(
                DiaryDates.yearOf(entryDate).coerceIn(DiaryDates.MIN_YEAR, DiaryDates.MAX_YEAR),
                DiaryDates.monthNumber(entryDate).coerceIn(1, 12) - 1,
                DiaryDates.dayOf(entryDate).coerceIn(1, 31),
                0,
                0,
                0
            )
            set(Calendar.MILLISECOND, 0)
        }
        val dialog = DatePickerDialog(
            this,
            { _, year, month, day ->
                val picked = DiaryDates.dateOf(year, month + 1, day)
                if (DiaryDates.isFuture(picked)) {
                    toast(R.string.accounting_future_date)
                } else {
                    entryDate = picked
                    binding.timeValue.text = DiaryDates.displayWithWeekday(entryDate)
                }
            },
            calendar.get(Calendar.YEAR),
            calendar.get(Calendar.MONTH),
            calendar.get(Calendar.DAY_OF_MONTH)
        )
        dialog.setTitle(R.string.accounting_time_label)
        dialog.datePicker.minDate = Calendar.getInstance().apply {
            set(DiaryDates.MIN_YEAR, 0, 1, 0, 0, 0)
            set(Calendar.MILLISECOND, 0)
        }.timeInMillis
        dialog.datePicker.maxDate = Calendar.getInstance().apply {
            set(DiaryDates.MAX_YEAR, 11, 31, 23, 59, 59)
            set(Calendar.MILLISECOND, 0)
        }.timeInMillis
        dialog.show()
    }

    // ---------------------------------------------------------------------
    // Save / delete
    // ---------------------------------------------------------------------

    private fun saveEntry() {
        val name = binding.nameInput.text?.toString().orEmpty().trim()
        if (name.isEmpty()) {
            toast(R.string.accounting_invalid_name)
            return
        }
        val amount = binding.amountInput.text?.toString().orEmpty().trim()
        if (!AccountingRepository.isValidAmount(amount)) {
            toast(R.string.accounting_invalid_amount)
            return
        }
        if (DiaryDates.isFuture(entryDate)) {
            toast(R.string.accounting_future_date)
            return
        }

        val updated = AccountingEntry(
            name = name,
            amount = amount,
            category = currentCategory,
            date = entryDate
        )
        val targetMonth = DiaryDates.monthOf(entryDate)
        val sourceMonth = originalMonth
        if (sourceMonth == null) {
            val target = repository.listEntries(targetMonth).toMutableList()
            target.add(0, updated)
            if (repository.save(targetMonth, target)) {
                finishWithResult(targetMonth)
            } else {
                toast(R.string.save_failed)
            }
            return
        }

        val entry = originalEntry
        if (entry == null) {
            toast(R.string.accounting_open_failed)
            return
        }
        val source = repository.listEntries(sourceMonth).toMutableList()
        val index = findOriginalIndex(source, entry)
        if (index < 0) {
            toast(R.string.accounting_open_failed)
            return
        }
        source.removeAt(index)

        if (sourceMonth == targetMonth) {
            source.add(index, updated)
            if (repository.save(sourceMonth, source)) {
                finishWithResult(targetMonth)
            } else {
                toast(R.string.save_failed)
            }
            return
        }

        if (!repository.save(sourceMonth, source)) {
            toast(R.string.save_failed)
            return
        }
        val target = repository.listEntries(targetMonth).toMutableList()
        target += updated
        if (repository.save(targetMonth, target)) {
            finishWithResult(targetMonth)
        } else {
            toast(R.string.save_failed)
        }
    }

    private fun confirmDeleteEntry() {
        val entry = originalEntry ?: return
        MaterialAlertDialogBuilder(this)
            .setTitle(R.string.accounting_delete_title)
            .setMessage(getString(R.string.accounting_delete_message, entry.name))
            .setPositiveButton(R.string.accounting_delete) { _, _ ->
                deleteEntry(entry)
            }
            .setNegativeButton(R.string.dialog_cancel, null)
            .show()
    }

    private fun deleteEntry(entry: AccountingEntry) {
        val sourceMonth = originalMonth ?: return
        val source = repository.listEntries(sourceMonth).toMutableList()
        val index = findOriginalIndex(source, entry)
        if (index < 0) {
            toast(R.string.accounting_open_failed)
            return
        }
        source.removeAt(index)
        if (repository.save(sourceMonth, source)) {
            finishWithResult(sourceMonth)
        } else {
            toast(R.string.save_failed)
        }
    }

    private fun findOriginalIndex(entries: List<AccountingEntry>, entry: AccountingEntry): Int {
        if (originalIndex in entries.indices && entries[originalIndex] == entry) {
            return originalIndex
        }
        return entries.indexOf(entry)
    }

    private fun finishWithResult(month: String) {
        setResult(
            RESULT_OK,
            Intent().putExtra(EXTRA_RESULT_MONTH, month)
        )
        finish()
    }

    // ---------------------------------------------------------------------
    // Helpers
    // ---------------------------------------------------------------------

    private fun amountInputFilter(): InputFilter = InputFilter { source, start, end, dest, dstart, dend ->
        val candidate = dest.toString()
            .replaceRange(dstart, dend, source.subSequence(start, end).toString())
        if (candidate.isEmpty() || AMOUNT_INPUT_REGEX.matches(candidate)) null else ""
    }

    private fun toast(messageRes: Int) {
        Toast.makeText(this, messageRes, Toast.LENGTH_SHORT).show()
    }

    private fun dp(value: Int): Int = (value * resources.displayMetrics.density).toInt()
}
