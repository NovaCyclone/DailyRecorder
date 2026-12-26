package com.example.dailyrecorder.security

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import androidx.core.content.edit
import org.json.JSONObject
import java.io.File
import java.io.FileInputStream
import java.security.KeyStore
import java.security.SecureRandom
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.PBEKeySpec
import javax.crypto.spec.SecretKeySpec

/**
 * AES-256-GCM helper for the locked/hidden diary payload.
 *
 * Key layout:
 *  - a random 256-bit DEK encrypts the files;
 *  - the DEK is wrapped by a non-exportable AES key in Android Keystore;
 *  - the PIN only gates the UI, it is not the file key.
 *
 * A file/string format carries its own 12-byte GCM nonce.  The AAD is the
 * file's path relative to the data root, so an encrypted body cannot be moved
 * over a title or another diary.
 */
object Vault {

    private const val KEYSTORE = "AndroidKeyStore"
    private const val KEY_ALIAS = "daily_recorder_vault_dek"
    private const val KEY_WRAPPED_DEK = "vault_wrapped_dek"
    private const val DEK_AAD = "daily-recorder-dek-v1"
    private const val RECOVERY_AAD = "daily-recorder-recovery-v1"
    private const val RECOVERY_FILE = "vault.key"
    private const val IMPORTED_RECOVERY_FILE = "imported-vault.key"
    private const val RECOVERY_ITERATIONS = 210_000
    // PBKDF2WithHmacSHA256 is API 26+; the portable backup copy uses SHA-1 so
    // it can also be recovered on an API 24/25 device.  600k iterations keeps
    // the PRF cost high for a 4-digit PIN.
    private const val RECOVERY_ALGORITHM = "PBKDF2WithHmacSHA1"
    private const val BACKUP_AAD = "daily-recorder-backup-dek-v1"
    private const val BACKUP_ITERATIONS = 210_000
    private const val BACKUP_ALGORITHM = "PBKDF2WithHmacSHA1"
    private const val TRANSFORMATION = "AES/GCM/NoPadding"
    private const val NONCE_SIZE = 12
    private const val TAG_BITS = 128
    private const val DEK_SIZE = 32

    private const val TEXT_PREFIX = "DRV1:"
    private val BINARY_MAGIC = byteArrayOf('D'.code.toByte(), 'R'.code.toByte(), 'V'.code.toByte(), '1'.code.toByte())

    private val random = SecureRandom()

    @Volatile
    private var applicationContext: Context? = null

    @Volatile
    private var cachedDek: ByteArray? = null

    @Volatile
    private var localKeyProbe: Boolean? = null

    fun init(context: Context) {
        applicationContext = context.applicationContext
    }

    fun isInitialized(): Boolean = applicationContext != null

    // ---------------------------------------------------------------------
    // Public file/string API
    // ---------------------------------------------------------------------

    fun isEncryptedText(text: CharSequence?): Boolean =
        text?.startsWith(TEXT_PREFIX) == true

    fun encryptText(plainText: String, aad: String): String? {
        val payload = encryptRaw(plainText.toByteArray(Charsets.UTF_8), aad) ?: return null
        return TEXT_PREFIX + Base64.encodeToString(payload, Base64.NO_WRAP)
    }

    /**
     * Returns the plain text for an encrypted value, the input for a legacy
     * plain value, or null when the key is unavailable / the tag is invalid.
     */
    fun decryptText(text: String, aad: String): String? {
        if (!isEncryptedText(text)) return text
        val payload = runCatching {
            Base64.decode(text.substring(TEXT_PREFIX.length), Base64.NO_WRAP)
        }.getOrNull() ?: return null
        val plain = decryptRaw(payload, aad) ?: return null
        return runCatching { String(plain, Charsets.UTF_8) }.getOrNull()
    }

    fun encryptTextWithDek(plainText: String, aad: String, dek: ByteArray): String? {
        val payload = encryptRaw(plainText.toByteArray(Charsets.UTF_8), aad, dek) ?: return null
        return TEXT_PREFIX + Base64.encodeToString(payload, Base64.NO_WRAP)
    }

