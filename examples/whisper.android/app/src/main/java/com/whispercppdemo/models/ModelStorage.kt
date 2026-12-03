package com.whispercppdemo.models

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import android.os.Environment
import androidx.core.content.ContextCompat
import java.io.File

/** A model the app knows how to download from the whisper.cpp Hugging Face repository. */
data class CatalogModel(val fileName: String, val title: String, val details: String)

/** One row of the model list: a catalog model or a ggml-*.bin the user copied into the folder by hand. */
data class ModelEntry(
    val fileName: String,
    val title: String,
    val details: String,
    val installed: Boolean,
    val sizeBytes: Long
)

object ModelStorage {
    /** Shared public folder: survives uninstall/reinstall, so models are downloaded only once. */
    const val FOLDER_NAME = "WhisperModels"
    const val DOWNLOAD_BASE_URL = "https://huggingface.co/ggerganov/whisper.cpp/resolve/main/"
    private const val MIN_VALID_BYTES = 1_000_000L

    val catalog: List<CatalogModel> = listOf(
        CatalogModel("ggml-tiny.en-q5_1.bin", "tiny.en (q5_1)", "English, ~31 MB, fastest"),
        CatalogModel("ggml-base.en-q5_1.bin", "base.en (q5_1)", "English, ~57 MB, good balance"),
        CatalogModel("ggml-small.en-q5_1.bin", "small.en (q5_1)", "English, ~181 MB, more accurate"),
        CatalogModel("ggml-tiny.en.bin", "tiny.en", "English, ~75 MB"),
        CatalogModel("ggml-base.en.bin", "base.en", "English, ~142 MB"),
        CatalogModel("ggml-small.en.bin", "small.en", "English, ~466 MB"),
        CatalogModel("ggml-tiny-q5_1.bin", "tiny (q5_1)", "Multilingual, ~31 MB"),
        CatalogModel("ggml-base-q5_1.bin", "base (q5_1)", "Multilingual, ~57 MB"),
        CatalogModel("ggml-small-q5_1.bin", "small (q5_1)", "Multilingual, ~181 MB"),
        CatalogModel("ggml-tiny.bin", "tiny", "Multilingual, ~75 MB"),
        CatalogModel("ggml-base.bin", "base", "Multilingual, ~142 MB"),
        CatalogModel("ggml-small.bin", "small", "Multilingual, ~466 MB")
    )

    @Suppress("DEPRECATION")
    fun modelsDir(): File =
        File(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS), FOLDER_NAME)

    /** Android 11+: "All files access". Android 8-10: the classic storage permission. */
    fun hasAccess(context: Context): Boolean =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            Environment.isExternalStorageManager()
        } else {
            ContextCompat.checkSelfPermission(context, Manifest.permission.WRITE_EXTERNAL_STORAGE) ==
                PackageManager.PERMISSION_GRANTED
        }

    /** Catalog models first (installed or not), then any other ggml-*.bin found in the folder. */
    fun listEntries(): List<ModelEntry> {
        val dir = modelsDir()
        val onDisk = (dir.listFiles() ?: emptyArray())
            .filter { it.isFile && it.name.startsWith("ggml-") && it.name.endsWith(".bin") && it.length() > MIN_VALID_BYTES }
            .associateBy { it.name }
        val entries = catalog.map { m ->
            val f = onDisk[m.fileName]
            ModelEntry(m.fileName, m.title, m.details, f != null, f?.length() ?: 0L)
        }
        val extras = onDisk.values
            .filter { f -> catalog.none { it.fileName == f.name } }
            .sortedBy { it.name }
            .map { f -> ModelEntry(f.name, f.name, "Added manually", true, f.length()) }
        return entries + extras
    }
}
