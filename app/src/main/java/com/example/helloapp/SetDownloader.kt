package com.example.helloapp

import android.content.Context
import org.json.JSONObject
import java.io.BufferedInputStream
import java.io.File
import java.io.FileOutputStream
import java.net.HttpURLConnection
import java.net.URL
import java.util.zip.ZipInputStream

data class RemoteSetEntry(
    val code: String,
    val name: String,
    val version: Int,
    val zipUrl: String
)

data class CardManifestItem(
    val id: String,
    val name: String,
    val collectorNumber: String,
    val relativeImagePath: String,
    val colors: List<String>,
    val mv: Int,
    val types: List<String>
)

data class SetManifest(
    val setCode: String,
    val count: Int,
    val cards: List<CardManifestItem>
)

class SetDownloader(private val context: Context) {

    fun setsRootDir(): File = File(context.filesDir, "sets").apply { mkdirs() }

    fun setDir(setCode: String): File = File(setsRootDir(), setCode.uppercase())

    fun isSetInstalled(setCode: String): Boolean =
        File(setDir(setCode), "manifest.json").exists()

    fun fetchIndex(indexUrl: String): List<RemoteSetEntry> {
        val rawJson = downloadText(indexUrl)
        val root = JSONObject(rawJson)
        val setsArray = root.optJSONArray("sets") ?: return emptyList()

        val result = mutableListOf<RemoteSetEntry>()
        for (i in 0 until setsArray.length()) {
            val obj = setsArray.optJSONObject(i) ?: continue
            val code = obj.optString("code", "").trim().uppercase()
            val zipUrl = obj.optString("zip_url", "").trim()
            if (code.isNotEmpty() && zipUrl.isNotEmpty()) {
                result.add(
                    RemoteSetEntry(
                        code = code,
                        name = obj.optString("name", "$code Set"),
                        version = obj.optInt("version", 1),
                        zipUrl = zipUrl
                    )
                )
            }
        }
        return result
    }

    fun downloadAndInstallSet(
        entry: RemoteSetEntry,
        onProgress: ((current: Int, total: Int, status: String) -> Unit)? = null
    ): File {
        val tempZip = File(context.cacheDir, "${entry.code}-set.zip")
        val targetSetDir = setDir(entry.code)
        val stagingDir = File(context.cacheDir, "extract_${entry.code}")

        try {
            onProgress?.invoke(0, 1, "Downloading ${entry.code} zip...")
            downloadFile(entry.zipUrl, tempZip) { downloadedBytes, totalBytes ->
                val dlMb = downloadedBytes / (1024.0 * 1024.0)
                if (totalBytes > 0L) {
                    val totalMb = totalBytes / (1024.0 * 1024.0)
                    val progressScaled = ((downloadedBytes * 1000L) / totalBytes).toInt().coerceIn(0, 1000)
                    onProgress?.invoke(
                        progressScaled,
                        1000,
                        String.format("Downloading %s zip: %.1f / %.1f MB", entry.code, dlMb, totalMb)
                    )
                } else {
                    onProgress?.invoke(
                        1,
                        1,
                        String.format("Downloading %s zip: %.1f MB", entry.code, dlMb)
                    )
                }
            }

            if (stagingDir.exists()) stagingDir.deleteRecursively()
            stagingDir.mkdirs()

            val totalCardFiles = countArchiveCardFiles(tempZip)
            onProgress?.invoke(0, totalCardFiles, "Extracting ${entry.code} cards...")
            unzipSafe(tempZip, stagingDir) { extractedFiles ->
                onProgress?.invoke(
                    extractedFiles.coerceAtMost(totalCardFiles),
                    totalCardFiles,
                    "Extracting ${entry.code} cards..."
                )
            }

            val nestedCodeDir = File(stagingDir, entry.code)
            val sourceDir = if (File(nestedCodeDir, "manifest.json").exists()) {
                nestedCodeDir
            } else {
                stagingDir
            }

            if (!File(sourceDir, "manifest.json").exists()) {
                throw IllegalStateException("Downloaded archive for ${entry.code} is missing manifest.json")
            }

            if (targetSetDir.exists()) targetSetDir.deleteRecursively()
            sourceDir.copyRecursively(targetSetDir, overwrite = true)
            onProgress?.invoke(totalCardFiles, totalCardFiles, "Finalizing ${entry.code}...")
            return targetSetDir
        } finally {
            if (tempZip.exists()) tempZip.delete()
            if (stagingDir.exists()) stagingDir.deleteRecursively()
        }
    }

    fun loadManifest(setCode: String): SetManifest? {
        val manifestFile = File(setDir(setCode), "manifest.json")
        if (!manifestFile.exists()) return null

        val root = JSONObject(manifestFile.readText(Charsets.UTF_8))
        val cardsArray = root.optJSONArray("cards")
        val cards = mutableListOf<CardManifestItem>()

        if (cardsArray != null) {
            for (i in 0 until cardsArray.length()) {
                val c = cardsArray.optJSONObject(i) ?: continue
                val colors = mutableListOf<String>()
                c.optJSONArray("colors")?.let { arr ->
                    for (j in 0 until arr.length()) {
                        colors.add(arr.optString(j))
                    }
                }
                val types = mutableListOf<String>()
                c.optJSONArray("types")?.let { arr ->
                    for (j in 0 until arr.length()) {
                        types.add(arr.optString(j))
                    }
                }
                cards.add(
                    CardManifestItem(
                        id = c.optString("id", ""),
                        name = c.optString("name", ""),
                        collectorNumber = c.optString("collector_number", ""),
                        relativeImagePath = c.optString("file", ""),
                        colors = colors,
                        mv = c.optInt("mv", 0),
                        types = types
                    )
                )
            }
        }

        return SetManifest(
            setCode = root.optString("set_code", setCode.uppercase()),
            count = root.optInt("count", cards.size),
            cards = cards
        )
    }