    fun decryptTextWithDek(text: String, aad: String, dek: ByteArray): String? {
        if (!isEncryptedText(text)) return text
        val payload = runCatching {
            Base64.decode(text.substring(TEXT_PREFIX.length), Base64.NO_WRAP)
        }.getOrNull() ?: return null
        val plain = decryptRaw(payload, aad, dek) ?: return null
        return runCatching { String(plain, Charsets.UTF_8) }.getOrNull()
    }

    fun encryptBytesWithDek(plainBytes: ByteArray, aad: String, dek: ByteArray): ByteArray? {
        val payload = encryptRaw(plainBytes, aad, dek) ?: return null
        return BINARY_MAGIC + payload
    }

    fun decryptBytesWithDek(bytes: ByteArray, aad: String, dek: ByteArray): ByteArray? {
        if (!isEncryptedBytes(bytes)) return bytes
        return decryptRaw(bytes.copyOfRange(BINARY_MAGIC.size, bytes.size), aad, dek)
    }

    fun isEncryptedBytes(bytes: ByteArray): Boolean =
        bytes.size > BINARY_MAGIC.size && BINARY_MAGIC.indices.all { index ->
            bytes[index] == BINARY_MAGIC[index]
        }

    fun encryptBytes(plainBytes: ByteArray, aad: String): ByteArray? {
        val payload = encryptRaw(plainBytes, aad) ?: return null
        return BINARY_MAGIC + payload
    }

    fun decryptBytes(bytes: ByteArray, aad: String): ByteArray? {
        if (!isEncryptedBytes(bytes)) return bytes
        return decryptRaw(bytes.copyOfRange(BINARY_MAGIC.size, bytes.size), aad)
    }

    /** AAD used by encrypted diary/long-note images, from the data-root path. */
    fun aadForImageFile(file: File): String? {
        val path = file.invariantSeparatorsPath
        for (marker in listOf("/diaries/", "/longnotes/")) {
            val index = path.lastIndexOf(marker)
            if (index >= 0) return path.substring(index + 1)
        }
        return null
    }

    fun isEncryptedFile(file: File): Boolean {
        if (!file.isFile || file.length() < 5L) return false
        return runCatching {
            FileInputStream(file).use { input ->
                val header = ByteArray(5)
                if (input.read(header) != header.size) return@use false
                val textHeader = TEXT_PREFIX.toByteArray(Charsets.US_ASCII)
                header.contentEquals(textHeader) ||
                    BINARY_MAGIC.indices.all { index -> header[index] == BINARY_MAGIC[index] }
            }
        }.getOrDefault(false)
    }

    // ---------------------------------------------------------------------
    // Portable PIN-wrapped recovery copy (for backups / reinstall)
    // ---------------------------------------------------------------------

    /** A copy of the current DEK for backup key migration. */
    fun currentDekCopy(): ByteArray? = dekOrNull()?.copyOf()

    /**
     * Installs a DEK wrapped by this device's Keystore key.  Used by a backup
     * import when the restore install has no password/key of its own.
     */
    fun installDek(dek: ByteArray, force: Boolean = false): Boolean {
        if (dek.size != DEK_SIZE) return false
        if (!force && hasLocalKeyMaterial()) return false
        if (!storeWrappedDek(dek)) return false
        cachedDek = dek.copyOf()
        localKeyProbe = true
        return true
    }

    /**
     * Portable backup wrapping of the DEK.  The wrapping key is derived from
     * the stored PIN verifier, not the raw PIN, so an import can migrate keys
     * without keeping the PIN in clear text.
     *
     * The backup zip must be treated as sensitive: it contains this wrapped
     * DEK and the PIN verifier, so it is not a replacement for a strong PIN.
     */
    fun createBackupDek(config: SecurityStore.PinConfig): JSONObject? {
        if (config.hash.isBlank() || config.salt.isBlank()) return null
        val dek = dekOrNull() ?: return null
        return runCatching {
            val salt = ByteArray(16).also(random::nextBytes)
            val kek = deriveKey(config.hash, salt, BACKUP_ITERATIONS, BACKUP_ALGORITHM)
            val cipher = Cipher.getInstance(TRANSFORMATION)
            cipher.init(Cipher.ENCRYPT_MODE, SecretKeySpec(kek, "AES"))
            cipher.updateAAD(BACKUP_AAD.toByteArray(Charsets.UTF_8))
            val wrapped = cipher.iv + cipher.doFinal(dek)
            JSONObject().apply {
                put("version", 1)
                put("salt", Base64.encodeToString(salt, Base64.NO_WRAP))
                put("iterations", BACKUP_ITERATIONS)
                put("algorithm", BACKUP_ALGORITHM)
                put("wrapped", Base64.encodeToString(wrapped, Base64.NO_WRAP))
            }
        }.getOrNull()
    }

