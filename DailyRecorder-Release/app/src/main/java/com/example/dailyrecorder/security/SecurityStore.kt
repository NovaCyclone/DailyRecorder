package com.example.dailyrecorder.security

import android.content.Context
import android.content.SharedPreferences
import android.os.Build
import android.util.Base64
import androidx.core.content.edit
import org.json.JSONArray
import org.json.JSONObject
import java.security.MessageDigest
import java.security.SecureRandom
import java.util.Locale
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.PBEKeySpec

/**
 * Stores the app PIN as a salted, slow hash.  The PIN itself is never written
 * to disk; the encrypted diary payload is protected by a random DEK that is
 * wrapped by a non-exportable Android Keystore key (see [Vault]).
 *
 * A four digit PIN only has 10,000 candidates, so the UI must also enforce the
 * retry delay below.  The PIN is an app-access gate, not the file key.
 */
object SecurityStore {

    private const val PREFS_NAME = "app_security"

    private const val KEY_PIN_SALT = "pin_salt"
    private const val KEY_PIN_HASH = "pin_hash"
    private const val KEY_PIN_ALGORITHM = "pin_algorithm"
    private const val KEY_PIN_ITERATIONS = "pin_iterations"
    private const val KEY_APP_LOCK = "app_lock"
    private const val KEY_FAILED_ATTEMPTS = "failed_attempts"
    private const val KEY_LOCKOUT_UNTIL = "lockout_until"

    private const val MODULE_PREFIX = "module_"
    private const val TRASH_PREFIX = "trash_"
    private const val KEY_RECOVERY_QUESTIONS = "recovery_questions"
    private const val PIN_LENGTH = 4
    private const val ITERATIONS = 210_000
    const val MAX_RECOVERY_QUESTIONS = 3

    /** PIN verifier and lock flags that can travel inside a backup. */
    data class PinConfig(
        val salt: String,
        val hash: String,
        val algorithm: String,
        val iterations: Int,
        val appLock: Boolean,
        val modules: Map<String, Boolean>,
        val trash: Map<String, Boolean> = emptyMap()
    )

    private val random = SecureRandom()

    fun preferences(context: Context): SharedPreferences =
        context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    // ---------------------------------------------------------------------
    // PIN
    // ---------------------------------------------------------------------

    fun isValidPin(pin: String): Boolean =
        pin.length == PIN_LENGTH && pin.all { character -> character in '0'..'9' }

    fun hasPin(context: Context): Boolean =
        !preferences(context).getString(KEY_PIN_HASH, null).isNullOrBlank()

    /**
     * Exports the PIN verifier (never the raw PIN) plus the app/module lock
     * switches.  The verifier lets an import install the backup PIN without
     * knowing its clear text.
     */
    fun pinConfig(context: Context): PinConfig? {
        val prefs = preferences(context)
        val salt = prefs.getString(KEY_PIN_SALT, null) ?: return null
        val hash = prefs.getString(KEY_PIN_HASH, null) ?: return null
        if (salt.isBlank() || hash.isBlank()) return null
        return PinConfig(
            salt = salt,
            hash = hash,
            algorithm = prefs.getString(KEY_PIN_ALGORITHM, null) ?: defaultAlgorithm(),
            iterations = prefs.getInt(KEY_PIN_ITERATIONS, ITERATIONS),
            appLock = prefs.getBoolean(KEY_APP_LOCK, true),
            modules = SecurityModule.values().associate { module ->
                module.key to prefs.getBoolean(MODULE_PREFIX + module.key, false)
            },
            trash = SecurityModule.values().associate { module ->
                module.key to prefs.getBoolean(TRASH_PREFIX + module.key, false)
            }
        )
    }

    /**
     * Installs a backup PIN verifier.  Used only when the current install has
     * no PIN; existing PINs and lock switches are never replaced by an import.
     */
    fun applyPinConfig(context: Context, config: PinConfig): Boolean {
        return runCatching {
            decode(config.salt)
            decode(config.hash)
            val prefs = preferences(context)
            prefs.edit {
                putString(KEY_PIN_SALT, config.salt)
                putString(KEY_PIN_HASH, config.hash)
                putString(KEY_PIN_ALGORITHM, config.algorithm)
                putInt(KEY_PIN_ITERATIONS, config.iterations.coerceAtLeast(1))
                putBoolean(KEY_APP_LOCK, config.appLock)
                SecurityModule.values().forEach { module ->
                    putBoolean(
                        MODULE_PREFIX + module.key,
                        config.modules[module.key] ?: false
                    )
                    putBoolean(
                        TRASH_PREFIX + module.key,
                        config.trash[module.key] ?: false
                    )
                }
                putInt(KEY_FAILED_ATTEMPTS, 0)
                putLong(KEY_LOCKOUT_UNTIL, 0L)
            }
            true
        }.getOrDefault(false)
    }

