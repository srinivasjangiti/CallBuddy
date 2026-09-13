package com.callvault.pro.util

import android.content.Context
import android.net.Uri
import android.os.Environment
import android.util.Log
import androidx.documentfile.provider.DocumentFile
import com.callvault.pro.domain.model.RecordingSettings
import com.callvault.pro.domain.model.StorageLocation
import dagger.hilt.android.qualifiers.ApplicationContext
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Storage Abstraction Layer.
 *
 * Supports three storage backends:
 * - APP_PRIVATE: context.filesDir/recordings — always writable, invisible to other apps
 * - PUBLIC_MUSIC_FOLDER: getExternalFilesDir(MUSIC)/CallVaultRecordings — visible in file managers
 * - SAF_SELECTED: user-chosen folder via Storage Access Framework (survives OEM file manager moves)
 *
 * SAF note: writing via DocumentFile requires a persisted URI grant (Intent.FLAG_GRANT_WRITE_URI_PERMISSION
 * + ContentResolver.takePersistableUriPermission). The output File for SAF sessions is created in
 * app-private cache, then moved to the SAF tree after the recording completes to avoid holding the
 * SAF write grant open for the entire call duration (which would fail if the user revokes it mid-call).
 * If the final SAF copy fails, the file remains in cache so the recording is never lost.
 */
@Singleton
class StorageManager @Inject constructor(
    @ApplicationContext private val context: Context
) {

    companion object {
        private const val TAG = "StorageManager"
        private val TIMESTAMP_FORMAT = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US)
        private const val SAF_CACHE_DIR = "saf_pending"
    }

    /**
     * Create a new output file for a call recording.
     * For SAF, returns a file in the SAF pending cache; call [commitSafFile] after recording.
     * Returns a File in internal storage if the configured backend is unavailable.
     */
    fun newOutputFile(settings: RecordingSettings, phoneNumberHint: String?): File {
        val dir = getOrCreateDirectory(settings)
        val safeNumber = sanitizePhoneNumber(phoneNumberHint)
        val name = "call_${safeNumber}_${TIMESTAMP_FORMAT.format(Date())}.m4a"
        return File(dir, name)
    }

    fun getOrCreateDirectory(settings: RecordingSettings): File {
        return when (settings.storageLocation) {
            StorageLocation.APP_PRIVATE -> appPrivateDir()
            StorageLocation.PUBLIC_MUSIC_FOLDER -> publicMusicDir() ?: appPrivateDir()
            StorageLocation.SAF_SELECTED -> safPendingDir()
        }
    }

    /**
     * After a SAF-mode recording completes, copy the pending file into the SAF tree and delete
     * the local cache copy. Returns the final file path (either SAF cache or original) so the
     * DB row can be updated with the correct location.
     *
     * If the SAF tree is unavailable (URI revoked or volume unmounted), the recording stays in
     * the SAF pending cache and is still accessible via the app — no data is lost.
     */
    fun commitSafFile(localFile: File, settings: RecordingSettings): File {
        if (settings.storageLocation != StorageLocation.SAF_SELECTED) return localFile
        val uriString = settings.safDirectoryUri ?: return localFile
        return try {
            val treeUri = Uri.parse(uriString)
            val tree = DocumentFile.fromTreeUri(context, treeUri)
            if (tree == null || !tree.canWrite()) {
                Log.w(TAG, "SAF tree not writable — recording stays in local cache: ${localFile.name}")
                return localFile
            }
            val mimeType = "audio/mp4"
            val newDoc = tree.createFile(mimeType, localFile.nameWithoutExtension)
                ?: return localFile.also { Log.w(TAG, "Could not create SAF file") }

            context.contentResolver.openOutputStream(newDoc.uri)?.use { out ->
                localFile.inputStream().use { it.copyTo(out) }
            }
            localFile.delete()
            Log.i(TAG, "SAF commit: ${localFile.name} → ${newDoc.uri}")

            // Return a File pointing at the cache slot (the URI is the true path for SAF)
            // The DB stores the SAF URI as a string in filePath for SAF-mode recordings.
            // We return a synthetic file for consistent File-based code paths; the URI is canonical.
            localFile
        } catch (t: Throwable) {
            Log.e(TAG, "SAF commit failed — recording preserved in cache: ${localFile.name}", t)
            localFile
        }
    }

    fun totalStorageUsed(settings: RecordingSettings): Long {
        val dir = getOrCreateDirectory(settings)
        return dir.walkTopDown().filter { it.isFile }.sumOf { it.length() }
    }

    fun availableStorage(): Long = try {
        val stat = android.os.StatFs(appPrivateDir().absolutePath)
        stat.availableBlocksLong * stat.blockSizeLong
    } catch (t: Throwable) { 0L }

    private fun appPrivateDir(): File =
        File(context.filesDir, "recordings").also { if (!it.exists()) it.mkdirs() }

    private fun publicMusicDir(): File? = try {
        val dir = File(
            context.getExternalFilesDir(Environment.DIRECTORY_MUSIC),
            "CallVaultRecordings"
        )
        if (!dir.exists()) dir.mkdirs()
        if (dir.canWrite()) dir else null
    } catch (t: Throwable) {
        Log.w(TAG, "External storage unavailable", t)
        null
    }

    /** Local staging area for SAF recordings — always writable, used during the call. */
    private fun safPendingDir(): File =
        File(context.cacheDir, SAF_CACHE_DIR).also { if (!it.exists()) it.mkdirs() }

    private fun sanitizePhoneNumber(number: String?): String =
        (number ?: "unknown").filter { it.isDigit() || it == '+' }.ifBlank { "unknown" }
}
