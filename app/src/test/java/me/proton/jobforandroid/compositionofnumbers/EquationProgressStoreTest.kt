package me.proton.jobforandroid.compositionofnumbers

import android.content.SharedPreferences
import me.proton.jobforandroid.compositionofnumbers.data.EquationProgressStore
import me.proton.jobforandroid.compositionofnumbers.domain.entity.EquationGameSession
import me.proton.jobforandroid.compositionofnumbers.domain.entity.EquationLevel
import me.proton.jobforandroid.compositionofnumbers.domain.entity.EquationValidator
import org.junit.Assert.*
import org.junit.Test
import java.lang.reflect.Proxy
import kotlin.random.Random

class EquationProgressStoreTest {
    private val key = EquationProgressStore.HIGHEST_UNLOCKED_KEY

    private fun session(level: EquationLevel, success: Boolean = true, finish: Boolean = true): EquationGameSession {
        val session = EquationGameSession.start(level, Random(73)).getOrThrow()
        repeat(session.settings.minimumAnswers) { index ->
            val question = requireNotNull(session.currentQuestion)
            val solution = EquationValidator.solutions(question).single()
            assertTrue(session.answer(question, solution + if (success) 0 else 1))
            if (index < session.settings.minimumAnswers - 1) session.nextQuestion(question).getOrThrow()
        }
        if (finish) session.expireTime()
        return session
    }

    @Test fun firstLaunchOnlyUnlocksTestAndDoesNotWrite() {
        val disk = MemoryPreferences()
        val store = EquationProgressStore(disk.preferences())
        assertEquals(EquationLevel.TEST, store.highestUnlocked())
        for (level in EquationLevel.values()) assertTrue(store.isUnlocked(level))
        assertTrue(disk.values.isEmpty())
        assertEquals(0, disk.commits)
    }

    @Test fun successfulFinishedSessionsUnlockAllLevelsSequentiallyAndHardIsLast() {
        val disk = MemoryPreferences()
        val store = EquationProgressStore(disk.preferences())
        for ((completed, expected) in listOf(
            EquationLevel.TEST to EquationLevel.EASY,
            EquationLevel.EASY to EquationLevel.NORMAL,
            EquationLevel.NORMAL to EquationLevel.HARD,
            EquationLevel.HARD to EquationLevel.HARD
        )) {
            assertEquals(expected, store.recordCompletion(session(completed)).getOrThrow())
            for (level in EquationLevel.values()) assertTrue(store.isUnlocked(level))
        }
        assertEquals(mapOf(key to "HARD"), disk.values)
        assertEquals(3, disk.commits)
    }

    @Test fun failedUnfinishedAndTooShortSessionsDoNotWrite() {
        val disk = MemoryPreferences()
        val store = EquationProgressStore(disk.preferences())
        val active = session(EquationLevel.TEST, finish = false)
        assertNull(active.result)
        assertEquals(EquationLevel.TEST, store.recordCompletion(active).getOrThrow())
        assertEquals(EquationLevel.TEST, store.recordCompletion(session(EquationLevel.TEST, false)).getOrThrow())
        val empty = EquationGameSession.start(EquationLevel.TEST, Random(1)).getOrThrow()
        empty.expireTime()
        assertEquals(EquationLevel.TEST, store.recordCompletion(empty).getOrThrow())
        assertEquals(0, disk.commits)
        assertTrue(disk.values.isEmpty())
        active.expireTime()
        assertEquals(EquationLevel.EASY, store.recordCompletion(active).getOrThrow())
    }

    @Test fun cannotSkipLevelsByCompletingLockedSessions() {
        val disk = MemoryPreferences()
        val store = EquationProgressStore(disk.preferences())
        for (level in listOf(EquationLevel.EASY, EquationLevel.NORMAL, EquationLevel.HARD)) {
            assertEquals(EquationLevel.TEST, store.recordCompletion(session(level)).getOrThrow())
        }
        store.recordCompletion(session(EquationLevel.TEST)).getOrThrow()
        assertEquals(EquationLevel.EASY, store.recordCompletion(session(EquationLevel.NORMAL)).getOrThrow())
        assertEquals(1, disk.commits)
    }

