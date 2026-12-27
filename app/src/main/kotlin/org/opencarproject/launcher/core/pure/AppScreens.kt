package org.opencarproject.launcher.core.pure

/** A screen inside an app: its "package/activity" component, a [title] for people and its [technicalName]. */
data class AppScreen(val key: String, val title: String, val technicalName: String)

/** Names for screens that were never meant to be listed. */
object AppScreens {

    /**
     * Names the [screens] (component to declared label) of the app called [app]. Many declare no label
     * of their own and get the app's: those are told apart by their class name, in words.
     */
    fun named(app: String, screens: List<Pair<String, String>>): List<AppScreen> {
        val repeated = screens.groupingBy { it.second }.eachCount().filterValues { it > 1 }.keys
        return screens.map { (key, label) ->
            val technical = key.substringAfter('/')
            val own = label.isNotBlank() && label != app && label != technical && label !in repeated
            AppScreen(key, if (own) label else words(technical), technical)
        }.sortedWith(compareBy({ it.title.lowercase() }, { it.key }))
    }

    /** "com.maps.ui.OfflineMapsActivity" → "Offline Maps". */
    fun words(className: String): String {
        val simple = className.substringAfterLast('.').substringAfterLast('$')
        val name = simple.removeSuffix("Activity").ifEmpty { simple }
        return name.replace('_', ' ')
            .replace(Regex("(?<=[a-z0-9])(?=[A-Z])|(?<=[A-Z])(?=[A-Z][a-z])"), " ")
            .trim()
    }
}
