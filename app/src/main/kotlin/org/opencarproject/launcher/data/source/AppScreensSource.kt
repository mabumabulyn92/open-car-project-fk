package org.opencarproject.launcher.data.source

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.ActivityInfo
import android.content.pm.PackageManager
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.opencarproject.launcher.core.pure.AppScreen
import org.opencarproject.launcher.core.pure.AppScreens

/** Screens inside other apps that they let anyone open, besides the one in the app menu. */
object AppScreensSource {

    suspend fun of(context: Context, packageName: String): List<AppScreen> = withContext(Dispatchers.IO) {
        runCatching {
            val pm = context.packageManager
            val entries = launcherEntries(pm, packageName)
            val app = pm.getApplicationLabel(pm.getApplicationInfo(packageName, 0)).toString()
            // Only enabled ones are listed without asking for the disabled too.
            val activities = pm.getPackageInfo(packageName, PackageManager.GET_ACTIVITIES).activities.orEmpty()
            AppScreens.named(
                app,
                activities.filter { it.name !in entries && canOpen(context, it) }
                    .map { "${it.packageName}/${it.name}" to it.loadLabel(pm).toString() },
            )
        }.getOrDefault(emptyList())
    }

    /** Whether that exact screen can still be opened: an update of its app may have removed or closed it. */
    fun exists(context: Context, componentKey: String): Boolean = runCatching {
        canOpen(context, context.packageManager.getActivityInfo(ComponentName.unflattenFromString(componentKey)!!, 0))
    }.getOrDefault(false)

    /** Opens the app's entry like any launcher, and a screen inside it by its name alone. */
    fun intentFor(context: Context, component: ComponentName): Intent {
        val entry = component.className in launcherEntries(context.packageManager, component.packageName)
        // An action the screen doesn't declare would keep Android 13+ from opening it.
        val intent = if (entry) Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER) else Intent()
        return intent.setComponent(component).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    }

    private fun launcherEntries(pm: PackageManager, packageName: String): Set<String> =
        pm.queryIntentActivities(Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER).setPackage(packageName), 0)
            .mapTo(mutableSetOf()) { it.activityInfo.name }

    private fun canOpen(context: Context, activity: ActivityInfo): Boolean = activity.exported &&
        activity.permission.let { it == null || context.checkSelfPermission(it) == PackageManager.PERMISSION_GRANTED }
}
