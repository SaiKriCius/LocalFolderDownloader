package com.example.localfolderdownloader

import androidx.documentfile.provider.DocumentFile
import java.util.concurrent.atomic.AtomicBoolean

class DownloadState {

    // True when user has requested cancel
    val cancelRequested = AtomicBoolean(false)

    // True while a download thread is actively running
    val isRunning = AtomicBoolean(false)

    // Currently writing file (used for cleanup on cancel)
    @Volatile
    var currentFile: DocumentFile? = null

    fun reset() {
        cancelRequested.set(false)
        isRunning.set(false)
        currentFile = null
    }
}