    fun setPin(context: Context, pin: String): Boolean {
        if (!isValidPin(pin)) return false
        val salt = ByteArray(16).also(random::nextBytes)
        val algorithm = defaultAlgorithm()
        val hash = derive(pin, salt, ITERATIONS, algorithm)
        preferences(context).edit {
            putString(KEY_PIN_SALT, encode(salt))
            putString(KEY_PIN_HASH, encode(hash))
            putString(KEY_PIN_ALGORITHM, algorithm)
            putInt(KEY_PIN_ITERATIONS, ITERATIONS)
            putInt(KEY_FAILED_ATTEMPTS, 0)
            putLong(KEY_LOCKOUT_UNTIL, 0L)
        }
        return true
    }

    fun verifyPin(context: Context, pin: String): Boolean {
        if (!isValidPin(pin)) return false
        val prefs = preferences(context)
        val storedHash = prefs.getString(KEY_PIN_HASH, null) ?: return false
        val salt = prefs.getString(KEY_PIN_SALT, null)?.let(::decode) ?: return false
        val algorithm = prefs.getString(KEY_PIN_ALGORITHM, null) ?: defaultAlgorithm()
        val iterations = prefs.getInt(KEY_PIN_ITERATIONS, ITERATIONS)

        val lockoutUntil = prefs.getLong(KEY_LOCKOUT_UNTIL, 0L)
        if (System.currentTimeMillis() < lockoutUntil) return false

        val candidate = derive(pin, salt, iterations, algorithm)
        val expected = decode(storedHash)
        if (MessageDigest.isEqual(candidate, expected)) {
            prefs.edit {
                putInt(KEY_FAILED_ATTEMPTS, 0)
                putLong(KEY_LOCKOUT_UNTIL, 0L)
            }
            return true
        }

        registerFailure(prefs)
        return false
    }

    fun isLockedOut(context: Context): Boolean =
        lockoutRemainingMillis(context) > 0L

    fun lockoutRemainingMillis(context: Context): Long {
        val until = preferences(context).getLong(KEY_LOCKOUT_UNTIL, 0L)
        return (until - System.currentTimeMillis()).coerceAtLeast(0L)
    }

    private fun registerFailure(prefs: SharedPreferences) {
        val failures = prefs.getInt(KEY_FAILED_ATTEMPTS, 0) + 1
        val delayMillis = when {
            failures >= 15 -> 30 * 60 * 1000L
            failures >= 10 -> 5 * 60 * 1000L
            failures >= 5 -> 30 * 1000L
            else -> 0L
        }
        prefs.edit {
            putInt(KEY_FAILED_ATTEMPTS, failures)
            if (delayMillis > 0L) {
                putLong(KEY_LOCKOUT_UNTIL, System.currentTimeMillis() + delayMillis)
            }
        }
    }

    // ---------------------------------------------------------------------
    // Recovery questions (up to 3, answers stored as salted hashes)
    // ---------------------------------------------------------------------

    data class RecoveryQuestionConfig(
        val question: String,
        val answerHash: String,
        val salt: String,
        val iterations: Int,
        val algorithm: String
    )

    fun recoveryQuestions(context: Context): List<RecoveryQuestionConfig> {
        val raw = preferences(context).getString(KEY_RECOVERY_QUESTIONS, null)
            ?: return emptyList()
        return runCatching {
            val array = JSONArray(raw)
            (0 until array.length()).mapNotNull { index ->
                val obj = array.optJSONObject(index) ?: return@mapNotNull null
                val question = obj.optString("question").trim()
                val answerHash = obj.optString("answerHash")
                val salt = obj.optString("salt")
                if (question.isEmpty() || answerHash.isEmpty() || salt.isEmpty()) {
                    null
                } else {
                    RecoveryQuestionConfig(
                        question = question,
                        answerHash = answerHash,
                        salt = salt,
                        iterations = obj.optInt("iterations", ITERATIONS),
                        algorithm = obj.optString("algorithm", defaultAlgorithm())
                    )
                }
            }
        }.getOrDefault(emptyList())
    }

    fun hasRecoveryQuestions(context: Context): Boolean =
        recoveryQuestions(context).isNotEmpty()

    fun hashRecoveryQuestion(question: String, answer: String): RecoveryQuestionConfig? {
        val cleanedQuestion = question.trim()
        val cleanedAnswer = normalizeAnswer(answer)
        if (cleanedQuestion.isEmpty() || cleanedAnswer.isEmpty()) return null
        val salt = ByteArray(16).also(random::nextBytes)
        val algorithm = defaultAlgorithm()
        val hash = derive(cleanedAnswer, salt, ITERATIONS, algorithm)
        return RecoveryQuestionConfig(
            question = cleanedQuestion,
            answerHash = encode(hash),
            salt = encode(salt),
            iterations = ITERATIONS,
            algorithm = algorithm
        )
    }

