package com.playrx.live.audio

import java.io.File
import java.nio.file.Files
import java.nio.file.StandardCopyOption

/** Publish a complete file from a temporary sibling on the same filesystem. */
internal inline fun writeAtomically(file: File, write: (File) -> Unit): Boolean {
    return try {
        val temp = File.createTempFile(".playrx-", ".tmp", file.absoluteFile.parentFile)
        try {
            write(temp)
            Files.move(temp.toPath(), file.toPath(), StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING)
            true
        } finally {
            temp.delete()
        }
    } catch (_: Exception) {
        false
    }
}