    fun readBackupDek(
        config: SecurityStore.PinConfig,
        json: JSONObject
    ): ByteArray? {
        if (json.optInt("version", 0) != 1) return null
        return runCatching {
            val salt = Base64.decode(json.getString("salt"), Base64.NO_WRAP)
            val iterations = json.optInt("iterations", BACKUP_ITERATIONS)
            val algorithm = json.optString("algorithm", BACKUP_ALGORITHM)
            val wrapped = Base64.decode(json.getString("wrapped"), Base64.NO_WRAP)
            if (wrapped.size <= NONCE_SIZE) return null
            val kek = deriveKey(config.hash, salt, iterations, algorithm)
            val cipher = Cipher.getInstance(TRANSFORMATION)
            cipher.init(
                Cipher.DECRYPT_MODE,
                SecretKeySpec(kek, "AES"),
                GCMParameterSpec(TAG_BITS, wrapped.copyOfRange(0, NONCE_SIZE))
            )
            cipher.updateAAD(BACKUP_AAD.toByteArray(Charsets.UTF_8))
            val dek = cipher.doFinal(wrapped.copyOfRange(NONCE_SIZE, wrapped.size))
            if (dek.size == DEK_SIZE) dek else null
        }.getOrNull()
    }

    /**
     * Writes a second copy of the DEK wrapped by the PIN.  It lives under
     * `security/vault.key`, which [com.example.dailyrecorder.data.BackupManager]
     * includes in the zip.  A new device can unwrap it with the same PIN even
     * though its own Android Keystore key is different.
     */
    fun writeRecoveryKey(pin: String): Boolean {
        if (!SecurityStore.isValidPin(pin)) return false
        val context = applicationContext ?: return false
        val dek = dekOrNull() ?: return false
        return runCatching {
            val salt = ByteArray(16).also(random::nextBytes)
            val algorithm = RECOVERY_ALGORITHM
            val kek = deriveKey(pin, salt, RECOVERY_ITERATIONS, algorithm)
            val cipher = Cipher.getInstance(TRANSFORMATION)
            cipher.init(Cipher.ENCRYPT_MODE, SecretKeySpec(kek, "AES"))
            cipher.updateAAD(RECOVERY_AAD.toByteArray(Charsets.UTF_8))
            val wrapped = cipher.iv + cipher.doFinal(dek)
            val json = JSONObject().apply {
                put("version", 1)
                put("salt", Base64.encodeToString(salt, Base64.NO_WRAP))
                put("iterations", RECOVERY_ITERATIONS)
                put("algorithm", algorithm)
                put("wrapped", Base64.encodeToString(wrapped, Base64.NO_WRAP))
            }
            val file = recoveryFile(context)
            file.parentFile?.mkdirs()
            val temp = File(file.parentFile, "${file.name}.tmp")
            temp.writeText(json.toString(2), Charsets.UTF_8)
            if (!temp.renameTo(file)) {
                temp.copyTo(file, overwrite = true)
                temp.delete()
            }
            true
        }.getOrDefault(false)
    }

    fun hasRecoveryFile(context: Context): Boolean =
        recoveryFile(context).isFile

    fun hasImportedRecoveryFile(context: Context): Boolean =
        importedRecoveryFile(context).isFile

    fun clearImportedRecoveryFile(context: Context) {
        importedRecoveryFile(context).delete()
    }

    /** True when this install already has a usable Keystore-wrapped DEK. */
    fun hasLocalKeyMaterial(): Boolean {
        localKeyProbe?.let { return it }
        val available = cachedDek != null || unwrapStoredDek() != null
        localKeyProbe = available
        return available
    }

