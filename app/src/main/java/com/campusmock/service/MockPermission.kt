package com.campusmock.service

import android.app.AppOpsManager
import android.content.Context
import android.os.Process

/** Checks whether the user picked this app under Developer options → Select mock location app. */
object MockPermission {
    fun isGranted(context: Context): Boolean {
        val appOps = context.getSystemService(AppOpsManager::class.java) ?: return false
        return appOps.unsafeCheckOpNoThrow(
            AppOpsManager.OPSTR_MOCK_LOCATION,
            Process.myUid(),
            context.packageName
        ) == AppOpsManager.MODE_ALLOWED
    }
}
