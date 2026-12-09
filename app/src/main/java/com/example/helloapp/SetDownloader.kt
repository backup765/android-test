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

    fun downloadAndInstallSet(entry: RemoteSetEntry): File {
        val tempZip = File(context.cacheDir, "${entry.code}-set.zip")
        val targetSetDir = setDir(entry.code)
        val stagingDir = File(context.cacheDir, "extract_${entry.code}")

        try {
            downloadFile(entry.zipUrl, tempZip)
            if (stagingDir.exists()) stagingDir.deleteRecursively()
            stagingDir.mkdirs()

            unzipSafe(tempZip, stagingDir)

            // Support zip archives that contain either <CODE>/manifest.json or manifest.json at root.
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

    private fun downloadFile(urlString: String, outFile: File) {
        val conn = openConnection(urlString)
        try {
            BufferedInputStream(conn.inputStream).use { input ->
                FileOutputStream(outFile).use { output ->
                    val buffer = ByteArray(8192)
                    while (true) {
                        val read = input.read(buffer)
                        if (read == -1) break
                        output.write(buffer, 0, read)
                    }
                    output.flush()
                }
            }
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

    private fun unzipSafe(zipFile: File, destDir: File) {
        val canonicalDest = destDir.canonicalPath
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
                }
                zis.closeEntry()
            }
        }
    }
}