package com.lclash.app.ui.screens

import android.content.Context
import android.util.AtomicFile
import java.io.File
import java.security.MessageDigest
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** Never restore over a newer subscription or include drafts in device backups. */
internal class ProfileDraft(context: Context, id: Long) {
    private val file = AtomicFile(File(context.noBackupFilesDir, "profile-$id.draft"))
    private var fingerprint = byteArrayOf()

    suspend fun load(base: String): String? = withContext(Dispatchers.IO) {
        fingerprint = MessageDigest.getInstance("SHA-256").digest(base.toByteArray())
        synchronized(file) {
            if (!file.baseFile.exists()) return@synchronized null
            val data = file.readFully()
            if (data.size < fingerprint.size || !data.copyOf(fingerprint.size).contentEquals(fingerprint)) {
                file.delete()
                null
            } else data.decodeToString(fingerprint.size).takeUnless { it == base }
        }
    }

    suspend fun write(text: String?) = withContext(Dispatchers.IO) {
        synchronized(file) {
            if (text == null) file.delete() else {
                val out = file.startWrite()
                try {
                    out.write(fingerprint)
                    out.write(text.toByteArray())
                    file.finishWrite(out)
                } catch (e: Exception) {
                    file.failWrite(out)
                    throw e
                }
            }
        }
    }
}
