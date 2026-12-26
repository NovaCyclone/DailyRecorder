package com.example.dailyrecorder

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.text.InputType
import android.util.TypedValue
import android.view.View
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.widget.AppCompatEditText
import androidx.core.view.isVisible
import com.example.dailyrecorder.data.RememberData
import com.example.dailyrecorder.data.RememberDataValue
import com.example.dailyrecorder.data.RememberImportStatus
import com.example.dailyrecorder.data.RememberRepository
import com.example.dailyrecorder.data.XlsxReader
import com.example.dailyrecorder.databinding.ActivityRememberDataEditBinding
import com.example.dailyrecorder.ui.AppearanceCards
import com.example.dailyrecorder.ui.BackgroundUi
import com.example.dailyrecorder.ui.BaseActivity
import com.example.dailyrecorder.ui.MutedTextStyler
import com.example.dailyrecorder.ui.ThemeUi
import androidx.core.content.ContextCompat
import kotlin.math.roundToInt

/**
 * Full-page form that creates one data row for a remember entry. Every content
 * of the entry gets its own input; there is no dialog.
 */
class RememberDataEditActivity : BaseActivity() {

    companion object {
        private const val EXTRA_ENTRY_ID = "extra_entry_id"
        private const val EXTRA_DATA_ID = "extra_data_id"

        fun createNew(context: Context, entryId: String) {
            context.startActivity(
                Intent(context, RememberDataEditActivity::class.java).apply {
                    putExtra(EXTRA_ENTRY_ID, entryId)
                }
            )
        }

        fun edit(context: Context, dataId: String) {
            context.startActivity(
                Intent(context, RememberDataEditActivity::class.java).apply {
                    putExtra(EXTRA_DATA_ID, dataId)
                }
            )
        }
    }

    private lateinit var binding: ActivityRememberDataEditBinding
    private lateinit var repository: RememberRepository

    private var entryId: String = ""
    private var dataId: String? = null
    private var originalData: RememberData? = null
    private val inputs = mutableMapOf<String, EditText>()

    private val xlsxPicker = registerForActivityResult(
        ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) importXlsx(uri)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityRememberDataEditBinding.inflate(layoutInflater)
        setContentView(binding.root)
        applyEdgeToEdge(binding.contentRoot, binding.appBar, handleIme = true)
        repository = RememberRepository.from(this)

        dataId = intent.getStringExtra(EXTRA_DATA_ID)?.takeIf { id -> id.isNotBlank() }
        if (dataId != null) {
            originalData = repository.dataById(dataId.orEmpty())
            val data = originalData
            if (data == null) {
                Toast.makeText(this, R.string.remember_open_failed, Toast.LENGTH_SHORT).show()
                finish()
                return
            }
            entryId = data.entryId
        } else {
            entryId = intent.getStringExtra(EXTRA_ENTRY_ID).orEmpty()
        }
        val entry = repository.entryById(entryId)
        if (entry == null) {
            Toast.makeText(this, R.string.remember_open_failed, Toast.LENGTH_SHORT).show()
            finish()
            return
        }
        binding.toolbar.title = getString(
            if (dataId == null) R.string.remember_new_data_title else R.string.remember_edit_data_title
        )
        if (dataId != null) {
            binding.toolbar.menu.findItem(R.id.action_import)?.isVisible = false
        }

        binding.toolbar.setNavigationIcon(R.drawable.ic_arrow_back)
        binding.toolbar.setNavigationContentDescription(R.string.action_back)
        binding.toolbar.setNavigationOnClickListener { finish() }
        binding.toolbar.setOnMenuItemClickListener { item ->
            when (item.itemId) {
                R.id.action_import -> {
                    xlsxPicker.launch(
                        arrayOf(
                            "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet",
                            "application/vnd.ms-excel",
                            "application/octet-stream",
                            "application/zip"
                        )
                    )
                    true
                }

                R.id.action_save -> {
                    save()
                    true
                }

                else -> false
            }
        }

