package com.example.dailyrecorder.ui

import android.app.Activity
import android.content.Intent
import android.text.InputFilter
import android.text.InputType
import android.util.TypedValue
import android.view.WindowManager
import android.widget.LinearLayout
import androidx.appcompat.app.AlertDialog
import com.example.dailyrecorder.ForgotPasswordActivity
import com.example.dailyrecorder.R
import com.example.dailyrecorder.security.SecuritySession
import com.example.dailyrecorder.security.SecurityStore
import com.example.dailyrecorder.security.SecurityWork
import com.example.dailyrecorder.security.Vault
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.google.android.material.textfield.TextInputEditText
import com.google.android.material.textfield.TextInputLayout

/**
 * Small PIN prompts used by the password settings screen.  The full-screen
 * [com.example.dailyrecorder.PinActivity] is used for unlocking; these dialogs
 * only set, change or verify the PIN.
 */
object PinDialog {

    fun requestNew(activity: Activity, onSuccess: () -> Unit) {
        val first = field(activity, R.string.security_pin_new_hint)
        val second = field(activity, R.string.security_pin_confirm_hint)
        val container = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(activity, 24), dp(activity, 8), dp(activity, 24), 0)
            addView(first.layout)
            addView(second.layout)
        }
        val dialog = MaterialAlertDialogBuilder(activity)
            .setTitle(R.string.security_pin_dialog_set)
            .setView(container)
            .setPositiveButton(R.string.security_confirm, null)
            .setNegativeButton(R.string.security_cancel, null)
            .create()

        dialog.setOnShowListener {
            dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener {
                val pin = first.input.text?.toString().orEmpty()
                val confirmation = second.input.text?.toString().orEmpty()
                when {
                    !SecurityStore.isValidPin(pin) -> first.layout.error =
                        activity.getString(R.string.security_pin_invalid)

                    pin != confirmation -> second.layout.error =
                        activity.getString(R.string.security_pin_mismatch)

                    else -> {
                        val positive = dialog.getButton(AlertDialog.BUTTON_POSITIVE)
                        positive.isEnabled = false
                        first.layout.error = activity.getString(R.string.security_verifying)
                        val context = activity.applicationContext
                        SecurityWork.run(task = task@{
                            if (!Vault.ensureKeyMaterial()) return@task false
                            if (!SecurityStore.setPin(context, pin)) return@task false
                            Vault.writeRecoveryKey(pin)
                            true
                        }) result@{ result ->
                            if (activity.isFinishing || activity.isDestroyed || !dialog.isShowing) {
                                return@result
                            }
                            positive.isEnabled = true
                            first.layout.error = null
                            if (!result.getOrDefault(false)) {
                                first.layout.error =
                                    activity.getString(R.string.security_vault_failed)
                                return@result
                            }
                            SecuritySession.markAppUnlocked()
                            activity.window.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
                            dialog.dismiss()
                            onSuccess()
                        }
                    }
                }
            }
        }
        dialog.show()
    }

    fun requestRaw(
        activity: Activity,
        titleRes: Int,
        hintRes: Int,
        onPin: (String) -> Unit
    ) {
        val field = field(activity, hintRes)
        val container = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(activity, 24), dp(activity, 8), dp(activity, 24), 0)
            addView(field.layout)
        }
        val dialog = MaterialAlertDialogBuilder(activity)
            .setTitle(titleRes)
            .setView(container)
            .setPositiveButton(R.string.security_confirm, null)
            .setNegativeButton(R.string.security_cancel, null)
            .create()
        dialog.setOnShowListener {
            dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener {
                val pin = field.input.text?.toString().orEmpty()
                if (!SecurityStore.isValidPin(pin)) {
                    field.layout.error = activity.getString(R.string.security_pin_invalid)
                } else {
                    dialog.dismiss()
                    onPin(pin)
                }
            }
        }
        dialog.show()
    }

    fun requestVerify(activity: Activity, onSuccess: () -> Unit) {
        val field = field(activity, R.string.security_pin_hint)
        val container = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(activity, 24), dp(activity, 8), dp(activity, 24), 0)
            addView(field.layout)
        }
        val dialog = MaterialAlertDialogBuilder(activity)
            .setTitle(R.string.security_pin_dialog_verify)
            .setView(container)
            .setPositiveButton(R.string.security_confirm, null)
            .setNegativeButton(R.string.security_cancel, null)
            .setNeutralButton(R.string.forgot_password, null)
            .create()

        dialog.setOnShowListener {
            dialog.getButton(AlertDialog.BUTTON_NEUTRAL).setOnClickListener {
                dialog.dismiss()
                activity.startActivity(
                    Intent(activity, ForgotPasswordActivity::class.java)
                )
            }
            dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener {
                val pin = field.input.text?.toString().orEmpty()
                if (!SecurityStore.isValidPin(pin)) {
                    field.layout.error = activity.getString(R.string.security_pin_invalid)
                    return@setOnClickListener
                }
                val positive = dialog.getButton(AlertDialog.BUTTON_POSITIVE)
                positive.isEnabled = false
                field.layout.error = activity.getString(R.string.security_verifying)
                val context = activity.applicationContext
                SecurityWork.run(task = { SecurityStore.verifyPin(context, pin) }) result@{ result ->
                    if (activity.isFinishing || activity.isDestroyed || !dialog.isShowing) {
                        return@result
                    }
                    positive.isEnabled = true
                    if (!result.getOrDefault(false)) {
                        field.layout.error = activity.getString(R.string.security_wrong_pin)
                        field.input.setText("")
                        field.input.requestFocus()
                        return@result
                    }
                    field.layout.error = null
                    dialog.dismiss()
                    onSuccess()
                }
            }
        }
        dialog.show()
    }

    private data class Field(val layout: TextInputLayout, val input: TextInputEditText)

    private fun field(activity: Activity, hintRes: Int): Field {
        val input = TextInputEditText(activity).apply {
            inputType = InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_VARIATION_PASSWORD
            filters = arrayOf(InputFilter.LengthFilter(4))
            isSingleLine = true
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 20f)
        }
        val layout = TextInputLayout(activity).apply {
            hint = activity.getString(hintRes)
            boxBackgroundMode = TextInputLayout.BOX_BACKGROUND_OUTLINE
            addView(input)
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = dp(activity, 8) }
        }
        return Field(layout, input)
    }

    private fun dp(activity: Activity, value: Int): Int =
        (value * activity.resources.displayMetrics.density).toInt()
}
