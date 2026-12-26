package com.example.dailyrecorder.data

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.fail
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.util.zip.ZipInputStream

/**
 * The release edition has no route UI and never parses `.route` files, but an
 * imported archive must keep the route content untouched and export it again
 * byte-for-byte.
 */
class BackupRoutePreservationTest {

    @get:Rule
    val temporaryFolder = TemporaryFolder()

    @Test
    fun routeFilesSurviveImportAndReExportByteForByte() {
        val source = temporaryFolder.newFolder("source")
        val routeBytes = (
            "2026-10-24-1761312345678\n" +
                "2026-10-24-1761312345679\n"
            ).toByteArray(Charsets.UTF_8)
        val tagsBytes = "route:2026-10-24\n".toByteArray(Charsets.UTF_8)

        write(source, ROUTE_PATH, routeBytes)
        write(
            source,
            "checkins/2026-10/2026-10-24-1761312345678.txt",
            "check-in body".toByteArray(Charsets.UTF_8)
        )
        write(
            source,
            "diaries/2026-10/2026-10-24.txt",
            "diary body".toByteArray(Charsets.UTF_8)
        )
        write(source, TAGS_PATH, tagsBytes)

        val firstExport = ByteArrayOutputStream()
        assertEquals(true, BackupManager.export(source, firstExport))
        assertArrayEquals(routeBytes, zipEntry(firstExport.toByteArray(), ROUTE_PATH))

        // Import into a clean install, exactly like a restored archive.
        val imported = temporaryFolder.newFolder("imported")
        val cache = temporaryFolder.newFolder("cache")
        assertEquals(
            BackupManager.ImportResult.SUCCESS,
            BackupManager.importBackup(
                imported,
                cache,
                ByteArrayInputStream(firstExport.toByteArray())
            )
        )
        assertArrayEquals(routeBytes, File(imported, ROUTE_PATH).readBytes())
        assertArrayEquals(tagsBytes, File(imported, TAGS_PATH).readBytes())

        // Exporting the imported data again must reproduce the same content.
        val secondExport = ByteArrayOutputStream()
        assertEquals(true, BackupManager.export(imported, secondExport))
        assertArrayEquals(routeBytes, zipEntry(secondExport.toByteArray(), ROUTE_PATH))
        assertArrayEquals(tagsBytes, zipEntry(secondExport.toByteArray(), TAGS_PATH))
    }

    private fun write(base: File, path: String, bytes: ByteArray) {
        val file = File(base, path)
        file.parentFile?.mkdirs()
        file.writeBytes(bytes)
    }

    private fun zipEntry(zipBytes: ByteArray, path: String): ByteArray {
        ZipInputStream(ByteArrayInputStream(zipBytes)).use { zip ->
            while (true) {
                val entry = zip.nextEntry ?: break
                if (entry.name == path) {
                    return zip.readBytes()
                }
                zip.closeEntry()
            }
        }
        fail("Missing zip entry: $path")
        error("unreachable")
    }

    private companion object {
        const val ROUTE_PATH = "checkins/2026-10/2026-10-24.route"
        const val TAGS_PATH = "diaries/2026-10/2026-10-24.tags"
    }
}
