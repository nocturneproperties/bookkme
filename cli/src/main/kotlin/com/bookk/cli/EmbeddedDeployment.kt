package com.bookk.cli

import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.attribute.PosixFilePermissions
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import kotlin.io.path.createDirectories
import kotlin.io.path.createParentDirectories
import kotlin.io.path.deleteRecursively
import kotlin.io.path.outputStream

internal class EmbeddedDeployment {

    fun <T> unpacked(run: (Path) -> T): T {
        val folder = Files.createTempDirectory("bookkme-", OPERATOR_ONLY)
        try {
            unpackTo(folder)
            return run(folder)
        } finally {
            folder.deleteRecursively()
        }
    }

    private fun unpackTo(folder: Path) {
        val archive = requireNotNull(javaClass.getResourceAsStream(ARCHIVE)) { "$ARCHIVE is not embedded" }
        ZipInputStream(archive).use { zip ->
            generateSequence(zip::getNextEntry).forEach { zip.write(it, folder) }
        }
    }

    private fun ZipInputStream.write(entry: ZipEntry, folder: Path) {
        val target = folder.resolve(entry.name).normalize()
        require(target.startsWith(folder)) { "${entry.name} is outside the deployment folder" }

        if (entry.isDirectory) {
            target.createDirectories()
        } else {
            target.createParentDirectories()
            target.outputStream().use(::copyTo)
        }
    }

    private companion object {
        const val ARCHIVE = "/deployment.zip"
        val OPERATOR_ONLY = PosixFilePermissions.asFileAttribute(PosixFilePermissions.fromString("rwx------"))
    }
}
