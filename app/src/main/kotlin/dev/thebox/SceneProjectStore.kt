package dev.thebox

import android.content.Context
import dev.thebox.core.FsboxCodec
import dev.thebox.core.MaterialState
import java.io.File
import java.nio.file.Files
import java.nio.file.StandardCopyOption

object SceneProjectStore {
    private fun folder(context: Context): File =
        File(context.filesDir, "projects").apply { mkdirs() }

    fun list(context: Context): List<File> =
        folder(context).listFiles { file -> file.isFile && file.extension == "fsbox" }
            ?.sortedByDescending { it.lastModified() } ?: emptyList()

    fun save(context: Context, name: String, state: MaterialState): File {
        val safeName = name.trim()
            .replace(Regex("[^\\p{L}\\p{N}_ -]"), "")
            .replace(Regex("\\s+"), "_")
            .take(48)
        require(safeName.isNotBlank()) { "Введите название проекта" }
        val target = File(folder(context), "$safeName.fsbox")
        val bytes = FsboxCodec.encode(state)
        val temporary = File(target.parentFile, "$safeName.tmp")
        temporary.writeBytes(bytes)
        Files.move(temporary.toPath(), target.toPath(), StandardCopyOption.REPLACE_EXISTING)
        return target
    }

    fun load(file: File): MaterialState =
        FsboxCodec.decode(file.readBytes(), 500_000)

    fun delete(file: File): Boolean = file.delete()
}
