package com.dolcenoia.launcher

import android.app.admin.DeviceAdminReceiver
import android.content.ComponentName
import android.content.Context

/** Receives device-owner callbacks. Registered with: adb shell dpm set-device-owner com.dolcenoia.launcher/.AdminReceiver */
class AdminReceiver : DeviceAdminReceiver() {
    companion object {
        fun component(context: Context) = ComponentName(context, AdminReceiver::class.java)
    }
}
