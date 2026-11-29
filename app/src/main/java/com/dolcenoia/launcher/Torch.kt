package com.dolcenoia.launcher

import android.content.Context
import android.hardware.camera2.CameraAccessException
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraManager
import android.os.Handler
import android.os.Looper

/**
 * The flashlight: the camera flash in torch mode. Needs no permission and doesn't open the camera.
 * The system turns it off if the camera app starts using the flash, and [Listener] reports that.
 */
class Torch(context: Context) {
    private val cm = context.getSystemService(CameraManager::class.java)

    /** The flash to use, preferring the back camera's. Null if this phone has no flash. */
    val cameraId: String? = try {
        val withFlash = cm.cameraIdList.filter {
            cm.getCameraCharacteristics(it).get(CameraCharacteristics.FLASH_INFO_AVAILABLE) == true
        }
        withFlash.firstOrNull {
            cm.getCameraCharacteristics(it).get(CameraCharacteristics.LENS_FACING) == CameraCharacteristics.LENS_FACING_BACK
        } ?: withFlash.firstOrNull()
    } catch (_: Exception) { null }

    val available: Boolean get() = cameraId != null

    /** Turns the flashlight on or off. False if it's busy (e.g. the camera app is using the flash). */
    fun set(on: Boolean): Boolean {
        val id = cameraId ?: return false
        return try { cm.setTorchMode(id, on); true }
        catch (_: CameraAccessException) { false }
        catch (_: IllegalArgumentException) { false }
    }

    /** Calls [onChange] with the flashlight's state now and whenever it changes, until [stop]. */
    inner class Listener(private val onChange: (Boolean) -> Unit) {
        private val callback = object : CameraManager.TorchCallback() {
            override fun onTorchModeChanged(id: String, enabled: Boolean) { if (id == cameraId) onChange(enabled) }
            override fun onTorchModeUnavailable(id: String) { if (id == cameraId) onChange(false) }
        }
        init { if (cameraId != null) cm.registerTorchCallback(callback, Handler(Looper.getMainLooper())) }
        fun stop() = cm.unregisterTorchCallback(callback)
    }
}
