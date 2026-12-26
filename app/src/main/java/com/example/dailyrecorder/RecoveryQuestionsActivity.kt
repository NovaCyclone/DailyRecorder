package com.example.dailyrecorder

import android.content.res.ColorStateList
import android.os.Bundle
import android.view.View
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import com.example.dailyrecorder.databinding.ActivityRecoveryQuestionsBinding
import com.example.dailyrecorder.security.SecuritySession
import com.example.dailyrecorder.security.SecurityStore
import com.example.dailyrecorder.security.SecurityWork
import com.example.dailyrecorder.ui.AppearanceCards
import com.example.dailyrecorder.ui.BackgroundUi
import com.example.dailyrecorder.ui.BaseActivity
import com.example.dailyrecorder.ui.ThemePalette
import com.example.dailyrecorder.ui.ThemeUi
import com.google.android.material.card.MaterialCardView
import com.google.android.material.textfield.TextInputEditText
import com.google.android.material.textfield.TextInputLayout

/**
 * Editor for up to three custom recovery questions.  Answers are never stored
 * in plain text; [SecurityStore] keeps a salted PBKDF2 hash for each answer.
 */
class RecoveryQuestionsActivity : BaseActivity() {

    private lateinit var binding: ActivityRecoveryQuestionsBinding
    private val questionInputs = mutableListOf<TextInputEditText>()
    private val answerInputs = mutableListOf<TextInputEditText>()
    private val answerLayouts = mutableListOf<TextInputLayout>()
    private val cards = mutableListOf<MaterialCardView>()
    private val labels = mutableListOf<TextView>()
    private var saving = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityRecoveryQuestionsBinding.inflate(layoutInflater)
        setContentView(binding.root)
        applyEdgeToEdge(binding.contentRoot, binding.appBar)

        if (!SecurityStore.hasPin(this)) {
            toast(R.string.recovery_need_pin)
            finish()
            return
        }
        if (!SecuritySession.isPasswordSettingsUnlocked()) {
            finish()
            return
        }

        binding.toolbar.setNavigationIcon(R.drawable.ic_arrow_back)
        binding.toolbar.setNavigationContentDescription(R.string.action_back)
        binding.toolbar.setNavigationOnClickListener { finish() }
        binding.recoverySave.setOnClickListener { save() }

        setupRows()
        applyAppearance()
        applyBackground()
    }

    override fun onResume() {
        super.onResume()
        if (!SecurityStore.hasPin(this) || !SecuritySession.isPasswordSettingsUnlocked()) {
            finish()
            return
        }
        applyAppearance()
        applyBackground()
    }

    private fun setupRows() {
        val existing = SecurityStore.recoveryQuestions(this)
        repeat(SecurityStore.MAX_RECOVERY_QUESTIONS) { index ->
            val card = MaterialCardView(this).apply {
                layoutParams = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT
                ).apply { bottomMargin = dp(12) }
                radius = dp(16).toFloat()
                cardElevation = 0f
                strokeWidth = dp(1)
            }
            val content = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                setPadding(dp(16), dp(12), dp(16), dp(14))
            }
            val label = TextView(this).apply {
                text = getString(R.string.recovery_question_index, index + 1)
                textSize = 12f
                setPadding(0, 0, 0, dp(2))
            }
            val questionField = inputField(R.string.recovery_question_hint)
            questionField.input.setText(existing.getOrNull(index)?.question.orEmpty())
            val answerField = inputField(R.string.recovery_answer_hint)
            if (existing.getOrNull(index) != null) {
                answerField.layout.helperText =
                    getString(R.string.recovery_answer_keep_hint)
            }

            content.addView(label)
            content.addView(questionField.layout)
            content.addView(answerField.layout)
            card.addView(content)
            binding.recoveryContainer.addView(card)
            cards += card
            labels += label
            questionInputs += questionField.input
            answerLayouts += answerField.layout
            answerInputs += answerField.input
        }
    }

    private data class InputField(val layout: TextInputLayout, val input: TextInputEditText)

    private fun inputField(hintRes: Int): InputField {
        val input = TextInputEditText(this).apply {
            textSize = 16f
            maxLines = 2
        }
        val layout = TextInputLayout(this).apply {
            hint = getString(hintRes)
            boxBackgroundMode = TextInputLayout.BOX_BACKGROUND_OUTLINE
            addView(input)
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = dp(6) }
        }
        return InputField(layout, input)
    }

    private fun save() {
        if (saving) return
        val existing = SecurityStore.recoveryQuestions(this)
        data class Draft(
            val index: Int,
            val question: String,
            val answer: String,
            val existing: SecurityStore.RecoveryQuestionConfig?
        )

        val drafts = mutableListOf<Draft>()
        questionInputs.forEachIndexed { index, input ->
            val question = input.text?.toString()?.trim().orEmpty()
            if (question.isEmpty()) return@forEachIndexed
            val answer = answerInputs[index].text?.toString()?.trim().orEmpty()
            val old = existing.getOrNull(index)
            when {
                answer.isNotEmpty() -> drafts += Draft(index, question, answer, null)
                old != null && old.question == question ->
                    drafts += Draft(index, question, "", old)
                else -> {
                    answerLayouts[index].error =
                        getString(R.string.recovery_need_new_answer)
                    return
                }
            }
        }

        saving = true
        binding.recoverySave.isEnabled = false
        toast(R.string.security_working)
        val context = applicationContext
        SecurityWork.run(task = task@{
            val configs = mutableListOf<SecurityStore.RecoveryQuestionConfig>()
            for (draft in drafts) {
                val config = if (draft.existing != null) {
                    draft.existing
                } else {
                    SecurityStore.hashRecoveryQuestion(draft.question, draft.answer)
                        ?: return@task false
                }
                configs += config
            }
            SecurityStore.setRecoveryQuestions(context, configs)
        }) result@{ result ->
            saving = false
            binding.recoverySave.isEnabled = true
            if (isFinishing || isDestroyed) return@result
            if (result.getOrDefault(false)) {
                toast(R.string.recovery_saved)
                finish()
            } else {
                toast(R.string.recovery_save_failed)
            }
        }
    }

    private fun applyAppearance() {
        ThemeUi.apply(this, binding.appBar, binding.toolbar)
        val cardColor = AppearanceCards.cardColor(this)
        val border = AppearanceCards.borderColor(this)
        val content = AppearanceCards.contentColor(this)
        val secondary = AppearanceCards.mutedContentColor(this)
        val theme = com.example.dailyrecorder.ui.AppearanceColors.themeColor(this)

        binding.recoverySubtitle.setTextColor(secondary)
        binding.recoveryHint.setTextColor(secondary)
        cards.forEach { card ->
            card.setCardBackgroundColor(cardColor)
            card.setStrokeColor(border)
        }
        labels.forEach { label -> label.setTextColor(secondary) }
        questionInputs.forEach { input -> input.setTextColor(content) }
        answerInputs.forEach { input -> input.setTextColor(content) }
        answerLayouts.forEach { layout -> layout.setHintTextColor(ColorStateList.valueOf(secondary)) }
        binding.recoverySave.backgroundTintList = ColorStateList.valueOf(theme)
        binding.recoverySave.setTextColor(ThemePalette.contrastOn(theme))
    }

    private fun applyBackground() {
        BackgroundUi.apply(this, binding.backgroundImage, binding.backgroundScrim)
    }

    private fun toast(messageRes: Int) {
        Toast.makeText(this, messageRes, Toast.LENGTH_SHORT).show()
    }

    private fun dp(value: Int): Int = (value * resources.displayMetrics.density).toInt()
}