    /**
     * Restores the DEK from `security/imported-vault.key` using the old PIN and
     * re-wraps it with this device's Keystore key.  Refuses to replace a local
     * key, so an existing install cannot accidentally lose access.
     */
    fun recoverFromImportedKey(pin: String, force: Boolean = false): Boolean {
        if (!force && hasLocalKeyMaterial()) return false
        val context = applicationContext ?: return false
        if (!SecurityStore.isValidPin(pin)) return false
        val file = when {
            importedRecoveryFile(context).isFile -> importedRecoveryFile(context)
            recoveryFile(context).isFile -> recoveryFile(context)
            else -> return false
        }
        return runCatching {
            val json = JSONObject(file.readText(Charsets.UTF_8))
            if (json.optInt("version", 0) != 1) return false
            val salt = Base64.decode(json.getString("salt"), Base64.NO_WRAP)
            val iterations = json.optInt("iterations", RECOVERY_ITERATIONS)
            val algorithm = json.optString("algorithm", RECOVERY_ALGORITHM)
            val wrapped = Base64.decode(json.getString("wrapped"), Base64.NO_WRAP)
            if (wrapped.size <= NONCE_SIZE) return false
            val kek = deriveKey(pin, salt, iterations, algorithm)
            val cipher = Cipher.getInstance(TRANSFORMATION)
            cipher.init(
                Cipher.DECRYPT_MODE,
                SecretKeySpec(kek, "AES"),
                GCMParameterSpec(TAG_BITS, wrapped.copyOfRange(0, NONCE_SIZE))
            )
            cipher.updateAAD(RECOVERY_AAD.toByteArray(Charsets.UTF_8))
            val dek = cipher.doFinal(wrapped.copyOfRange(NONCE_SIZE, wrapped.size))
            if (dek.size != DEK_SIZE) return false
            if (!storeWrappedDek(dek)) return false
            cachedDek = dek
            localKeyProbe = true
            writeRecoveryKey(pin)
            true
        }.getOrDefault(false)
    }

    private fun recoveryFile(context: Context): File =
        File(File(context.getExternalFilesDir(null) ?: context.filesDir, "security"), RECOVERY_FILE)

    private fun importedRecoveryFile(context: Context): File =
        File(File(context.getExternalFilesDir(null) ?: context.filesDir, "security"), IMPORTED_RECOVERY_FILE)

