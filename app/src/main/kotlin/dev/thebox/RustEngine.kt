package dev.thebox

/** Native simulation boundary. Every handle is destroyed by its owner exactly once. */
internal object RustEngine {
    init { System.loadLibrary("thebox_engine") }

    external fun nativeCreateWorld(width: Int, height: Int): Long
    external fun nativeDestroyWorld(handle: Long)
    external fun nativeSetCell(handle: Long, x: Int, y: Int, materialId: Int, temperature: Float): Int
    external fun nativeStep(handle: Long): Long
    external fun nativeSnapshotIds(handle: Long): IntArray?
    external fun nativeSnapshotTemperatures(handle: Long): FloatArray?
    external fun nativeSnapshotRgba(handle: Long): IntArray?
    external fun nativeSnapshotAges(handle: Long): IntArray?
    external fun nativeReplaceState(handle: Long, ids: IntArray, temperatures: FloatArray, ages: IntArray): Int
}
