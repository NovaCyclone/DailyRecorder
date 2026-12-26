package com.example.dailyrecorder.data

import android.content.Context
import android.os.Build
import android.util.Log
import com.android.apksig.ApkSigner
import java.io.BufferedOutputStream
import java.io.ByteArrayInputStream
import java.io.File
import java.io.FileOutputStream
import java.io.FilterOutputStream
import java.io.OutputStream
import java.security.KeyFactory
import java.security.PrivateKey
import java.security.cert.CertificateFactory
import java.security.cert.X509Certificate
import java.security.spec.PKCS8EncodedKeySpec
import java.util.Locale
import java.util.zip.CRC32
import java.util.zip.ZipEntry
import java.util.zip.ZipFile
import java.util.zip.ZipOutputStream

/**
 * Builds the "preset" APK from the installed app.
 *
 * The export copies the running APK, adds the current `documents/fortune` files
 * as `assets/preset/...`, and signs the result with the RSA key bundled as
 * `assets/preset-key.der` (PKCS#8) and `assets/preset-cert.der` (X.509), so the
 * result can be installed on another phone. A debug install's
 * `android:testOnly` flag is cleared in the copied manifest, otherwise normal
 * package installers refuse the file with INSTALL_FAILED_TEST_ONLY.
 *
 * A preset install keeps every feature but reads the baked-in fortunes instead
 * of letting the user edit them (see [PresetFortunes] and SettingsActivity).
 *
 * Only called from 自定义抽签, so the APK always carries the editor's own
 * prompts and draw rules. No diary, accounting, schedule or check-in data is
 * part of it: the source APK contains code and resources only.
 */
object ApkPresetExporter {

    private const val KEY_ASSET = "preset-key.der"
    private const val CERTIFICATE_ASSET = "preset-cert.der"
    private const val KEY_ALIAS = "preset"
    private const val TAG = "ApkPresetExporter"

    private const val PRESET_MARKER_ENTRY = "assets/preset/mode"
    private const val PRESET_FORTUNES_ENTRY = "assets/preset/fortunes"
    private const val MANIFEST_ENTRY = "AndroidManifest.xml"

    /** Uncompressed native libraries have to stay page aligned. */
    private const val PAGE_ALIGNMENT = 4096

    /** apksig uses java.util.Base64, which exists from Android 8.0 on. */
    val isSupported: Boolean
        get() = Build.VERSION.SDK_INT >= Build.VERSION_CODES.O

    fun suggestedFileName(): String = "DailyRecorderPresent.apk"

    /** Writes the signed preset APK to [output]. */
    fun export(context: Context, output: OutputStream): Boolean = runCatching {
        if (!isSupported) return false

        val source = File(
            context.packageManager.getApplicationInfo(context.packageName, 0).sourceDir
        )
        if (!source.isFile) return false

        val fortunes = readFortuneFiles(context)
        if (fortunes.isEmpty()) return false

        val work = File(context.cacheDir, "preset-export-${System.currentTimeMillis()}")
        if (!work.mkdirs()) return false
        try {
            // The marker carries a per-export signature so a newly installed
            // preset refreshes the fortunes, while reinstalling the same APK
            // does not overwrite data the user restored from a backup.
            val signature = "preset-${System.currentTimeMillis()}"
            val unsigned = File(work, "unsigned.apk")
            if (!repack(source, unsigned, fortunes, signature)) return false
            val signed = File(work, "signed.apk")
            if (!sign(context, unsigned, signed)) return false
            signed.inputStream().use { input -> input.copyTo(output) }
            true
        } finally {
            work.deleteRecursively()
        }
    }.onFailure { error -> Log.e(TAG, "Preset export failed", error) }.getOrDefault(false)

    // ---------------------------------------------------------------------
    // Preset content
    // ---------------------------------------------------------------------

