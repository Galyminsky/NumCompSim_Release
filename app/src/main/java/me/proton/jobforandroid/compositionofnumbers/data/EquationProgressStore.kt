package me.proton.jobforandroid.compositionofnumbers.data

import android.content.Context
import android.content.SharedPreferences
import me.proton.jobforandroid.compositionofnumbers.domain.entity.EquationGameSession
import me.proton.jobforandroid.compositionofnumbers.domain.entity.EquationLevel

/** Stores only the highest unlocked level; availability is derived, never stored per level. */
class EquationProgressStore(private val preferences: SharedPreferences) {
    constructor(context: Context) : this(
        context.applicationContext.getSharedPreferences(PREFERENCES_NAME, Context.MODE_PRIVATE)
    )

    fun highestUnlocked(): EquationLevel = synchronized(lock) { readHighest() }

    fun isUnlocked(level: EquationLevel): Boolean = level.ordinal <= highestUnlocked().ordinal

    /** Only a real finished session can deliver progress; an arbitrary Result is not accepted.
     * Replayed results and older unlocked levels cannot decrease progress or skip a locked level.
     */
    fun recordCompletion(session: EquationGameSession): Result<EquationLevel> = synchronized(lock) {
        val highest = readHighest()
        val result = session.result ?: return@synchronized Result.success(highest)
        if (session.state != EquationGameSession.State.FINISHED || !result.isSuccess ||
            result.level.ordinal > highest.ordinal) {
            return@synchronized Result.success(highest)
        }
        val next = when (result.level) {
            EquationLevel.TEST -> EquationLevel.EASY
            EquationLevel.EASY -> EquationLevel.NORMAL
            EquationLevel.NORMAL -> EquationLevel.HARD
            EquationLevel.HARD -> EquationLevel.HARD
        }
        if (next.ordinal <= highest.ordinal) return@synchronized Result.success(highest)
        // commit reports disk persistence failure; apply cannot confirm a successful write.
        if (preferences.edit().putString(HIGHEST_UNLOCKED_KEY, next.name).commit()) {
            Result.success(next)
        } else {
            Result.failure(IllegalStateException("Could not persist equations unlock progress"))
        }
    }

    private fun readHighest(): EquationLevel {
        val saved = try {
            preferences.getString(HIGHEST_UNLOCKED_KEY, null)
        } catch (_: ClassCastException) {
            null // A value with the wrong preference type must not crash or unlock levels.
        }
        return EquationLevel.values().firstOrNull { it.name == saved } ?: EquationLevel.TEST
    }

    companion object {
        private const val PREFERENCES_NAME = "equations_progress"
        internal const val HIGHEST_UNLOCKED_KEY = "equations_highest_unlocked_level"
        // Read/modify/write is serialized across store instances in this process.
        private val lock = Any()
    }
}
