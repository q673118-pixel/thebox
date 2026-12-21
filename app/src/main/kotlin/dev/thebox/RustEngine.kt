package dev.thebox

/**
 * JNI boundary for the native TheBox engine.
 *
 * The API is deliberately small: Kotlin owns Android/UI lifecycle while Rust
 * owns world memory. Callers must serialize operations on each handle and
 * destroy every successfully created handle exactly once.
 */
internal object RustEngine {
    init {
        System.loadLibrary("thebox_engine")
    }

    external fun nativeCreateWorld(width: Int, height: Int): Long
    external fun nativeDestroyWorld(handle: Long)
    external fun nativeSetCell(
        handle: Long,
        x: Int,
        y: Int,
        materialId: Int,
        temperature: Float
    ): Int
    external fun nativeStep(handle: Long): Long
    external fun nativeSnapshotIds(handle: Long): IntArray?
}