    private fun readFortuneFiles(context: Context): Map<String, ByteArray> {
        val store = FortuneStore.from(context)
        store.ensureMain()
        val directory = File(AppDocuments.directory(context), FortuneStore.FOLDER_NAME)
        if (!directory.isDirectory) return emptyMap()
        return directory.listFiles()
            ?.asSequence()
            ?.filter { file -> file.isFile && store.isSafeFileName(file.name) }
            ?.associate { file -> file.name to file.readBytes() }
            ?: emptyMap()
    }

    // ---------------------------------------------------------------------
    // Repack (copy every entry, keep it aligned, add the preset assets)
    // ---------------------------------------------------------------------

    private fun repack(
        source: File,
        target: File,
        fortunes: Map<String, ByteArray>,
        signature: String
    ): Boolean = runCatching {
        ZipFile(source).use { zip ->
            CountingOutputStream(BufferedOutputStream(FileOutputStream(target))).use { raw ->
                ZipOutputStream(raw).use { out ->
                    zip.entries().asSequence()
                        .filter { entry -> !entry.isDirectory }
                        .filter { entry -> !isOldSignature(entry.name) }
                        .filter { entry ->
                            entry.name != PRESET_MARKER_ENTRY &&
                                !entry.name.startsWith("$PRESET_FORTUNES_ENTRY/")
                        }
                        .forEach { entry ->
                            if (entry.name == MANIFEST_ENTRY) {
                                copyManifest(zip, entry, out)
                            } else {
                                copyEntry(zip, entry, out, raw)
                            }
                        }

                    writeEntry(
                        out,
                        PRESET_MARKER_ENTRY,
                        signature.toByteArray(Charsets.UTF_8)
                    )
                    fortunes.forEach { (name, data) ->
                        writeEntry(out, "$PRESET_FORTUNES_ENTRY/$name", data)
                    }
                }
            }
        }
        true
    }.onFailure { error -> Log.e(TAG, "Repack failed", error) }.getOrDefault(false)

    private fun copyEntry(
        zip: ZipFile,
        entry: ZipEntry,
        out: ZipOutputStream,
        raw: CountingOutputStream
    ) {
        val stored = entry.method == ZipEntry.STORED
        val alignment = when {
            !stored -> 0
            entry.name.endsWith(".so") -> PAGE_ALIGNMENT
            else -> 4
        }
        val copy = ZipEntry(entry.name)
        if (entry.time > 0L) copy.time = entry.time
        if (stored) {
            copy.method = ZipEntry.STORED
            copy.size = entry.size
            copy.compressedSize = entry.size
            copy.crc = entry.crc
        } else {
            copy.method = ZipEntry.DEFLATED
        }
        if (alignment > 0) {
            copy.extra = alignmentExtra(raw.written, entry.name, alignment)
        }

        if (stored && (entry.size < 0L || entry.crc < 0L)) {
            // The central directory did not carry size/CRC; buffer this entry so
            // the stored header can still be written correctly.
            val data = zip.getInputStream(entry).use { input -> input.readBytes() }
            copy.size = data.size.toLong()
            copy.compressedSize = data.size.toLong()
            copy.crc = crc32(data)
            if (alignment > 0) {
                copy.extra = alignmentExtra(raw.written, entry.name, alignment)
            }
            out.putNextEntry(copy)
            out.write(data)
            out.closeEntry()
            return
        }

        out.putNextEntry(copy)
        zip.getInputStream(entry).use { input -> input.copyTo(out) }
        out.closeEntry()
    }

    /**
     * Rewrites the manifest with `android:testOnly` cleared.
     *
     * An APK installed by Android Studio's debug deploy can carry that flag; the
     * copy would then be rejected by normal package installers (the preset must
     * install on another phone without `adb install -t`).
     */
    private fun copyManifest(zip: ZipFile, entry: ZipEntry, out: ZipOutputStream) {
        val manifest = zip.getInputStream(entry).use { input -> input.readBytes() }
        PresetManifest.clearTestOnly(manifest)
        val copy = ZipEntry(entry.name)
        if (entry.time > 0L) copy.time = entry.time
        copy.method = ZipEntry.DEFLATED
        out.putNextEntry(copy)
        out.write(manifest)
        out.closeEntry()
    }

