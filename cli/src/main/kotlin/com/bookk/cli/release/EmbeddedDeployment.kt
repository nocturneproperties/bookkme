package com.bookk.cli.release

import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.attribute.PosixFilePermissions
import java.util.zip.ZipInputStream
import kotlin.io.path.createParentDirectories
import kotlin.io.path.deleteRecursively
import kotlin.io.path.outputStream
import kotlin.io.path.setPosixFilePermissions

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
            generateSequence(zip::getNextEntry).forEach { zip.writeFile(it.name, folder) }
        }
    }

    private fun ZipInputStream.writeFile(entry: String, folder: Path) {
        val (mode, path) = entry.split("/", limit = 2)
        val file = folder.resolve(path)

        file.createParentDirectories()
        file.outputStream().use(::copyTo)
        file.setPosixFilePermissions(PERMISSIONS.getValue(mode))
    }

    private companion object {
        const val ARCHIVE = "/deployment.zip"
        val OPERATOR_ONLY = PosixFilePermissions.asFileAttribute(PosixFilePermissions.fromString("rwx------"))
        val PERMISSIONS = mapOf(
            "644" to PosixFilePermissions.fromString("rw-r--r--"),
            "755" to PosixFilePermissions.fromString("rwxr-xr-x"),
        )
    }
}