    @Test fun repeatedAndFailedAttemptsNeverResetOrAdvancePastTheirOwnSuccessor() {
        val disk = MemoryPreferences()
        val first = EquationProgressStore(disk.preferences())
        val replay = session(EquationLevel.TEST)
        first.recordCompletion(replay).getOrThrow()
        assertEquals(EquationLevel.EASY, first.recordCompletion(replay).getOrThrow())
        val second = EquationProgressStore(disk.preferences())
        second.recordCompletion(session(EquationLevel.EASY)).getOrThrow()
        assertEquals(EquationLevel.NORMAL, first.recordCompletion(replay).getOrThrow())
        assertEquals(EquationLevel.NORMAL, first.recordCompletion(session(EquationLevel.TEST, false)).getOrThrow())
        assertEquals(EquationLevel.NORMAL, second.highestUnlocked())
        assertEquals(2, disk.commits)
    }

    @Test fun savingAndRestoringUsesOnlyTheHighestLevelName() {
        val disk = MemoryPreferences()
        EquationProgressStore(disk.preferences()).recordCompletion(session(EquationLevel.TEST)).getOrThrow()
        // A new preferences object and new store, with only the persisted value copied.
        val restoredDisk = MemoryPreferences(disk.values.toMutableMap())
        val restored = EquationProgressStore(restoredDisk.preferences())
        assertEquals(EquationLevel.EASY, restored.highestUnlocked())
        assertTrue(restored.isUnlocked(EquationLevel.NORMAL))
        restored.recordCompletion(session(EquationLevel.EASY)).getOrThrow()
        assertEquals("NORMAL", restoredDisk.values[key])
        assertEquals("EASY", disk.values[key])
    }

    @Test fun malformedMissingAndWrongTypeValuesSafelyFallBackWithoutRepairWrites() {
        for (value in listOf(null, "", "INVALID", "hard", "3", " HARD ", 3, true, setOf("HARD"))) {
            val disk = MemoryPreferences(mutableMapOf(key to value))
            val store = EquationProgressStore(disk.preferences())
            assertEquals("value=$value", EquationLevel.TEST, store.highestUnlocked())
            assertTrue(store.isUnlocked(EquationLevel.EASY))
            assertEquals(0, disk.commits)
            store.recordCompletion(session(EquationLevel.TEST)).getOrThrow()
            assertEquals("EASY", disk.values[key])
        }
    }

    @Test fun otherCategoryKeysAreNeitherReadAsUnlocksNorModified() {
        val unrelated: Map<String, Any?> = mapOf("arithmetic_highest_level" to "HARD",
            "comparison_progress" to 99, "fractionsSession" to "saved-session")
        val disk = MemoryPreferences(unrelated.toMutableMap())
        val store = EquationProgressStore(disk.preferences())
        assertEquals(EquationLevel.TEST, store.highestUnlocked())
        store.recordCompletion(session(EquationLevel.TEST)).getOrThrow()
        unrelated.forEach { (name, value) -> assertEquals(value, disk.values[name]) }
        assertEquals(unrelated.keys + key, disk.values.keys)
    }

