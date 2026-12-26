package com.bookk.build_src.task

import org.gradle.api.DefaultTask
import org.gradle.api.file.DirectoryProperty
import org.gradle.api.file.RegularFileProperty
import org.gradle.api.provider.ListProperty
import org.gradle.api.tasks.Input
import org.gradle.api.tasks.InputFiles
import org.gradle.api.tasks.Internal
import org.gradle.api.tasks.OutputFile
import org.gradle.api.tasks.PathSensitive
import org.gradle.api.tasks.PathSensitivity
import org.gradle.api.tasks.TaskAction
import org.gradle.work.DisableCachingByDefault
import java.io.File
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

@DisableCachingByDefault(because = "Packing the files is faster than fetching the archive from a cache")
abstract class EmbedFiles : DefaultTask() {

    @get:Internal
    abstract val folder: DirectoryProperty

    @get:Input
    abstract val paths: ListProperty<String>

    @get:OutputFile
    abstract val archive: RegularFileProperty

    @InputFiles
    @PathSensitive(PathSensitivity.RELATIVE)
    fun getFiles(): List<File> {
        return paths.get().map(::fileAt).filter(File::isFile)
    }

    @Input
    fun getExecutables(): List<String> {
        return paths.get().filter { fileAt(it).canExecute() }
    }

    @TaskAction
    fun embed() {
        ZipOutputStream(archive.get().asFile.outputStream()).use { zip ->
            paths.get()
                .filter { fileAt(it).isFile }
                .sorted()
                .forEach { zip.add(it) }
        }
    }

    private fun ZipOutputStream.add(path: String) {
        val mode = if (fileAt(path).canExecute()) "755" else "644"
        putNextEntry(ZipEntry("$mode/$path").apply { time = 0 })
        fileAt(path).inputStream().use { it.copyTo(this) }
        closeEntry()
    }

    private fun fileAt(path: String): File {
        return folder.get().file(path).asFile
    }
}
