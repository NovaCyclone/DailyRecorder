package com.example.dailyrecorder

import android.content.res.ColorStateList
import android.os.Bundle
import android.view.View
import android.widget.RadioButton
import android.widget.Toast
import com.example.dailyrecorder.databinding.ActivityForgotPasswordBinding
import com.example.dailyrecorder.security.SecurityStore
import com.example.dailyrecorder.security.SecurityWork
import com.example.dailyrecorder.ui.AppearanceCards
import com.example.dailyrecorder.ui.AppearanceColors
import com.example.dailyrecorder.ui.BackgroundUi
import com.example.dailyrecorder.ui.BaseActivity
import com.example.dailyrecorder.ui.PinDialog
import com.example.dailyrecorder.ui.ThemePalette
import com.example.dailyrecorder.ui.ThemeUi

/**
 * Password reset via one of the user's recovery questions.  This page is
 * exempt from the normal app lock: it is reachable from a locked PIN page.
 */
class ForgotPasswordActivity : BaseActivity() {

    private lateinit var binding: ActivityForgotPasswordBinding
    private var verifying = false
    private var questions: List<SecurityStore.RecoveryQuestionConfig> = emptyList()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityForgotPasswordBinding.inflate(layoutInflater)
        setContentView(binding.root)
        applyEdgeToEdge(binding.contentRoot, binding.appBar)
        binding.toolbar.setNavigationIcon(R.drawable.ic_arrow_back)
        binding.toolbar.setNavigationContentDescription(R.string.action_back)
        binding.toolbar.setNavigationOnClickListener { finish() }

        questions = SecurityStore.recoveryQuestions(this)
        setupQuestions()
        binding.forgotSubmit.setOnClickListener { verifyAnswer() }
        binding.forgotAnswer.setOnEditorActionListener { _, _, _ ->
            verifyAnswer()
            true
        }
        applyAppearance()
        applyBackground()
    }

    override fun onResume() {
        super.onResume()
        applyAppearance()
        applyBackground()
    }

    private fun setupQuestions() {
        binding.forgotQuestionGroup.removeAllViews()
        if (questions.isEmpty()) {
            binding.forgotQuestionCard.visibility = View.GONE
            binding.forgotAnswerLayout.visibility = View.GONE
            binding.forgotSubmit.visibility = View.GONE
            binding.forgotNoQuestions.visibility = View.VISIBLE
            return
        }

        questions.forEachIndexed { index, item ->
            val button = RadioButton(this).apply {
                id = View.generateViewId()
                tag = index
                text = item.question
                textSize = 15f
                setPadding(dp(10), dp(8), dp(10), dp(8))
            }
            binding.forgotQuestionGroup.addView(button)
            if (index == 0) binding.forgotQuestionGroup.check(button.id)
        }
        binding.forgotNoQuestions.visibility = View.GONE
    }

    private fun verifyAnswer() {
        if (verifying || questions.isEmpty()) return
        val selectedId = binding.forgotQuestionGroup.checkedRadioButtonId
        val selected = binding.forgotQuestionGroup.findViewById<RadioButton>(selectedId)
        if (selected == null) {
            showError(getString(R.string.forgot_no_answer))
            return
        }
        val index = (selected.tag as? Int) ?: 0
        val answer = binding.forgotAnswer.text?.toString().orEmpty().trim()
        if (answer.isEmpty()) {
            showError(getString(R.string.forgot_no_answer))
            return
        }

        verifying = true
        binding.forgotSubmit.isEnabled = false
        showError(getString(R.string.forgot_verifying))
        val appContext = applicationContext
        SecurityWork.run(task = {
            SecurityStore.verifyRecoveryAnswer(appContext, index, answer)
        }) result@{ result ->
            if (isFinishing || isDestroyed) return@result
            verifying = false
            binding.forgotSubmit.isEnabled = true
            if (!result.getOrDefault(false)) {
                binding.forgotAnswer.setText("")
                showError(getString(R.string.forgot_wrong_answer))
                binding.forgotAnswer.requestFocus()
                return@result
            }

            // The answer is correct: let the user choose a new 4-digit PIN.
            PinDialog.requestNew(this) {
                Toast.makeText(this, R.string.forgot_reset_done, Toast.LENGTH_SHORT).show()
                setResult(RESULT_OK)
                finish()
            }
        }
    }

    private fun showError(message: CharSequence) {
        binding.forgotError.text = message
        binding.forgotError.visibility = View.VISIBLE
    }

    private fun applyAppearance() {
        ThemeUi.apply(this, binding.appBar, binding.toolbar)
        val cardColor = AppearanceCards.cardColor(this)
        val border = AppearanceCards.borderColor(this)
        val content = AppearanceCards.contentColor(this)
        val secondary = AppearanceCards.mutedContentColor(this)
        val theme = AppearanceColors.themeColor(this)

        binding.forgotSubtitle.setTextColor(secondary)
        binding.forgotQuestionCard.setCardBackgroundColor(cardColor)
        binding.forgotQuestionCard.setStrokeColor(border)
        binding.forgotNoQuestions.setTextColor(secondary)
        binding.forgotAnswer.setTextColor(content)
        binding.forgotAnswerLayout.setHintTextColor(ColorStateList.valueOf(secondary))
        binding.forgotError.setTextColor(secondary)
        binding.forgotSubmit.backgroundTintList = ColorStateList.valueOf(theme)
        binding.forgotSubmit.setTextColor(ThemePalette.contrastOn(theme))

        for (index in 0 until binding.forgotQuestionGroup.childCount) {
            val child = binding.forgotQuestionGroup.getChildAt(index)
            if (child is RadioButton) {
                child.setTextColor(content)
                child.buttonTintList = ColorStateList.valueOf(theme)
            }
        }
    }

    private fun applyBackground() {
        BackgroundUi.apply(this, binding.backgroundImage, binding.backgroundScrim)
    }

    private fun dp(value: Int): Int = (value * resources.displayMetrics.density).toInt()
}
