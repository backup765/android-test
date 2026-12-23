package com.example.helloapp

import android.graphics.BitmapFactory
import android.os.Bundle
import android.view.View
import android.widget.Button
import android.widget.CheckBox
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import java.io.File
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.TimeoutException

class MainActivity : AppCompatActivity() {

    private lateinit var checkBoxes: List<List<CheckBox>>
    private lateinit var gridImageViews: List<ImageView>
    private lateinit var statusText: TextView
    private lateinit var changeSetButton: Button

    private val ioExecutor = Executors.newCachedThreadPool()
    private val downloader by lazy { SetDownloader(this) }
    private val indexUrl = "https://raw.githubusercontent.com/backup765/android-test/main/sets-index.json"

    private val colorCodes = listOf("W", "U", "B", "R", "G", "C")
    private var remoteSets: List<RemoteSetEntry> = emptyList()
    private var indexLoaded: Boolean = false
    private var lastIndexError: String? = null
    private var currentManifest: SetManifest? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)

        statusText = findViewById(R.id.tvProgressStatus)
        changeSetButton = findViewById(R.id.btnChangeSet)

        val gridIds = listOf(
            R.id.iv_grid_1, R.id.iv_grid_2,
            R.id.iv_grid_3, R.id.iv_grid_4,
            R.id.iv_grid_5, R.id.iv_grid_6,
            R.id.iv_grid_7, R.id.iv_grid_8,
            R.id.iv_grid_9, R.id.iv_grid_10
        )
        gridImageViews = gridIds.map { findViewById(it) }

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
                        applyFiltersAndRenderGrid()
                    }
                }
            }
        }

        changeSetButton.setOnClickListener {
            openSetManagerDialog()
        }

        val initialSet = findInstalledSets().firstOrNull()
        if (initialSet != null) {
            loadSetAndRender(initialSet)
        }

        fetchSetsIndexOnceOnLaunch()
    }

    private fun fetchSetsIndexOnceOnLaunch() {
        changeSetButton.isEnabled = false
        setStatus("Fetching sets index...")

        val fetchFuture = ioExecutor.submit<List<RemoteSetEntry>> {
            downloader.fetchIndex(indexUrl)
        }

        ioExecutor.execute {
            var fetchError: String? = null
            var fetched: List<RemoteSetEntry> = emptyList()
            try {
                fetched = fetchFuture.get(8, TimeUnit.SECONDS)
            } catch (_: TimeoutException) {
                fetchFuture.cancel(true)
                fetchError = "Timed out after 8s"
            } catch (e: Exception) {
                fetchError = e.cause?.message ?: e.message ?: "Unknown error"
            }

            runOnUiThread {
                changeSetButton.isEnabled = true
                if (fetchError == null) {
                    remoteSets = fetched
                    indexLoaded = true
                    lastIndexError = null
                    if (currentManifest == null) {
                        setStatus("Loaded ${remoteSets.size} sets")
                    }
                } else {
                    lastIndexError = fetchError
                    if (currentManifest == null) {
                        setStatus("Index error: $fetchError")
                    }
                }
            }
        }
    }

    private fun findInstalledSets(): List<String> {
        val root = downloader.setsRootDir()
        return root.listFiles()
            ?.filter { it.isDirectory && File(it, "manifest.json").exists() }
            ?.map { it.name.uppercase() }
            ?.sorted()
            ?: emptyList()
    }

    private fun openSetManagerDialog() {
        val installedCodes = findInstalledSets().toSet()
        val mergedEntries = buildMergedSetList(remoteSets, installedCodes)

        if (mergedEntries.isEmpty()) {
            val msg = lastIndexError?.let { "Index error: $it" } ?: "No sets available"
            setStatus(msg)
            Toast.makeText(this, msg, Toast.LENGTH_LONG).show()
            return
        }

        if (!indexLoaded && lastIndexError != null) {
            setStatus("Offline/cached view (${mergedEntries.size} local sets)")
        }

        showSetsAlertDialog(mergedEntries)
    }

    private fun buildMergedSetList(
        remote: List<RemoteSetEntry>,
        installedCodes: Set<String>
    ): List<RemoteSetEntry> {
        val byCode = linkedMapOf<String, RemoteSetEntry>()
        for (entry in remote) {
            byCode[entry.code.uppercase()] = entry
        }
        for (code in installedCodes) {
            if (!byCode.containsKey(code)) {
                byCode[code] = RemoteSetEntry(
                    code = code,
                    name = "$code Set",
                    version = 1,
                    zipUrl = ""
                )
            }
        }
        return byCode.values.toList()
    }

    private fun showSetsAlertDialog(entries: List<RemoteSetEntry>) {
        val scrollView = ScrollView(this)
        val container = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(36, 20, 36, 20)
        }
        scrollView.addView(container)

        lateinit var dialog: AlertDialog

        for (entry in entries) {
            val code = entry.code.uppercase()
            val installed = downloader.isSetInstalled(code)
            val isCurrent = currentManifest?.setCode.equals(code, ignoreCase = true)

            val row = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                setPadding(0, 16, 0, 16)
            }

            val labelView = TextView(this).apply {
                layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
                text = buildString {
                    append(if (installed) "[✓] " else "[ ] ")
                    append(code)
                    if (entry.name.isNotBlank() && entry.name != "$code Set") {
                        append(" - ${entry.name}")
                    }
                    if (isCurrent) {
                        append(" (Active)")
                    }
                }
                textSize = 15f
                if (installed) {
                    setOnClickListener {
                        dialog.dismiss()
                        loadSetAndRender(code)
                    }
                }
            }

            val actionButton = Button(this).apply {
                text = if (installed) "Delete" else "Download"
                isEnabled = installed || entry.zipUrl.isNotBlank()
                setOnClickListener {
                    dialog.dismiss()
                    if (installed) {
                        deleteSet(code)
                    } else {
                        downloadAndLoadSet(entry)
                    }
                }
            }

            row.addView(labelView)
            row.addView(actionButton)
            container.addView(row)
        }

        dialog = AlertDialog.Builder(this)
            .setTitle("Sets ([✓] = Installed)")
            .setView(scrollView)
            .setNegativeButton("Close", null)
            .create()
        dialog.show()
    }

    private fun deleteSet(setCode: String) {
        ioExecutor.execute {
            val dir = downloader.setDir(setCode)
            if (dir.exists()) {
                dir.deleteRecursively()
            }
            val wasActive = currentManifest?.setCode.equals(setCode, ignoreCase = true)
            val fallbackSet = if (wasActive) findInstalledSets().firstOrNull() else null
            val fallbackManifest = fallbackSet?.let { downloader.loadManifest(it) }

            runOnUiThread {
                if (wasActive) {
                    currentManifest = fallbackManifest
                    if (fallbackManifest != null) {
                        applyFiltersAndRenderGrid()
                    } else {
                        clearGrid()
                        setStatus("Deleted $setCode. No active set loaded.")
                    }
                } else {
                    setStatus("Deleted $setCode")
                }
                Toast.makeText(this, "Deleted $setCode", Toast.LENGTH_SHORT).show()
            }
        }
    }

    private fun downloadAndLoadSet(entry: RemoteSetEntry) {
        val code = entry.code.uppercase()
        ioExecutor.execute {
            try {
                runOnUiThread {
                    statusText.text = "Downloading & extracting $code..."
                }
                downloader.downloadAndInstallSet(entry)
                val manifest = downloader.loadManifest(code)
                runOnUiThread {
                    currentManifest = manifest
                    Toast.makeText(
                        this,
                        "Installed $code (${manifest?.count ?: 0} cards)",
                        Toast.LENGTH_SHORT
                    ).show()
                    applyFiltersAndRenderGrid()
                }
            } catch (e: Exception) {
                runOnUiThread {
                    statusText.text = "Download failed for $code: ${e.message}"
                    Toast.makeText(this, "Download failed: ${e.message}", Toast.LENGTH_LONG).show()
                }
            }
        }
    }

    private fun setStatus(message: String) {
        runOnUiThread {
            statusText.text = message
        }
    }

    private fun loadSetAndRender(setCode: String) {
        ioExecutor.execute {
            val manifest = downloader.loadManifest(setCode)
            runOnUiThread {
                currentManifest = manifest
                if (manifest != null) {
                    applyFiltersAndRenderGrid()
                } else {
                    setStatus("Installed $setCode, but manifest.json could not be loaded")
                }
            }
        }
    }

    private fun matchesMvBucket(mv: Int, bucketIndex: Int): Boolean = when (bucketIndex) {
        0 -> mv in 0..1
        1 -> mv == 2
        2 -> mv == 3
        3 -> mv == 4
        4 -> mv == 5
        5 -> mv >= 6
        else -> false
    }

    private fun clearGrid() {
        for (iv in gridImageViews) {
            iv.setImageBitmap(null)
            iv.visibility = View.GONE
        }
    }

    private fun applyFiltersAndRenderGrid() {
        val manifest = currentManifest ?: return

        val selectedColors = checkBoxes[0].mapIndexedNotNull { idx, cb ->
            if (cb.isChecked && idx < colorCodes.size) colorCodes[idx] else null
        }.map { it.uppercase() }.toSet()

        val selectedMvBuckets = checkBoxes[1].mapIndexedNotNull { idx, cb ->
            if (cb.isChecked) idx else null
        }.toSet()

        val selectedTypes = checkBoxes[2].mapNotNull { cb ->
            val label = cb.text?.toString()?.trim().orEmpty()
            if (cb.isChecked && label.isNotEmpty()) label.lowercase() else null
        }.toSet()

        val matchingCards = manifest.cards.filter { card ->
            val colorMatch = selectedColors.isEmpty() ||
                card.colors.any { it.trim().uppercase() in selectedColors }

            val mvMatch = selectedMvBuckets.isEmpty() ||
                selectedMvBuckets.any { bucketIdx -> matchesMvBucket(card.mv, bucketIdx) }

            val typeMatch = selectedTypes.isEmpty() ||
                card.types.any { it.trim().lowercase() in selectedTypes }

            colorMatch && mvMatch && typeMatch
        }

        val topTenCards = matchingCards.take(10)
        val setDir = downloader.setDir(manifest.setCode)

        ioExecutor.execute {
            val bitmaps = topTenCards.map { card ->
                val imgFile = File(setDir, card.relativeImagePath)
                if (card.relativeImagePath.isNotBlank() && imgFile.exists() && imgFile.isFile) {
                    BitmapFactory.decodeFile(imgFile.absolutePath)
                } else {
                    null
                }
            }

            runOnUiThread {
                for (i in gridImageViews.indices) {
                    val iv = gridImageViews[i]
                    val bmp = bitmaps.getOrNull(i)
                    if (bmp != null) {
                        iv.setImageBitmap(bmp)
                        iv.visibility = View.VISIBLE
                    } else {
                        iv.setImageBitmap(null)
                        iv.visibility = View.GONE
                    }
                }
                setStatus(
                    "${manifest.setCode}: ${matchingCards.size} matches (showing ${topTenCards.size}/10 max)"
                )
            }
        }
    }

    override fun onDestroy() {
        super.onDestroy()
        ioExecutor.shutdownNow()
    }
}