    @Test fun untimedCompletionRetriesFailedWritesWithoutDoubleAdvanceOrRollback() {
        for ((level, next) in listOf(
            EquationLevel.TEST to EquationLevel.EASY,
            EquationLevel.EASY to EquationLevel.NORMAL,
            EquationLevel.NORMAL to EquationLevel.HARD,
            EquationLevel.HARD to EquationLevel.HARD)) {
            val completed = EquationGameSession.start(level, Random(73),
                sessionMode = me.proton.jobforandroid.compositionofnumbers.domain.entity.EquationSessionMode.UNTIMED)
                .getOrThrow()
            repeat(5) { index ->
                val question = requireNotNull(completed.currentQuestion)
                val solution = EquationValidator.solutions(question).single()
                assertTrue(completed.answer(question, solution + if (index < 4) 0 else 1))
                if (index < 4) completed.nextQuestion(question).getOrThrow()
                else assertTrue(completed.finishFeedback(question))
            }
            val result = requireNotNull(completed.result)
            assertEquals(5, result.answeredCount)
            assertEquals(4, result.correctCount)
            assertTrue(result.isSuccess)
            val disk = MemoryPreferences(mutableMapOf<String, Any?>(key to level.name))
            val store = EquationProgressStore(disk.preferences())
            disk.failCommit = true
            val failed = store.recordCompletion(completed)
            if (level == EquationLevel.HARD) {
                assertEquals(EquationLevel.HARD, failed.getOrThrow())
                assertEquals(0, disk.commits) // HARD needs no write, even when writes would fail.
            } else {
                assertTrue(failed.isFailure)
                assertTrue(failed.exceptionOrNull() is IllegalStateException)
                assertEquals(1, disk.commits)
            }
            assertEquals(level, store.highestUnlocked())
            assertEquals(level.name, disk.values[key])
            disk.failCommit = false
            assertEquals(next, store.recordCompletion(completed).getOrThrow())
            assertEquals(next, store.highestUnlocked())
            assertEquals(next.name, disk.values[key])
            val expectedCommits = if (level == EquationLevel.HARD) 0 else 2
            assertEquals(expectedCommits, disk.commits)
            val anotherStore = EquationProgressStore(disk.preferences())
            assertEquals(next, anotherStore.recordCompletion(completed).getOrThrow())
            assertEquals(expectedCommits, disk.commits)
            // Model progress saved by a later attempt before this older result is redelivered.
            disk.values[key] = EquationLevel.HARD.name
            assertEquals(EquationLevel.HARD, anotherStore.recordCompletion(completed).getOrThrow())
            assertEquals(EquationLevel.HARD, store.highestUnlocked())
            assertEquals(expectedCommits, disk.commits)
            assertEquals(result, completed.result)
        }
    }

    @Test fun diskWriteFailureIsReportedExplicitly() {
        val disk = MemoryPreferences()
        disk.failCommit = true
        val outcome = EquationProgressStore(disk.preferences()).recordCompletion(session(EquationLevel.TEST))
        assertTrue(outcome.isFailure)
        assertTrue(outcome.exceptionOrNull() is IllegalStateException)
    }

    /** JDK proxies implement Android interfaces without executing Android stub methods.
     * This verifies the store contract, not Android's actual disk I/O or commit implementation.
     */
    private class MemoryPreferences(val values: MutableMap<String, Any?> = mutableMapOf()) {
        var commits = 0
        var failCommit = false

        fun preferences(): SharedPreferences = Proxy.newProxyInstance(
            SharedPreferences::class.java.classLoader, arrayOf(SharedPreferences::class.java)
        ) { _, method, args ->
            when (method.name) {
                "getString" -> {
                    val arguments = requireNotNull(args)
                    val value = values[arguments[0] as String]
                    if (value != null && value !is String) throw ClassCastException("Not a String")
                    value ?: arguments[1]
                }
                "edit" -> editor()
                else -> error("Unexpected SharedPreferences method: ${method.name}")
            }
        } as SharedPreferences

        private fun editor(): SharedPreferences.Editor {
            val pending = mutableMapOf<String, Any?>()
            return Proxy.newProxyInstance(
                SharedPreferences.Editor::class.java.classLoader, arrayOf(SharedPreferences.Editor::class.java)
            ) { proxy, method, args ->
                when (method.name) {
                    "putString" -> {
                        val arguments = requireNotNull(args)
                        pending[arguments[0] as String] = arguments[1]
                        proxy
                    }
                    "commit" -> {
                        commits++
                        if (!failCommit) values.putAll(pending)
                        !failCommit
                    }
                    else -> error("Unexpected Editor method: ${method.name}")
                }
            } as SharedPreferences.Editor
        }
    }
}
