package com.shortvideocontrol

import com.shortvideocontrol.accessibility.GamepadCommand
import com.shortvideocontrol.config.KeyMappingCacheEntry
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Test

class KeyMappingCacheEntryTest {

    @Test
    fun `cache is reused only while the persisted value is unchanged`() {
        val mappings = mapOf(96 to GamepadCommand.CONFIRM)
        val cache = KeyMappingCacheEntry("v1", mappings)

        assertSame(mappings, cache.mappingsFor("v1"))
        assertNull(cache.mappingsFor("v2"))
        assertNull(cache.mappingsFor(null))
    }
}
