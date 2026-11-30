package me.proton.jobforandroid.compositionofnumbers.domain.repository

import me.proton.jobforandroid.compositionofnumbers.domain.entity.GameSettings
import me.proton.jobforandroid.compositionofnumbers.domain.entity.Level
import me.proton.jobforandroid.compositionofnumbers.domain.entity.Question
import me.proton.jobforandroid.compositionofnumbers.domain.entity.ArithmeticHistory

interface GameRepository {
    fun generateQuestion(
        level: Level,
        countOfOptions: Int,
        history: ArithmeticHistory? = null
    ): Question
    fun generateSubtractionQuestion(
        level: Level,
        countOfOptions: Int,
        history: ArithmeticHistory? = null
    ): Question
    fun generateMultiplicationQuestion(level: Level, countOfOptions: Int, history: ArithmeticHistory? = null): Question
    fun generateDivisionQuestion(level: Level, countOfOptions: Int, history: ArithmeticHistory? = null): Question
    fun getGameSettings(level: Level): GameSettings
}
