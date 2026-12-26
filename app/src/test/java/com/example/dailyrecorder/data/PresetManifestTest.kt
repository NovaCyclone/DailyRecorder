package com.example.dailyrecorder.data

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Pins the manifest patch that makes an exported preset installable: a debug
 * install is marked `android:testOnly`, and installers reject a copied APK
 * carrying that flag (`INSTALL_FAILED_TEST_ONLY`).
 */
class PresetManifestTest {

    /** AndroidManifest.xml taken from a real export of a test-only install. */
    private fun manifest(): ByteArray =
        checkNotNull(javaClass.classLoader?.getResourceAsStream("test_only_manifest.bin"))
            .use { stream -> stream.readBytes() }

    @Test
    fun `testOnly is cleared once and stays cleared`() {
        val manifest = manifest()

        assertTrue(PresetManifest.clearTestOnly(manifest))
        assertFalse(PresetManifest.clearTestOnly(manifest))
    }

    @Test
    fun `an unrelated buffer is left alone`() {
        assertFalse(PresetManifest.clearTestOnly(ByteArray(32)))
    }
}