    private fun writeEntry(out: ZipOutputStream, name: String, data: ByteArray) {
        val entry = ZipEntry(name)
        entry.time = System.currentTimeMillis()
        out.putNextEntry(entry)
        out.write(data)
        out.closeEntry()
    }

    /** Old v1 signature files must not survive the repack. */
    private fun isOldSignature(name: String): Boolean {
        if (!name.startsWith("META-INF/")) return false
        val file = name.removePrefix("META-INF/")
        if (file.contains('/')) return false
        val upper = file.uppercase(Locale.US)
        return upper == "MANIFEST.MF" ||
            upper.endsWith(".SF") ||
            upper.endsWith(".RSA") ||
            upper.endsWith(".DSA") ||
            upper.endsWith(".EC")
    }

    private fun crc32(data: ByteArray): Long = CRC32().apply { update(data) }.value

    /**
     * Padding extra field that makes the local file data start on [alignment].
     * The ZIP extra field is `[header 4][alignment 2][padding]`, which is how
     * Android's zipalign records the alignment as well.
     */
    private fun alignmentExtra(offset: Long, name: String, alignment: Int): ByteArray {
        val nameLength = name.toByteArray(Charsets.UTF_8).size
        val base = offset + 30 + nameLength + 6
        val padding = ((alignment - (base % alignment)) % alignment).toInt()
        val payloadSize = 2 + padding
        val extra = ByteArray(4 + payloadSize)
        extra[0] = 0x35
        extra[1] = 0xD9.toByte()
        extra[2] = (payloadSize and 0xFF).toByte()
        extra[3] = ((payloadSize ushr 8) and 0xFF).toByte()
        extra[4] = (alignment and 0xFF).toByte()
        extra[5] = ((alignment ushr 8) and 0xFF).toByte()
        return extra
    }

    // ---------------------------------------------------------------------
    // Signing
    // ---------------------------------------------------------------------

    private fun sign(context: Context, input: File, output: File): Boolean = runCatching {
        // The keystore is bundled as raw PKCS#8 / X.509 instead of a PKCS#12
        // file: Android's BouncyCastle cannot read the MAC algorithms current
        // JDK keytool writes into .p12 files.
        val keyBytes = context.assets.open(KEY_ASSET).use { stream -> stream.readBytes() }
        val key = KeyFactory.getInstance("RSA")
            .generatePrivate(PKCS8EncodedKeySpec(keyBytes)) as PrivateKey

        val certificateBytes = context.assets.open(CERTIFICATE_ASSET)
            .use { stream -> stream.readBytes() }
        val certificate = CertificateFactory.getInstance("X.509")
            .generateCertificate(ByteArrayInputStream(certificateBytes)) as X509Certificate

        val signer = ApkSigner.SignerConfig.Builder(
            KEY_ALIAS,
            key,
            listOf(certificate)
        ).build()
        ApkSigner.Builder(listOf(signer))
            .setInputApk(input)
            .setOutputApk(output)
            .setMinSdkVersion(24)
            .setV1SigningEnabled(false)
            .setV2SigningEnabled(true)
            .setV3SigningEnabled(true)
            .build()
            .sign()
        true
    }.onFailure { error -> Log.e(TAG, "Signing failed", error) }.getOrDefault(false)

    /** Counts the bytes written so a local header offset is known up front. */
    private class CountingOutputStream(out: OutputStream) : FilterOutputStream(out) {
        var written: Long = 0L
            private set

        override fun write(b: Int) {
            out.write(b)
            written++
        }

        override fun write(b: ByteArray, off: Int, len: Int) {
            out.write(b, off, len)
            written += len
        }
    }
}