        buildFields(
            entry.contents.map { content -> content.id to content.name },
            originalData?.values.orEmpty().associate { value -> value.contentId to value.value }
        )
        applyAppearance()
    }

    override fun onResume() {
        super.onResume()
        applyAppearance()
        BackgroundUi.applyEditorBackground(
            this,
            binding.backgroundImage,
            binding.backgroundScrim
        )
    }

    private fun buildFields(
        contents: List<Pair<String, String>>,
        initialValues: Map<String, String>
    ) {
        binding.formContainer.removeAllViews()
        inputs.clear()
        if (contents.isEmpty()) {
            val hint = TextView(this).apply {
                text = getString(R.string.remember_no_contents)
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
                setTextColor(AppearanceCards.mutedContentColor(this@RememberDataEditActivity))
            }
            binding.formContainer.addView(hint)
            return
        }
        val muted = AppearanceCards.mutedContentColor(this)
        val content = AppearanceCards.contentColor(this)
        contents.forEachIndexed { index, (contentId, contentName) ->
            val label = TextView(this).apply {
                text = contentName
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
                setTextColor(muted)
                layoutParams = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT
                ).apply {
                    topMargin = if (index == 0) 0 else dp(18)
                }
            }
            val input = AppCompatEditText(this).apply {
                hint = getString(R.string.remember_value_hint, contentName)
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 16f)
                setTextColor(content)
                gravity = android.view.Gravity.TOP
                inputType = InputType.TYPE_CLASS_TEXT or
                    InputType.TYPE_TEXT_FLAG_MULTI_LINE or
                    InputType.TYPE_TEXT_FLAG_CAP_SENTENCES
                minLines = 2
                maxLines = 8
                importantForAutofill = View.IMPORTANT_FOR_AUTOFILL_NO
                background = ContextCompat.getDrawable(
                    this@RememberDataEditActivity,
                    R.drawable.bg_form_field
                )
                setPadding(dp(14), dp(14), dp(14), dp(14))
                layoutParams = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT
                ).apply {
                    topMargin = dp(6)
                }
            }
            MutedTextStyler.applyMutedHint(input, this)
            input.setText(initialValues[contentId].orEmpty())
            inputs[contentId] = input
            binding.formContainer.addView(label)
            binding.formContainer.addView(input)
        }
    }

    private fun importXlsx(uri: Uri) {
        Toast.makeText(this, R.string.remember_importing, Toast.LENGTH_SHORT).show()
        val resolver = applicationContext.contentResolver
        Thread {
            val result = runCatching {
                val stream = resolver.openInputStream(uri) ?: return@runCatching null
                stream.use { input -> XlsxReader.read(input) }
            }.getOrNull()
            runOnUiThread {
                if (isFinishing || isDestroyed) return@runOnUiThread
                if (result == null) {
                    Toast.makeText(
                        this,
                        R.string.remember_import_invalid,
                        Toast.LENGTH_SHORT
                    ).show()
                    return@runOnUiThread
                }
                handleImportResult(result)
            }
        }.start()
    }

    private fun handleImportResult(result: XlsxReader.Result) {
        when (result.status) {
            XlsxReader.Status.INVALID -> toast(R.string.remember_import_invalid)
            XlsxReader.Status.EMPTY -> toast(R.string.remember_import_empty)
            XlsxReader.Status.INVALID_HEADER -> toast(R.string.remember_import_invalid_header)
            XlsxReader.Status.DUPLICATE_HEADER -> toast(R.string.remember_import_duplicate_header)
            XlsxReader.Status.TOO_MANY_CONTENTS ->
                toast(R.string.remember_import_too_many_contents)

            XlsxReader.Status.OK -> {
                val outcome = repository.importRows(entryId, result.headers, result.rows)
                when (outcome.status) {
                    RememberImportStatus.SUCCESS -> {
                        Toast.makeText(
                            this,
                            getString(
                                R.string.remember_import_success,
                                outcome.importedData,
                                outcome.addedContents
                            ),
                            Toast.LENGTH_SHORT
                        ).show()
                        setResult(Activity.RESULT_OK)
                        finish()
                    }

                    RememberImportStatus.ENTRY_MISSING ->
                        toast(R.string.remember_open_failed)
                    RememberImportStatus.TOO_MANY_CONTENTS ->
                        toast(R.string.remember_import_too_many_contents)
                    RememberImportStatus.FAILED -> toast(R.string.remember_import_failed)
                }
            }
        }
    }

    private fun toast(messageRes: Int) {
        Toast.makeText(this, messageRes, Toast.LENGTH_SHORT).show()
    }

    private fun save() {
        val values = inputs.map { (contentId, input) ->
            RememberDataValue(
                contentId = contentId,
                value = input.text?.toString().orEmpty()
            )
        }
        val saved = if (dataId == null) {
            repository.addData(entryId, values) != null
        } else {
            repository.updateData(dataId.orEmpty(), values)
        }
        if (!saved) {
            Toast.makeText(this, R.string.remember_save_failed, Toast.LENGTH_SHORT).show()
            return
        }
        setResult(Activity.RESULT_OK)
        finish()
    }

    private fun applyAppearance() {
        ThemeUi.apply(this, binding.appBar, binding.toolbar)
    }

    private fun dp(value: Int): Int =
        (value * resources.displayMetrics.density).roundToInt()
}