    private fun downloadText(urlString: String): String {
        val conn = openConnection(urlString)
        try {
            conn.inputStream.bufferedReader(Charsets.UTF_8).use { return it.readText() }
        } finally {
            conn.disconnect()
        }
    }

    private fun downloadFile(
        zipUrl: String,
        destFile: File,
        onBytesProgress: ((downloadedBytes: Long, totalBytes: Long) -> Unit)? = null
    ) {
        val url = URL(zipUrl)
        val conn = (url.openConnection() as HttpURLConnection).apply {
            instanceFollowRedirects = true
            connectTimeout = 15000
            readTimeout = 30000
            setRequestProperty("User-Agent", "HelloApp-Android")
        }
        try {
            conn.connect()
            if (conn.responseCode !in 200..299) {
                throw IllegalStateException("HTTP ${conn.responseCode} downloading $zipUrl")
            }
            val totalBytes = conn.contentLengthLong
            var downloadedBytes = 0L
            var lastReportedBytes = -1L

            conn.inputStream.use { input ->
                FileOutputStream(destFile).use { output ->
                    val buffer = ByteArray(8192)
                    while (true) {
                        val read = input.read(buffer)
                        if (read == -1) break
                        output.write(buffer, 0, read)
                        downloadedBytes += read
                        if (downloadedBytes - lastReportedBytes >= 65536L ||
                            (totalBytes > 0L && downloadedBytes == totalBytes)
                        ) {
                            lastReportedBytes = downloadedBytes
                            onBytesProgress?.invoke(downloadedBytes, totalBytes)
                        }
                    }
                    output.flush()
                }
            }
            onBytesProgress?.invoke(downloadedBytes, totalBytes)
        } finally {
            conn.disconnect()
        }
    }

    private fun openConnection(urlString: String): HttpURLConnection {
        val conn = (URL(urlString).openConnection() as HttpURLConnection).apply {
            requestMethod = "GET"
            connectTimeout = 15_000
            readTimeout = 30_000
            instanceFollowRedirects = true
            setRequestProperty("User-Agent", "HelloApp-Android/1.0")
        }
        val code = conn.responseCode
        if (code !in 200..299) {
            val err = conn.errorStream?.bufferedReader()?.use { it.readText() }.orEmpty()
            conn.disconnect()
            throw IllegalStateException("HTTP $code from $urlString: $err")
        }
        return conn
    }

    private fun unzipSafe(
        zipFile: File,
        destDir: File,
        onFileExtracted: ((Int) -> Unit)? = null
    ) {
        val canonicalDest = destDir.canonicalPath
        var extractedCardCount = 0
        ZipInputStream(BufferedInputStream(zipFile.inputStream())).use { zis ->
            while (true) {
                val entry = zis.nextEntry ?: break
                val outFile = File(destDir, entry.name)
                if (!outFile.canonicalPath.startsWith(canonicalDest + File.separator) &&
                    outFile.canonicalPath != canonicalDest
                ) {
                    throw SecurityException("Blocked zip slip entry: ${entry.name}")
                }
                if (entry.isDirectory) {
                    outFile.mkdirs()
                } else {
                    outFile.parentFile?.mkdirs()
                    FileOutputStream(outFile).use { fos ->
                        val buffer = ByteArray(8192)
                        while (true) {
                            val read = zis.read(buffer)
                            if (read == -1) break
                            fos.write(buffer, 0, read)
                        }
                        fos.flush()
                    }
                    if (outFile.name.lowercase() != "manifest.json") {
                        extractedCardCount++
                        onFileExtracted?.invoke(extractedCardCount)
                    }
                }
                zis.closeEntry()
            }
        }
    }

    private fun countArchiveCardFiles(zipFile: File): Int {
        var count = 0
        ZipInputStream(BufferedInputStream(zipFile.inputStream())).use { zis ->
            while (true) {
                val entry = zis.nextEntry ?: break
                if (!entry.isDirectory) {
                    val baseName = File(entry.name).name.lowercase()
                    if (baseName != "manifest.json") {
                        count++
                    }
                }
                zis.closeEntry()
            }
        }
        return count.coerceAtLeast(1)
    }

    fun formatBytesAsMb(bytes: Long): String {
        val mb = bytes / (1024.0 * 1024.0)
        return String.format("%.1f MB", mb)
    }

    fun installedSetSizeBytes(setCode: String): Long {
        val dir = setDir(setCode)
        if (!dir.exists()) return 0L
        return dir.walkTopDown().filter { it.isFile }.sumOf { it.length() }
    }

    fun fetchRemoteZipSizeBytes(zipUrl: String): Long? {
        if (zipUrl.isBlank()) return null
        var conn: HttpURLConnection? = null
        return try {
            val url = URL(zipUrl)
            conn = (url.openConnection() as HttpURLConnection).apply {
                requestMethod = "HEAD"
                instanceFollowRedirects = true
                connectTimeout = 5000
                readTimeout = 5000
                setRequestProperty("User-Agent", "HelloApp-Android")
            }
            conn.connect()
            val len = conn.contentLengthLong
            if (len > 0L) len else null
        } catch (_: Exception) {
            null
        } finally {
            conn?.disconnect()
        }
    }
}