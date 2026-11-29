package com.holocall.app.util

import android.content.ContentProvider
import android.content.ContentValues
import android.database.Cursor
import android.net.Uri

/**
 * Runs BEFORE every other ContentProvider (initOrder=100; Firebase's provider
 * runs at the default order 0). Installs the crash handler at the earliest
 * possible moment of the process — before Firebase and Hilt initialize — and
 * records the boot marker for the death detector.
 */
class StartupCatcherProvider : ContentProvider() {

    override fun onCreate(): Boolean {
        val ctx = context ?: return true
        CrashCatcher.install(ctx)
        CrashCatcher.onProcessStart(ctx)
        return true
    }

    override fun query(
        uri: Uri,
        projection: Array<out String>?,
        selection: String?,
        selectionArgs: Array<out String>?,
        sortOrder: String?,
    ): Cursor? = null

    override fun getType(uri: Uri): String? = null

    override fun insert(uri: Uri, values: ContentValues?): Uri? = null

    override fun delete(uri: Uri, selection: String?, selectionArgs: Array<out String>?): Int = 0

    override fun update(
        uri: Uri,
        values: ContentValues?,
        selection: String?,
        selectionArgs: Array<out String>?,
    ): Int = 0
}
