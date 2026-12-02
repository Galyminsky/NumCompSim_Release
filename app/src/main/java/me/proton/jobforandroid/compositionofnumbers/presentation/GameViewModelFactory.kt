package me.proton.jobforandroid.compositionofnumbers.presentation

import android.app.Application
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.createSavedStateHandle
import androidx.lifecycle.viewmodel.CreationExtras
import me.proton.jobforandroid.compositionofnumbers.domain.entity.Level
import me.proton.jobforandroid.compositionofnumbers.domain.entity.ArithmeticSessionMode
import me.proton.jobforandroid.compositionofnumbers.data.AppSettingsStore
import me.proton.jobforandroid.compositionofnumbers.domain.entity.Question
import me.proton.jobforandroid.compositionofnumbers.domain.repository.GameRepository

class GameViewModelFactory(
    private val level: Level,
    private val application: Application,
    private val repository: GameRepository,
    private val operation: Question.Operation = Question.Operation.ADDITION
) : ViewModelProvider.Factory {
    override fun <T : ViewModel> create(modelClass: Class<T>, extras: CreationExtras): T {
        if (modelClass.isAssignableFrom(GameViewModel::class.java)) {
            val state = extras.createSavedStateHandle()
            val timed = state.get<Boolean>(AppSettingsStore.TIMER_ENABLED_ARGUMENT)
                ?: AppSettingsStore(application).isTimerEnabled()
            return checkNotNull(modelClass.cast(GameViewModel(
                application, level, operation, repository, state,
                sessionMode = if (timed) ArithmeticSessionMode.TIMED else ArithmeticSessionMode.UNTIMED
            )))
        }
        throw RuntimeException("Unknown view model class $modelClass")
    }

}
