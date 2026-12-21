package dev.thebox.core

import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.DataInputStream
import java.io.DataOutputStream
import java.util.zip.CRC32
import java.util.zip.DeflaterOutputStream
import java.util.zip.InflaterInputStream

/** Versioned, checksummed scene format. No Java object serialization is used. */
object FsboxCodec {
    private const val VERSION = 1
    private val MAGIC = byteArrayOf(0x46, 0x53, 0x42, 0x58) // FSBX

    fun encode(state: MaterialState): ByteArray {
        val payloadBytes = ByteArrayOutputStream()
        DataOutputStream(DeflaterOutputStream(payloadBytes)).use { out ->
            for (i in 0 until state.size) {
                out.writeInt(state.materialIds[i])
                out.writeFloat(state.temperatures[i])
                out.writeInt(state.ages[i])
            }
        }
        val payload = payloadBytes.toByteArray()
        val crc = CRC32().apply { update(payload) }.value
        val result = ByteArrayOutputStream()
        DataOutputStream(result).use { out ->
            out.write(MAGIC)
            out.writeInt(VERSION)
            out.writeInt(state.width)
            out.writeInt(state.height)
            out.writeInt(state.size)
            out.writeInt(payload.size)
            out.writeLong(crc)
            out.write(payload)
        }
        return result.toByteArray()
    }

    fun decode(bytes: ByteArray, maxCells: Int = 200_000): MaterialState {
        DataInputStream(ByteArrayInputStream(bytes)).use { input ->
            val magic = ByteArray(4); input.readFully(magic)
            require(magic.contentEquals(MAGIC)) { "Not an FSBX file" }
            val version = input.readInt()
            require(version == VERSION) { "Unsupported FSBX version: $version" }
            val width = input.readInt()
            val height = input.readInt()
            val count = input.readInt()
            val payloadSize = input.readInt()
            val expectedCrc = input.readLong()
            require(width > 0 && height > 0 && width.toLong() * height == count.toLong())
            require(count in 1..maxCells) { "Scene exceeds cell limit" }
            require(payloadSize in 1..(bytes.size - 32))
            val payload = ByteArray(payloadSize); input.readFully(payload)
            require(input.available() == 0) { "Trailing data" }
            require(CRC32().apply { update(payload) }.value == expectedCrc) { "Checksum mismatch" }
            val state = MaterialState(width, height, maxCells)
            DataInputStream(InflaterInputStream(ByteArrayInputStream(payload))).use { data ->
                for (i in 0 until count) {
                    val id = data.readInt()
                    val temperature = data.readFloat()
                    val age = data.readInt()
                    require(id >= 0 && temperature.isFinite() && age >= 0) { "Invalid cell data" }
                    state.materialIds[i] = id
                    state.temperatures[i] = temperature
                    state.ages[i] = age
                }
                require(data.read() == -1) { "Unexpected payload data" }
            }
            state.rebuildActiveChunks()
            return state
        }
    }
}