    fun setRecoveryQuestions(
        context: Context,
        questions: List<RecoveryQuestionConfig>
    ): Boolean = runCatching {
        val cleaned = questions
            .filter { item -> item.question.isNotBlank() }
            .take(MAX_RECOVERY_QUESTIONS)
        val prefs = preferences(context)
        if (cleaned.isEmpty()) {
            prefs.edit { remove(KEY_RECOVERY_QUESTIONS) }
            true
        } else {
            val array = JSONArray()
            cleaned.forEach { item ->
                array.put(JSONObject().apply {
                    put("question", item.question.trim())
                    put("answerHash", item.answerHash)
                    put("salt", item.salt)
                    put("iterations", item.iterations)
                    put("algorithm", item.algorithm)
                })
            }
            prefs.edit { putString(KEY_RECOVERY_QUESTIONS, array.toString()) }
            true
        }
    }.getOrDefault(false)

    fun clearRecoveryQuestions(context: Context) {
        preferences(context).edit { remove(KEY_RECOVERY_QUESTIONS) }
    }

    fun verifyRecoveryAnswer(context: Context, index: Int, answer: String): Boolean {
        val questions = recoveryQuestions(context)
        val item = questions.getOrNull(index) ?: return false
        val cleaned = normalizeAnswer(answer)
        if (cleaned.isEmpty()) return false
        return runCatching {
            val salt = decode(item.salt)
            val expected = decode(item.answerHash)
            val actual = derive(cleaned, salt, item.iterations, item.algorithm)
            MessageDigest.isEqual(actual, expected)
        }.getOrDefault(false)
    }

    private fun normalizeAnswer(answer: String): String =
        answer.trim()
            .replace(Regex("\\s+"), " ")
            .lowercase(Locale.ROOT)

    // ---------------------------------------------------------------------
    // App lock / module locks
    // ---------------------------------------------------------------------

    /** Defaults to on once a PIN exists; the switch in 设置 can turn it off. */
    fun isAppLockEnabled(context: Context): Boolean =
        preferences(context).getBoolean(KEY_APP_LOCK, true)

    fun setAppLockEnabled(context: Context, enabled: Boolean) {
        preferences(context).edit { putBoolean(KEY_APP_LOCK, enabled) }
    }

    fun isModuleLocked(context: Context, module: SecurityModule): Boolean =
        preferences(context).getBoolean(MODULE_PREFIX + module.key, false)

    fun setModuleLocked(context: Context, module: SecurityModule, locked: Boolean) {
        preferences(context).edit { putBoolean(MODULE_PREFIX + module.key, locked) }
    }

    fun anyModuleLocked(context: Context): Boolean =
        SecurityModule.values().any { module -> isModuleLocked(context, module) }

    // ---------------------------------------------------------------------
    // Optional encryption of the diary/long-note "最近删除" category
    // ---------------------------------------------------------------------

    fun isTrashEncrypted(context: Context, module: SecurityModule): Boolean =
        preferences(context).getBoolean(TRASH_PREFIX + module.key, false)

    fun setTrashEncrypted(context: Context, module: SecurityModule, encrypted: Boolean) {
        preferences(context).edit { putBoolean(TRASH_PREFIX + module.key, encrypted) }
    }

    fun anyTrashEncrypted(context: Context): Boolean =
        SecurityModule.values().any { module -> isTrashEncrypted(context, module) }

    fun clearPin(context: Context) {
        val prefs = preferences(context)
        prefs.edit {
            remove(KEY_PIN_SALT)
            remove(KEY_PIN_HASH)
            remove(KEY_PIN_ALGORITHM)
            remove(KEY_PIN_ITERATIONS)
            remove(KEY_APP_LOCK)
            remove(KEY_FAILED_ATTEMPTS)
            remove(KEY_LOCKOUT_UNTIL)
            remove(KEY_RECOVERY_QUESTIONS)
            SecurityModule.values().forEach { module ->
                remove(MODULE_PREFIX + module.key)
                remove(TRASH_PREFIX + module.key)
            }
        }
    }

    fun defaultAlgorithm(): String =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            "PBKDF2WithHmacSHA256"
        } else {
            // PBKDF2WithHmacSHA256 was added in API 26; keep API 24/25 working.
            "PBKDF2WithHmacSHA1"
        }

    private fun derive(
        pin: String,
        salt: ByteArray,
        iterations: Int,
        algorithm: String
    ): ByteArray {
        val spec = PBEKeySpec(pin.toCharArray(), salt, iterations, 256)
        return try {
            SecretKeyFactory.getInstance(algorithm).generateSecret(spec).encoded
        } finally {
            spec.clearPassword()
        }
    }

    private fun encode(bytes: ByteArray): String =
        Base64.encodeToString(bytes, Base64.NO_WRAP)

    private fun decode(value: String): ByteArray =
        Base64.decode(value, Base64.NO_WRAP)
}
