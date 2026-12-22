package hu.ulpifex.setapont.ui

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import hu.ulpifex.setapont.Graph
import hu.ulpifex.setapont.Permissions
import hu.ulpifex.setapont.core.Achievement
import hu.ulpifex.setapont.core.DayRecord
import hu.ulpifex.setapont.core.Days
import hu.ulpifex.setapont.core.StepMath
import hu.ulpifex.setapont.core.Stats
import hu.ulpifex.setapont.data.Repository
import hu.ulpifex.setapont.data.Settings
import hu.ulpifex.setapont.steps.StepService
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.mapLatest
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

/** Everything the screens show, loaded together after every change. */
data class UiState(
    val settings: Settings,
    val today: Long,
    val todayRecord: DayRecord,
    val balance: Int,
    val stepsToNextPoint: Int,
    val days: List<DayRecord>,
    val history: List<Repository.LedgerEntry>,
    val streak: Int,
    val bestStreak: Int,
    val achievements: List<Achievement>,
    val hasStepCounter: Boolean,
    val hasAccelerometer: Boolean,
    val activityAllowed: Boolean,
    val notificationsAllowed: Boolean,
    val serviceRunning: Boolean,
    val debuggable: Boolean,
)

@OptIn(ExperimentalCoroutinesApi::class)
class AppViewModel(app: Application) : AndroidViewModel(app) {
    private val graph = Graph.of(app)
    private val poke = MutableStateFlow(0)

    val state: StateFlow<UiState?> = combine(graph.repository.changes, poke) { _, _ -> }
        .mapLatest { load() }
        .flowOn(Dispatchers.IO)
        .stateIn(viewModelScope, SharingStarted.Eagerly, null)

    /** Reloads (after returning to the app: permissions, the date or the service may have changed). */
    fun refresh() {
        poke.value++
    }

    private fun load(): UiState {
        val repo = graph.repository
        val now = System.currentTimeMillis()
        val today = Days.epochDay(now)
        val settings = repo.settings()
        val days = repo.allDays()
        val todayRecord = days.firstOrNull { it.day == today } ?: DayRecord(today, 0, settings.dailyGoal, false)
        val context = getApplication<Application>()
        return UiState(
            settings = settings,
            today = today,
            todayRecord = todayRecord,
            balance = repo.balance(),
            stepsToNextPoint = StepMath.stepsToNextPoint(repo.carriedSteps(), settings.stepsPerPoint),
            days = days,
            history = repo.history(),
            streak = Stats.currentStreak(days, today),
            bestStreak = Stats.bestStreak(days),
            achievements = Stats.achievements(days),
            hasStepCounter = graph.stepCounter.available,
            hasAccelerometer = graph.accelerometer.available,
            activityAllowed = Permissions.activity(context),
            notificationsAllowed = Permissions.notifications(context),
            serviceRunning = StepService.running,
            debuggable = graph.debuggable,
        )
    }

    fun updateSettings(change: (Settings) -> Settings) {
        viewModelScope.launch(Dispatchers.IO) {
            val result = graph.repository.updateSettings(System.currentTimeMillis(), change)
            graph.recorder.afterGoalChange(result)
            // Switching the accelerometer counting (or its vehicle filter) restarts the service with the new choice.
            val s = graph.repository.settings()
            if (!graph.stepCounter.available) {
                StepService.stop(getApplication())
                if (s.accelerometerFallback) StepService.start(getApplication())
            }
            refresh()
        }
    }

    fun gift(points: Int) {
        viewModelScope.launch(Dispatchers.IO) { graph.repository.gift(points, System.currentTimeMillis()) }
    }

    /** After the first-start explanation and the permission questions. */
    fun finishOnboarding() {
        viewModelScope.launch(Dispatchers.IO) {
            graph.repository.updateSettings(System.currentTimeMillis()) { it.copy(onboarded = true) }
            StepService.start(getApplication())
            refresh()
        }
    }
}
