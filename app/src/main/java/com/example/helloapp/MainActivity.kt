package com.example.helloapp

import android.graphics.BitmapFactory
import android.os.Bundle
import android.widget.Button
import android.widget.CheckBox
import android.widget.ImageView
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import java.io.File
import java.util.concurrent.Executors

class MainActivity : AppCompatActivity() {

    private lateinit var checkBoxes: List<List<CheckBox>>

    private val ioExecutor = Executors.newSingleThreadExecutor()
    private val downloader by lazy { SetDownloader(this) }
    private val indexUrl = "https://raw.githubusercontent.com/backup765/android-test/main/sets-index.json"

    private var previewFiles: List<File> = emptyList()
    private var previewIndex: Int = 0

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)

        val rowIds = listOf(
            listOf(R.id.cb_r1_c1, R.id.cb_r1_c2, R.id.cb_r1_c3, R.id.cb_r1_c4, R.id.cb_r1_c5, R.id.cb_r1_c6),
            listOf(R.id.cb_r2_c1, R.id.cb_r2_c2, R.id.cb_r2_c3, R.id.cb_r2_c4, R.id.cb_r2_c5, R.id.cb_r2_c6),
            listOf(
                R.id.cb_r3_1, R.id.cb_r3_2, R.id.cb_r3_3, R.id.cb_r3_4,
                R.id.cb_r3_5, R.id.cb_r3_6, R.id.cb_r3_7, R.id.cb_r3_8
            )
        )

        checkBoxes = rowIds.map { ids ->
            ids.map { id ->
                findViewById<CheckBox>(id).apply {
                    setOnCheckedChangeListener { _, _ ->
                        // Handle checkbox toggle here
                    }
                }
            }
        }

        val downloadButton: Button = findViewById(R.id.btnDownloadTrk)
        val statusText: TextView = findViewById(R.id.tvProgressStatus)
        val previewImage: ImageView = findViewById(R.id.ivCardPreview)

        previewImage.setOnClickListener {
            if (previewFiles.isNotEmpty()) {
                previewIndex = (previewIndex + 1) % previewFiles.size
                showImageFile(previewImage, statusText, previewFiles[previewIndex])
            }
        }

        downloadButton.setOnClickListener {
            downloadSet("TRK", downloadButton, statusText, previewImage)
        }

        if (downloader.isSetInstalled("TRK")) {
            loadSetPreview("TRK", statusText, previewImage)
        }
    }

    private fun setStatus(statusText: TextView, message: String) {
        runOnUiThread {
            statusText.text = message
        }
    }

    private fun showImageFile(previewImage: ImageView, statusText: TextView, file: File) {
        val bitmap = BitmapFactory.decodeFile(file.absolutePath)
        if (bitmap != null) {
            previewImage.setImageBitmap(bitmap)
            statusText.text = "Showing ${file.name} (${previewIndex + 1}/${previewFiles.size})"
        } else {
            statusText.text = "Could not decode image: ${file.name}"
        }
    }

    private fun loadSetPreview(setCode: String, statusText: TextView, previewImage: ImageView) {
        ioExecutor.execute {
            val setDir = downloader.setDir(setCode)
            val manifest = downloader.loadManifest(setCode)
            val candidates = mutableListOf<File>()

            manifest?.cards?.forEach { card ->
                if (card.relativeImagePath.isNotBlank()) {
                    val f = File(setDir, card.relativeImagePath)
                    if (f.exists() && f.isFile) {
                        candidates.add(f)
                    }
                }
            }

            if (candidates.isEmpty()) {
                val imageExtensions = setOf("png", "jpg", "jpeg", "webp")
                val fallback = setDir.walkTopDown()
                    .filter { it.isFile && it.extension.lowercase() in imageExtensions }
                    .sortedBy { it.name }
                    .toList()
                candidates.addAll(fallback)
            }

            runOnUiThread {
                previewFiles = candidates
                previewIndex = 0
                if (candidates.isNotEmpty()) {
                    showImageFile(previewImage, statusText, candidates.first())
                } else {
                    statusText.text = "Installed $setCode, but no image files found in ${setDir.absolutePath}"
                }
            }
        }
    }

    private fun downloadSet(
        setCode: String,
        button: Button,
        statusText: TextView,
        previewImage: ImageView
    ) {
        ioExecutor.execute {
            runOnUiThread {
                button.isEnabled = false
                statusText.text = "1/4 Checking local install for $setCode..."
            }

            try {
                if (!downloader.isSetInstalled(setCode)) {
                    setStatus(statusText, "2/4 Fetching sets-index.json...")
                    val entries = downloader.fetchIndex(indexUrl)
                    val target = entries.find { it.code.equals(setCode, ignoreCase = true) }
                        ?: throw IllegalStateException("Set $setCode not found in sets-index.json")

                    setStatus(statusText, "3/4 Downloading & extracting ${target.code} zip...")
                    downloader.downloadAndInstallSet(target)
                }

                setStatus(statusText, "4/4 Reading manifest.json...")
                val manifest = downloader.loadManifest(setCode)
                runOnUiThread {
                    button.isEnabled = true
                    Toast.makeText(
                        this,
                        "Installed ${manifest?.setCode ?: setCode} (${manifest?.count ?: 0} cards)",
                        Toast.LENGTH_SHORT
                    ).show()
                }
                loadSetPreview(setCode, statusText, previewImage)
            } catch (e: Exception) {
                runOnUiThread {
                    button.isEnabled = true
                    statusText.text = "Failed: ${e.message}"
                    Toast.makeText(this, "Download failed: ${e.message}", Toast.LENGTH_LONG).show()
                }
            }
        }
    }

    override fun onDestroy() {
        super.onDestroy()
        ioExecutor.shutdown()
    }
}