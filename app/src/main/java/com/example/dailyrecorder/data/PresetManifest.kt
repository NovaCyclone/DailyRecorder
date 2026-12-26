package com.example.dailyrecorder.data

import java.nio.ByteBuffer
import java.nio.ByteOrder

/**
 * Minimal reader/patcher for the compiled `AndroidManifest.xml` of an APK.
 *
 * A debug install deployed by Android Studio is marked `android:testOnly`.
 * Copying that APK keeps the flag, and the normal package installer then rejects
 * it with `INSTALL_FAILED_TEST_ONLY`. Clearing the flag keeps every other
 * manifest byte (permissions, activities, providers) untouched.
 */
internal object PresetManifest {

    private const val CHUNK_RESOURCE_MAP = 0x0180
    private const val CHUNK_START_TAG = 0x0102

    /** `android:testOnly` attribute id. */
    private const val ATTR_TEST_ONLY = 0x01010272

    private const val NODE_HEADER_SIZE = 16
    private const val ATTRIBUTE_SIZE = 20
    private const val ATTRIBUTE_NAME_OFFSET = 4
    private const val ATTRIBUTE_DATA_OFFSET = 16

    /**
     * Clears `android:testOnly` in place.
     *
     * @return true when the flag was set and has just been cleared; false for an
     * already installable manifest or one that could not be parsed.
     */
    fun clearTestOnly(manifest: ByteArray): Boolean {
        if (manifest.size < 8) return false
        val buffer = ByteBuffer.wrap(manifest).order(ByteOrder.LITTLE_ENDIAN)
        var resourceMap: IntArray? = null
        var changed = false
        var offset = buffer.getShort(2).toInt() and 0xFFFF
        while (offset >= 0 && offset + 8 <= manifest.size) {
            val type = buffer.getShort(offset).toInt() and 0xFFFF
            val headerSize = buffer.getShort(offset + 2).toInt() and 0xFFFF
            val size = buffer.getInt(offset + 4)
            if (size <= 0 || offset + size > manifest.size) break
            when (type) {
                CHUNK_RESOURCE_MAP -> {
                    val count = (size - headerSize) / 4
                    if (count > 0) {
                        resourceMap = IntArray(count) { index ->
                            buffer.getInt(offset + headerSize + index * 4)
                        }
                    }
                }
                CHUNK_START_TAG -> {
                    if (patchAttributes(buffer, offset, resourceMap)) changed = true
                }
            }
            offset += size
        }
        return changed
    }

    private fun patchAttributes(
        buffer: ByteBuffer,
        chunkOffset: Int,
        resourceMap: IntArray?
    ): Boolean {
        if (resourceMap == null || resourceMap.isEmpty()) return false
        val extension = chunkOffset + NODE_HEADER_SIZE
        val attributeStart = buffer.getShort(extension + 8).toInt() and 0xFFFF
        val attributeSize = buffer.getShort(extension + 10).toInt() and 0xFFFF
        val attributeCount = buffer.getShort(extension + 12).toInt() and 0xFFFF
        if (attributeSize < ATTRIBUTE_SIZE || attributeCount <= 0) return false
        val base = extension + attributeStart
        var changed = false
        for (index in 0 until attributeCount) {
            val attribute = base + index * attributeSize
            if (attribute + ATTRIBUTE_SIZE > buffer.capacity()) break
            val nameIndex = buffer.getInt(attribute + ATTRIBUTE_NAME_OFFSET)
            val resourceId = if (nameIndex in resourceMap.indices) resourceMap[nameIndex] else 0
            if (resourceId != ATTR_TEST_ONLY) continue
            val dataOffset = attribute + ATTRIBUTE_DATA_OFFSET
            if (buffer.getInt(dataOffset) != 0) {
                buffer.putInt(dataOffset, 0)
                changed = true
            }
        }
        return changed
    }
}
