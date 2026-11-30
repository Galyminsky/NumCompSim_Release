package me.proton.jobforandroid.compositionofnumbers.domain.usecases

import me.proton.jobforandroid.compositionofnumbers.domain.entity.Question
import me.proton.jobforandroid.compositionofnumbers.domain.entity.ArithmeticHistory
import me.proton.jobforandroid.compositionofnumbers.domain.entity.Level
import me.proton.jobforandroid.compositionofnumbers.domain.repository.GameRepository

class GenerateQuestionUseCase(
    private val repository: GameRepository
) {
    operator fun invoke(level: Level, history: ArithmeticHistory? = null): Question {
        return repository.generateQuestion(level, COUNT_OF_OPTIONS, history)
    }
    fun generateSubtraction(level: Level, history: ArithmeticHistory? = null): Question {
        return repository.generateSubtractionQuestion(level, COUNT_OF_OPTIONS, history)
    }
    fun generateMultiplication(level: Level, history: ArithmeticHistory? = null): Question {
        return repository.generateMultiplicationQuestion(level, COUNT_OF_OPTIONS, history)
    }
    fun generateDivision(level: Level, history: ArithmeticHistory? = null): Question {
        return repository.generateDivisionQuestion(level, COUNT_OF_OPTIONS, history)
    }
    private companion object {
        private const val COUNT_OF_OPTIONS = 6
    }
}

