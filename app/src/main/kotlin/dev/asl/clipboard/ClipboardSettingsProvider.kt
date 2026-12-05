package dev.asl.clipboard

import android.content.ContentProvider
import android.content.ContentValues
import android.content.Context
import android.database.Cursor
import android.net.Uri
import android.os.Bundle

class ClipboardSettingsProvider : ContentProvider() {
    override fun onCreate() = true

    override fun call(method: String, arg: String?, extras: Bundle?): Bundle? {
        val preferences = requireNotNull(context).getSharedPreferences("clipboard", Context.MODE_PRIVATE)
        return when (method) {
            "enabled" -> Bundle().apply { putBoolean("enabled", preferences.getBoolean("enabled", false)) }
            "setEnabled" -> {
                preferences.edit().putBoolean("enabled", extras?.getBoolean("enabled") == true).apply()
                null
            }
            else -> super.call(method, arg, extras)
        }
    }

    override fun query(uri: Uri, projection: Array<out String>?, selection: String?,
                       selectionArgs: Array<out String>?, sortOrder: String?): Cursor? = null
    override fun getType(uri: Uri): String? = null
    override fun insert(uri: Uri, values: ContentValues?): Uri? = null
    override fun delete(uri: Uri, selection: String?, selectionArgs: Array<out String>?) = 0
    override fun update(uri: Uri, values: ContentValues?, selection: String?, selectionArgs: Array<out String>?) = 0
}