    private fun deriveKey(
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

    /** Makes sure a DEK exists and can be unwrapped with the Keystore key. */
    fun ensureKeyMaterial(): Boolean {
        if (applicationContext == null) return false
        if (cachedDek != null) return true
        return synchronized(this) {
            if (cachedDek != null) return@synchronized true
            val hasStoredDek = applicationContext
                ?.let { SecurityStore.preferences(it).getString(KEY_WRAPPED_DEK, null) }
                .isNullOrBlank()
                .not()
            val existing = unwrapStoredDek()
            if (existing != null) {
                cachedDek = existing
                return@synchronized true
            }
            // Never replace an existing wrapped DEK that cannot be unwrapped:
            // that would make every encrypted diary permanently unreadable.
            if (hasStoredDek) return@synchronized false

            val generated = ByteArray(DEK_SIZE).also(random::nextBytes)
            if (storeWrappedDek(generated)) {
                cachedDek = generated
                localKeyProbe = true
                true
            } else {
                false
            }
        }
    }

    /** Removes the DEK and its Keystore key. Only safe when no encrypted file remains. */
    fun clear() {
        synchronized(this) {
            cachedDek = null
            localKeyProbe = null
            runCatching {
                val keyStore = KeyStore.getInstance(KEYSTORE).apply { load(null) }
                if (keyStore.containsAlias(KEY_ALIAS)) keyStore.deleteEntry(KEY_ALIAS)
            }
            applicationContext?.let { context ->
                SecurityStore.preferences(context).edit { remove(KEY_WRAPPED_DEK) }
                recoveryFile(context).delete()
            }
        }
    }

    // ---------------------------------------------------------------------
    // AES-GCM
    // ---------------------------------------------------------------------

    private fun encryptRaw(plainBytes: ByteArray, aad: String): ByteArray? {
        val dek = dekOrNull() ?: return null
        return encryptRaw(plainBytes, aad, dek)
    }

    private fun encryptRaw(plainBytes: ByteArray, aad: String, dek: ByteArray): ByteArray? {
        return runCatching {
            val cipher = Cipher.getInstance(TRANSFORMATION)
            cipher.init(Cipher.ENCRYPT_MODE, SecretKeySpec(dek, "AES"))
            cipher.updateAAD(aad.toByteArray(Charsets.UTF_8))
            val cipherText = cipher.doFinal(plainBytes)
            cipher.iv + cipherText
        }.getOrNull()
    }

    private fun decryptRaw(payload: ByteArray, aad: String): ByteArray? {
        if (payload.size <= NONCE_SIZE) return null
        val dek = dekOrNull() ?: return null
        return decryptRaw(payload, aad, dek)
    }

    private fun decryptRaw(payload: ByteArray, aad: String, dek: ByteArray): ByteArray? {
        if (payload.size <= NONCE_SIZE) return null
        val nonce = payload.copyOfRange(0, NONCE_SIZE)
        val cipherText = payload.copyOfRange(NONCE_SIZE, payload.size)
        return runCatching {
            val cipher = Cipher.getInstance(TRANSFORMATION)
            cipher.init(
                Cipher.DECRYPT_MODE,
                SecretKeySpec(dek, "AES"),
                GCMParameterSpec(TAG_BITS, nonce)
            )
            cipher.updateAAD(aad.toByteArray(Charsets.UTF_8))
            cipher.doFinal(cipherText)
        }.getOrNull()
    }

    private fun dekOrNull(): ByteArray? {
        cachedDek?.let { return it }
        return synchronized(this) {
            cachedDek ?: unwrapStoredDek()?.also { cachedDek = it }
        }
    }

    // ---------------------------------------------------------------------
    // Keystore wrapping
    // ---------------------------------------------------------------------

    private fun unwrapStoredDek(): ByteArray? {
        val context = applicationContext ?: return null
        val stored = SecurityStore.preferences(context)
            .getString(KEY_WRAPPED_DEK, null)
            ?: return null
        val payload = runCatching { Base64.decode(stored, Base64.NO_WRAP) }.getOrNull()
            ?: return null
        if (payload.size <= NONCE_SIZE) return null
        return runCatching {
            val key = keystoreKey()
            val cipher = Cipher.getInstance(TRANSFORMATION)
            cipher.init(
                Cipher.DECRYPT_MODE,
                key,
                GCMParameterSpec(TAG_BITS, payload.copyOfRange(0, NONCE_SIZE))
            )
            cipher.updateAAD(DEK_AAD.toByteArray(Charsets.UTF_8))
            cipher.doFinal(payload.copyOfRange(NONCE_SIZE, payload.size))
        }.getOrNull()
    }

    private fun storeWrappedDek(dek: ByteArray): Boolean {
        val context = applicationContext ?: return false
        return runCatching {
            val key = keystoreKey()
            val cipher = Cipher.getInstance(TRANSFORMATION)
            cipher.init(Cipher.ENCRYPT_MODE, key)
            cipher.updateAAD(DEK_AAD.toByteArray(Charsets.UTF_8))
            val wrapped = cipher.iv + cipher.doFinal(dek)
            SecurityStore.preferences(context).edit {
                putString(KEY_WRAPPED_DEK, Base64.encodeToString(wrapped, Base64.NO_WRAP))
            }
            localKeyProbe = true
            true
        }.getOrDefault(false)
    }

    private fun keystoreKey(): SecretKey {
        val keyStore = KeyStore.getInstance(KEYSTORE).apply { load(null) }
        (keyStore.getKey(KEY_ALIAS, null) as? SecretKey)?.let { return it }

        val generator = KeyGenerator.getInstance(
            KeyProperties.KEY_ALGORITHM_AES,
            KEYSTORE
        )
        generator.init(
            KeyGenParameterSpec.Builder(
                KEY_ALIAS,
                KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT
            )
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setKeySize(256)
                .build()
        )
        return generator.generateKey()
    }
}
