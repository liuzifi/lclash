package com.lclash.app.data

import android.content.Context
import com.lclash.app.BuildConfig
import com.lclash.service.GlobalState
import java.io.File
import java.util.zip.ZipInputStream

/** Extracts the bundled Zashboard archive once per app version for mihomo's external-ui. */
object WebUiAssets {
    private const val ASSET = "data/zash.zip"

    fun directory(context: Context): File = File(context.filesDir, "ui")

    fun existingDirectory(context: Context): File? =
        directory(context).takeIf { File(it, "index.html").isFile }

    @Synchronized
    fun ensureExtracted(context: Context): String {
        val target = directory(context)
        val marker = File(target, ".ui_version")
        val version = BuildConfig.VERSION_NAME
        if (File(target, "index.html").isFile && marker.isFile && marker.readText().trim() == version) {
            return target.absolutePath
        }
        val temp = File(context.cacheDir, "ui_extract")
        if (temp.exists()) temp.deleteRecursively()
        temp.mkdirs()
        context.assets.open(ASSET).use { input ->
            ZipInputStream(input.buffered()).use { zip ->
                while (true) {
                    val entry = zip.nextEntry ?: break
                    val name = entry.name.replace('\\', '/').trimStart('/')
                    if (name.isNotEmpty()) {
                        val output = File(temp, name)
                        val canonical = output.canonicalFile
                        require(canonical.path.startsWith(temp.canonicalPath + File.separator)) {
                            "Unsafe web UI archive entry"
                        }
                        if (entry.isDirectory) {
                            canonical.mkdirs()
                        } else {
                            canonical.parentFile?.mkdirs()
                            canonical.outputStream().buffered().use { file -> zip.copyTo(file) }
                        }
                    }
                    zip.closeEntry()
                }
            }
        }
        val root = run {
            val children = temp.listFiles().orEmpty().filter { it.name != "__MACOSX" }
            if (children.size == 1 && children[0].isDirectory) children[0] else temp
        }
        require(File(root, "index.html").isFile) { "Web UI archive does not contain index.html" }
        if (target.exists()) target.deleteRecursively()
        if (!root.renameTo(target)) {
            root.copyRecursively(target, overwrite = true)
        }
        temp.deleteRecursively()
        marker.writeText(version)
        GlobalState.log("Web UI assets extracted: $version")
        return target.absolutePath
    }
}
