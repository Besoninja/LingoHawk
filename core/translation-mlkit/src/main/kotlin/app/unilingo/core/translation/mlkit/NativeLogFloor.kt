package app.unilingo.core.translation.mlkit

import android.os.Build
import com.sun.jna.NativeLibrary

/**
 * ML Kit's native translation engine (libtranslate_jni.so, Abseil logging) writes every sentence it
 * translates to the Android log at Debug and Info level, under the tag `native` ("Sentence #0: …",
 * "Query (raw): …"). The emulator leak scan caught this on 2026-12-05. ML Kit offers no switch for
 * it, so before any ML Kit client exists we raise this process's minimum log priority to Warning
 * with liblog's `__android_log_set_minimum_priority` (Android 11, API 30, and later), called
 * through JNA.
 *
 * Fails closed: if the floor cannot be set and read back, [ensure] returns false and the ML Kit
 * engines refuse to run, so message text is never handed to a library that would log it.
 */
object NativeLogFloor {
    /** android/log.h: ANDROID_LOG_WARN. */
    private const val ANDROID_LOG_WARN = 5
    private const val MIN_SDK_FOR_FLOOR = 30

    @Volatile
    private var applied: Boolean? = null

    /** True once Debug and Info logging is suppressed for this whole process. */
    fun ensure(): Boolean = applied ?: synchronized(this) {
        applied ?: apply().also { applied = it }
    }

    private fun apply(): Boolean {
        if (Build.VERSION.SDK_INT < MIN_SDK_FOR_FLOOR) return false
        return try {
            val liblog = NativeLibrary.getInstance("log")
            liblog.getFunction("__android_log_set_minimum_priority").invokeInt(arrayOf<Any>(ANDROID_LOG_WARN))
            liblog.getFunction("__android_log_get_minimum_priority").invokeInt(emptyArray()) >= ANDROID_LOG_WARN
        } catch (e: UnsatisfiedLinkError) {
            false
        } catch (e: LinkageError) {
            false
        }
    }
}

/** Thrown instead of running ML Kit when [NativeLogFloor] could not be applied. */
class TranslationEngineUnavailable : IllegalStateException(
    "On-device translation is unavailable: the engine's logging of message text could not be suppressed"
)

internal fun requireLogFloor() {
    if (!NativeLogFloor.ensure()) throw TranslationEngineUnavailable()
}
