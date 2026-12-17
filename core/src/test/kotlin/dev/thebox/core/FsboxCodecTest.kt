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
    @Test fun smallerSceneIsCenteredWithoutChangingPixelData() {
        val source = MaterialState(2, 2)
        source.set(0, 0, 11, 31f)
        source.set(1, 0, 12, 32f)
        source.set(0, 1, 13, 33f)
        source.set(1, 1, 14, 34f)
        val target = MaterialState(6, 6)
        target.set(0, 0, 99)
        target.copyFromCentered(source)
        assertEquals(6, target.width)
        assertEquals(6, target.height)
        assertEquals(11, target.materialAt(2, 2))
        assertEquals(12, target.materialAt(3, 2))
        assertEquals(13, target.materialAt(2, 3))
        assertEquals(14, target.materialAt(3, 3))
        assertEquals(31f, target.temperatures[target.index(2, 2)])
        assertEquals(0, target.materialAt(0, 0))
    }

    @Test fun rejectsSceneLargerThanTarget() {
        val target = MaterialState(2, 2)
        val source = MaterialState(3, 2)
        assertFailsWith<IllegalArgumentException> { target.copyFromCentered(source) }
    }

}
