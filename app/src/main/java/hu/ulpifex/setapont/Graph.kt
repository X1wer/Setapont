package hu.ulpifex.setapont

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.ApplicationInfo
import android.content.pm.PackageManager
import android.os.Build
import android.os.HandlerThread
import hu.ulpifex.setapont.data.Repository
import hu.ulpifex.setapont.steps.AccelerometerSource
import hu.ulpifex.setapont.steps.Notifications
import hu.ulpifex.setapont.steps.StepCounterSource
import hu.ulpifex.setapont.steps.StepRecorder

/**
 * The app's single objects. Created lazily, because the points provider can start the process (and is created
 * before Application.onCreate), and the screens, the service and the receivers all need the same instances.
 */
class Graph private constructor(val context: Context) {
    /** All sensor callbacks run on this one thread, so step updates never race each other. */
    private val sensorThread = HandlerThread("setapont-sensors").apply { start() }

    val repository = Repository(context)
    val notifications = Notifications(context)
    val recorder = StepRecorder(repository, notifications)
    val stepCounter = StepCounterSource(context, recorder, sensorThread.looper) { repository.settings().vehicleFilter }
    val accelerometer = AccelerometerSource(context, recorder, sensorThread.looper) { repository.settings().vehicleFilter }

    /** True in debug builds only (the release APK is never debuggable). */
    val debuggable = (context.applicationInfo.flags and ApplicationInfo.FLAG_DEBUGGABLE) != 0

    companion object {
        @SuppressLint("StaticFieldLeak") // holds only the application context
        @Volatile
        private var instance: Graph? = null

        fun of(context: Context): Graph =
            instance ?: synchronized(this) { instance ?: Graph(context.applicationContext).also { instance = it } }
    }
}

object Permissions {
    /** Android 10+ asks the user before an app may read the step counter ("physical activity"). */
    fun activity(context: Context): Boolean =
        Build.VERSION.SDK_INT < Build.VERSION_CODES.Q ||
            context.checkSelfPermission(Manifest.permission.ACTIVITY_RECOGNITION) == PackageManager.PERMISSION_GRANTED

    fun notifications(context: Context): Boolean =
        Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU ||
            context.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED
}
