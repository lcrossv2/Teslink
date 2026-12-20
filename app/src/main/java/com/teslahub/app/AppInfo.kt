package com.teslahub.app

import android.content.Context

object AppInfo {
    @Suppress("DEPRECATION")
    fun version(context: Context): String = try {
        context.packageManager.getPackageInfo(context.packageName, 0).versionName ?: "Unknown"
    } catch (_: Exception) { "Unknown" }
}
