package au.howesthat.whirl.core.data

import java.util.concurrent.atomic.AtomicInteger
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Counts the times the app has come to the foreground (process start or return from the background, not rotation or
 * moving between screens), and whether it is in the foreground now. The app module calls [onForeground] and
 * [onBackground] from the process lifecycle.
 */
@Singleton
class AppVisits @Inject constructor() {
    private val count = AtomicInteger()

    /** The current visit; changes each time the app comes to the foreground. */
    val current: Int get() = count.get()

    /** Whether any of the app's screens is showing (the process lifecycle is started). */
    @Volatile
    var inForeground: Boolean = false
        private set

    fun onForeground() {
        count.incrementAndGet()
        inForeground = true
    }

    fun onBackground() {
        inForeground = false
    }
}
