package dev.thebox.core

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith

class FsboxCodecTest {
    @Test fun roundTripPreservesSceneState() {
        val original = MaterialState(3, 2)
        original.set(1, 1, 121, 438f)
        original.ages[4] = 7
        val restored = FsboxCodec.decode(FsboxCodec.encode(original))
        assertEquals(original.width, restored.width)
        assertEquals(original.materialIds.toList(), restored.materialIds.toList())
        assertEquals(original.temperatures.toList(), restored.temperatures.toList())
        assertEquals(original.ages.toList(), restored.ages.toList())
    }

    @Test fun rejectsWrongMagic() {
        assertFailsWith<IllegalArgumentException> { FsboxCodec.decode(byteArrayOf(1, 2, 3, 4)) }
    }

    @Test fun rejectsCorruptedPayload() {
        val bytes = FsboxCodec.encode(MaterialState(2, 2))
        bytes[bytes.lastIndex] = (bytes.last().toInt() xor 0x7f).toByte()
        assertFailsWith<IllegalArgumentException> { FsboxCodec.decode(bytes) }
    }
}
