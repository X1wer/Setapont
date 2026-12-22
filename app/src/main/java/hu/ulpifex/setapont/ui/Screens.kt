package hu.ulpifex.setapont.ui

import android.Manifest
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings as SystemSettings
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import hu.ulpifex.setapont.BuildInfo
import hu.ulpifex.setapont.DebugMenu
import hu.ulpifex.setapont.R
import hu.ulpifex.setapont.core.Achievement
import hu.ulpifex.setapont.core.AchievementKind
import hu.ulpifex.setapont.core.DayRecord
import hu.ulpifex.setapont.core.Stats
import hu.ulpifex.setapont.data.Repository
import hu.ulpifex.setapont.data.Settings
import hu.ulpifex.setapont.points.TrustedCallers

enum class Screen { HOME, CHART, ACHIEVEMENTS, POINTS, SETTINGS }

@Composable
fun AppScreens(state: UiState, vm: AppViewModel, onPermissionsAnswered: () -> Unit) {
    var screen by rememberSaveable { mutableStateOf(Screen.HOME) }
    BackHandler(enabled = screen != Screen.HOME) { screen = Screen.HOME }
    val scroll = rememberScrollState()
    // Every screen starts at its top.
    LaunchedEffect(screen) { scroll.scrollTo(0) }
    Column(
        Modifier
            .fillMaxSize()
            .safeDrawingPadding()
            .verticalScroll(scroll)
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        if (!state.settings.onboarded) {
            Onboarding(onPermissionsAnswered)
            return@Column
        }
        val back = { screen = Screen.HOME }
        when (screen) {
            Screen.HOME -> Home(state, onOpen = { screen = it }, onPermissionsAnswered = onPermissionsAnswered)
            Screen.CHART -> ChartScreen(state, back)
            Screen.ACHIEVEMENTS -> AchievementsScreen(state, back)
            Screen.POINTS -> PointsScreen(state, back)
            Screen.SETTINGS -> SettingsScreen(state, vm, back)
        }
    }
}

// ---------------------------------------------------------------- first start

private fun neededPermissions(): Array<String> = buildList {
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) add(Manifest.permission.ACTIVITY_RECOGNITION)
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) add(Manifest.permission.POST_NOTIFICATIONS)
}.toTypedArray()

@Composable
private fun Onboarding(onPermissionsAnswered: () -> Unit) {
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { onPermissionsAnswered() }
    Text(stringResource(R.string.welcome_title), style = MaterialTheme.typography.headlineMedium, modifier = Modifier.semantics { heading() })
    Section {
        Text(stringResource(R.string.welcome_1), style = MaterialTheme.typography.bodyLarge)
        Text(stringResource(R.string.welcome_2), style = MaterialTheme.typography.bodyLarge)
        Text(stringResource(R.string.welcome_3), style = MaterialTheme.typography.bodyLarge)
    }
    BigButton(stringResource(R.string.welcome_start)) {
        val needed = neededPermissions()
        if (needed.isEmpty()) onPermissionsAnswered() else launcher.launch(needed)
    }
}

// ---------------------------------------------------------------- home

@Composable
private fun Home(state: UiState, onOpen: (Screen) -> Unit, onPermissionsAnswered: () -> Unit) {
    val context = LocalContext.current
    val res = LocalResources.current
    val s = state.settings
    val today = state.todayRecord
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text(
            stringResource(R.string.app_name),
            style = MaterialTheme.typography.headlineMedium,
            modifier = Modifier.weight(1f).semantics { heading() },
        )
        OutlineButton(stringResource(R.string.settings)) { onOpen(Screen.SETTINGS) }
    }

    PermissionWarnings(state, onPermissionsAnswered)

    Section(stringResource(R.string.today)) {
        Text(
            Format.number(context, today.steps),
            style = MaterialTheme.typography.displayLarge,
            modifier = Modifier.semantics {
                contentDescription = res.getQuantityString(R.plurals.steps_today_cd, today.steps, Format.number(context, today.steps))
            },
        )
        Text(stringResource(R.string.steps_word), style = MaterialTheme.typography.titleMedium, modifier = Modifier.clearAndSetSemantics {})
        GoalBar(today.steps, today.goal)
        if (today.reached) {
            Text(stringResource(R.string.goal_reached_today), style = MaterialTheme.typography.titleMedium, color = LocalExtra.current.good)
        } else {
            Text(
                stringResource(R.string.goal_left, Format.number(context, (today.goal - today.steps).coerceAtLeast(0)), Format.number(context, today.goal)),
                style = MaterialTheme.typography.bodyLarge,
            )
        }
        Text(
            stringResource(R.string.distance_about, Format.km(context, Stats.distanceMetres(today.steps.toLong(), s.stepLengthCm))),
            style = MaterialTheme.typography.bodyLarge,
        )
    }

    Section(stringResource(R.string.your_points)) {
        Text(
            Format.number(context, state.balance),
            style = MaterialTheme.typography.displayLarge,
            modifier = Modifier.semantics {
                contentDescription = res.getQuantityString(R.plurals.points_cd, state.balance, state.balance)
            },
        )
        Text(stringResource(R.string.next_point_in, Format.number(context, state.stepsToNextPoint)), style = MaterialTheme.typography.bodyLarge)
        Text(
            pluralStringResource(R.plurals.point_opens_levels, s.levelsPerPoint, s.levelsPerPoint),
            style = MaterialTheme.typography.bodyLarge,
        )
    }

    Section(stringResource(R.string.streak)) {
        Text(
            when {
                state.streak > 1 -> pluralStringResource(R.plurals.streak_days, state.streak, state.streak)
                state.streak == 1 -> stringResource(R.string.streak_one)
                else -> stringResource(R.string.streak_none)
            },
            style = MaterialTheme.typography.titleMedium,
        )
    }

    BigButton(stringResource(R.string.chart)) { onOpen(Screen.CHART) }
    BigButton(stringResource(R.string.achievements)) { onOpen(Screen.ACHIEVEMENTS) }
    BigButton(stringResource(R.string.my_points)) { onOpen(Screen.POINTS) }
}

@Composable
private fun PermissionWarnings(state: UiState, onPermissionsAnswered: () -> Unit) {
    val context = LocalContext.current
    var asked by remember { mutableStateOf(false) }
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
        asked = true
        onPermissionsAnswered()
    }
    when {
        !state.activityAllowed -> Warning(
            stringResource(R.string.warn_permission),
            if (asked) stringResource(R.string.open_app_settings) else stringResource(R.string.grant_permission),
        ) {
            if (asked) openAppSettings(context) else launcher.launch(neededPermissions())
        }
        !state.hasStepCounter && !state.hasAccelerometer -> Warning(stringResource(R.string.warn_no_sensor), null) {}
        !state.hasStepCounter && !state.settings.accelerometerFallback -> Warning(stringResource(R.string.warn_fallback_off), null) {}
    }
}

private fun openAppSettings(context: Context) {
    context.startActivity(
        Intent(SystemSettings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", context.packageName, null))
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    )
}

@Composable
private fun Warning(text: String, button: String?, onClick: () -> Unit) {
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(18.dp),
        color = MaterialTheme.colorScheme.background,
        border = BorderStroke(4.dp, MaterialTheme.colorScheme.error),
    ) {
        Column(Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text(text, style = MaterialTheme.typography.titleMedium)
            if (button != null) BigButton(button, onClick = onClick)
        }
    }
}

/** A thick progress bar towards the daily goal. */
@Composable
private fun GoalBar(steps: Int, goal: Int) {
    val extra = LocalExtra.current
    val fraction = if (goal <= 0) 1f else (steps.toFloat() / goal).coerceIn(0f, 1f)
    val percent = (fraction * 100).toInt()
    val label = pluralStringResource(R.plurals.goal_progress_cd, percent, percent)
    Box(
        Modifier
            .fillMaxWidth()
            .height(30.dp)
            .border(3.dp, MaterialTheme.colorScheme.onSurface, RoundedCornerShape(15.dp))
            .padding(3.dp)
            .background(extra.barTrack, RoundedCornerShape(12.dp))
            .semantics { contentDescription = label }
    ) {
        Box(
            Modifier
                .fillMaxWidth(fraction)
                .fillMaxHeight()
                .background(if (fraction >= 1f) extra.good else extra.bar, RoundedCornerShape(12.dp))
        )
    }
}

// ---------------------------------------------------------------- chart

@Composable
private fun ChartScreen(state: UiState, onBack: () -> Unit) {
    val context = LocalContext.current
    val res = LocalResources.current
    var span by rememberSaveable { mutableIntStateOf(7) }
    ScreenTitle(stringResource(R.string.chart), stringResource(R.string.back), onBack)
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        OutlineButton(stringResource(R.string.days_7), Modifier.weight(1f), selected = span == 7) { span = 7 }
        OutlineButton(stringResource(R.string.days_30), Modifier.weight(1f), selected = span == 30) { span = 30 }
    }
    val days = Stats.lastDays(state.days, state.today, span, state.settings.dailyGoal)
    val description = days.joinToString("; ") { d ->
        res.getString(R.string.chart_day_cd, Format.weekday(context, d.day), Format.date(context, d.day), Format.number(context, d.steps))
    }
    Section {
        BarChart(days, Modifier.semantics { contentDescription = res.getString(R.string.chart_cd, description) })
        if (span == 7) {
            Row(Modifier.fillMaxWidth().clearAndSetSemantics {}) {
                for (d in days) {
                    Text(
                        Format.weekdayShort(context, d.day),
                        modifier = Modifier.weight(1f),
                        textAlign = TextAlign.Center,
                        style = MaterialTheme.typography.bodyMedium,
                        fontWeight = if (d.day == state.today) FontWeight.Bold else FontWeight.Normal,
                    )
                }
            }
        } else {
            Row(Modifier.fillMaxWidth().clearAndSetSemantics {}) {
                Text(Format.date(context, days.first().day), style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
                Text(Format.date(context, days.last().day), style = MaterialTheme.typography.bodyMedium)
            }
        }
        Text(stringResource(R.string.chart_goal_line), style = MaterialTheme.typography.bodyMedium)
    }
    val sum = Stats.summary(days)
    Section(stringResource(R.string.summary)) {
        Text(stringResource(R.string.summary_total, Format.number(context, sum.total)), style = MaterialTheme.typography.bodyLarge)
        Text(stringResource(R.string.summary_average, Format.number(context, sum.average)), style = MaterialTheme.typography.bodyLarge)
        val best = sum.best
        if (best != null) {
            Text(
                stringResource(R.string.summary_best, Format.date(context, best.day), Format.number(context, best.steps)),
                style = MaterialTheme.typography.bodyLarge,
            )
        }
        Text(pluralStringResource(R.plurals.summary_goal_days, sum.goalDays, sum.goalDays), style = MaterialTheme.typography.bodyLarge)
    }
    if (span == 7) {
        Section(stringResource(R.string.by_day)) {
            for (d in days.reversed()) {
                DayRow(d, state.today)
                HorizontalDivider(thickness = 2.dp, color = MaterialTheme.colorScheme.outline)
            }
        }
    }
}

@Composable
private fun DayRow(d: DayRecord, today: Long) {
    val context = LocalContext.current
    val name = when (d.day) {
        today -> stringResource(R.string.today)
        today - 1 -> stringResource(R.string.yesterday)
        else -> Format.weekday(context, d.day)
    }
    Row(Modifier.fillMaxWidth().padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(name, style = MaterialTheme.typography.titleMedium)
            Text(Format.date(context, d.day), style = MaterialTheme.typography.bodyMedium)
        }
        Column(horizontalAlignment = Alignment.End) {
            Text(
                pluralStringResource(R.plurals.steps_n, d.steps, Format.number(context, d.steps)),
                style = MaterialTheme.typography.titleMedium,
            )
            if (d.reached) Text(stringResource(R.string.goal_reached_short), color = LocalExtra.current.good, style = MaterialTheme.typography.bodyMedium)
        }
    }
}

@Composable
private fun BarChart(days: List<DayRecord>, modifier: Modifier = Modifier) {
    val extra = LocalExtra.current
    val line = MaterialTheme.colorScheme.onSurface
    val maxSteps = maxOf(days.maxOfOrNull { it.steps } ?: 0, days.maxOfOrNull { it.goal } ?: 0, 1)
    Canvas(modifier.fillMaxWidth().height(240.dp)) {
        val slot = size.width / days.size
        val barWidth = slot * if (days.size > 10) 0.7f else 0.6f
        for ((i, d) in days.withIndex()) {
            val h = size.height * d.steps / maxSteps
            if (h <= 0f) continue
            drawRoundRect(
                color = if (d.reached) extra.good else extra.bar,
                topLeft = Offset(i * slot + (slot - barWidth) / 2, size.height - h),
                size = Size(barWidth, h),
                cornerRadius = CornerRadius(6f, 6f),
            )
        }
        // The daily goal as a dashed line (the goal of the last day).
        val goal = days.lastOrNull()?.goal ?: 0
        if (goal > 0) {
            val y = size.height - size.height * goal / maxSteps
            drawLine(line, Offset(0f, y), Offset(size.width, y), strokeWidth = 5f, pathEffect = PathEffect.dashPathEffect(floatArrayOf(24f, 16f)))
        }
        drawLine(line, Offset(0f, size.height), Offset(size.width, size.height), strokeWidth = 4f)
    }
}

// ---------------------------------------------------------------- achievements

@Composable
private fun AchievementsScreen(state: UiState, onBack: () -> Unit) {
    val context = LocalContext.current
    ScreenTitle(stringResource(R.string.achievements), stringResource(R.string.back), onBack)
    Section(stringResource(R.string.streak)) {
        Text(pluralStringResource(R.plurals.streak_now, state.streak, state.streak), style = MaterialTheme.typography.titleMedium)
        Text(pluralStringResource(R.plurals.streak_best, state.bestStreak, state.bestStreak), style = MaterialTheme.typography.bodyLarge)
        val goalDays = state.days.count { it.reached }
        Text(pluralStringResource(R.plurals.summary_goal_days, goalDays, goalDays), style = MaterialTheme.typography.bodyLarge)
    }
    val reached = state.achievements.filter { it.reached }
    val open = state.achievements.filter { !it.reached }
    Section(stringResource(R.string.achievements_done, reached.size, state.achievements.size)) {
        if (reached.isEmpty()) Text(stringResource(R.string.achievements_none), style = MaterialTheme.typography.bodyLarge)
        for (a in reached) AchievementRow(a, context)
    }
    if (open.isNotEmpty()) {
        Section(stringResource(R.string.achievements_next)) {
            for (a in open) AchievementRow(a, context)
        }
    }
}

@Composable
private fun AchievementRow(a: Achievement, context: Context) {
    val extra = LocalExtra.current
    val (title, desc) = achievementText(context, a.kind)
    val detail = if (a.reached) {
        stringResource(R.string.achievement_reached_on, Format.date(context, a.reachedDay!!))
    } else {
        stringResource(R.string.achievement_progress, Format.number(context, a.progress), Format.number(context, a.kind.target))
    }
    Row(
        Modifier.fillMaxWidth().padding(vertical = 6.dp).semantics(mergeDescendants = true) {},
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        Box(
            Modifier
                .size(48.dp)
                .background(if (a.reached) extra.good else MaterialTheme.colorScheme.surfaceVariant, RoundedCornerShape(24.dp))
                .border(3.dp, MaterialTheme.colorScheme.outline, RoundedCornerShape(24.dp)),
            contentAlignment = Alignment.Center,
        ) {
            Text(
                if (a.reached) "✓" else "",
                style = MaterialTheme.typography.titleLarge,
                color = MaterialTheme.colorScheme.background,
                modifier = Modifier.clearAndSetSemantics {},
            )
        }
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.titleMedium)
            Text(desc, style = MaterialTheme.typography.bodyMedium)
            Text(detail, style = MaterialTheme.typography.bodyMedium, color = if (a.reached) extra.good else MaterialTheme.colorScheme.onSurface)
        }
    }
}

private fun achievementText(context: Context, kind: AchievementKind): Pair<String, String> {
    val n = { v: Int -> Format.number(context, v) }
    val r = context.resources
    return when (kind) {
        AchievementKind.FIRST_GOAL -> context.getString(R.string.ach_first_goal) to context.getString(R.string.ach_first_goal_desc)
        AchievementKind.GOALS_10, AchievementKind.GOALS_50, AchievementKind.GOALS_100 ->
            r.getQuantityString(R.plurals.ach_goals, kind.target, kind.target) to context.getString(R.string.ach_goals_desc, n(kind.target))
        AchievementKind.STREAK_3, AchievementKind.STREAK_7, AchievementKind.STREAK_14, AchievementKind.STREAK_30 ->
            r.getQuantityString(R.plurals.ach_streak, kind.target, kind.target) to context.getString(R.string.ach_streak_desc, n(kind.target))
        AchievementKind.DAY_5000, AchievementKind.DAY_10000 ->
            context.getString(R.string.ach_day, n(kind.target)) to context.getString(R.string.ach_day_desc, n(kind.target))
        else -> context.getString(R.string.ach_total, n(kind.target)) to context.getString(R.string.ach_total_desc, n(kind.target))
    }
}

// ---------------------------------------------------------------- points

@Composable
private fun PointsScreen(state: UiState, onBack: () -> Unit) {
    val context = LocalContext.current
    val res = LocalResources.current
    val s = state.settings
    ScreenTitle(stringResource(R.string.my_points), stringResource(R.string.back), onBack)
    Section(stringResource(R.string.your_points)) {
        Text(
            Format.number(context, state.balance),
            style = MaterialTheme.typography.displayLarge,
            modifier = Modifier.semantics { contentDescription = res.getQuantityString(R.plurals.points_cd, state.balance, state.balance) },
        )
        Text(stringResource(R.string.next_point_in, Format.number(context, state.stepsToNextPoint)), style = MaterialTheme.typography.bodyLarge)
    }
    Section(stringResource(R.string.how_to_earn)) {
        Text(stringResource(R.string.earn_steps, Format.number(context, s.stepsPerPoint)), style = MaterialTheme.typography.bodyLarge)
        if (s.goalBonus > 0) {
            Text(pluralStringResource(R.plurals.earn_goal, s.goalBonus, s.goalBonus), style = MaterialTheme.typography.bodyLarge)
        }
    }
    Section(stringResource(R.string.how_to_spend)) {
        Text(pluralStringResource(R.plurals.spend_levels, s.levelsPerPoint, s.levelsPerPoint), style = MaterialTheme.typography.bodyLarge)
        Text(stringResource(R.string.spend_free), style = MaterialTheme.typography.bodyLarge)
        for (game in TrustedCallers.RELEASE) {
            val launch = remember(game.packageName) { context.packageManager.getLaunchIntentForPackage(game.packageName) }
            if (launch != null) BigButton(stringResource(R.string.open_game, game.name)) { context.startActivity(launch) }
        }
    }
    Section(stringResource(R.string.history)) {
        if (state.history.isEmpty()) Text(stringResource(R.string.history_empty), style = MaterialTheme.typography.bodyLarge)
        for (e in state.history) {
            HistoryRow(e, state.today)
            HorizontalDivider(thickness = 2.dp, color = MaterialTheme.colorScheme.outline)
        }
    }
}

@Composable
private fun HistoryRow(e: Repository.LedgerEntry, today: Long) {
    val context = LocalContext.current
    val res = LocalResources.current
    val extra = LocalExtra.current
    val what = when (e.kind) {
        Repository.Kind.STEPS -> stringResource(R.string.hist_steps)
        Repository.Kind.GOAL_BONUS -> stringResource(R.string.hist_goal)
        Repository.Kind.GIFT -> stringResource(R.string.hist_gift)
        Repository.Kind.SPEND_LEVELS -> {
            val first = e.firstLevel ?: 0
            val last = first + (e.levels ?: 1) - 1
            stringResource(R.string.hist_levels, TrustedCallers.nameOf(e.game) ?: (e.game ?: "?"), first, last)
        }
    }
    val dayName = when (e.day) {
        today -> stringResource(R.string.today)
        today - 1 -> stringResource(R.string.yesterday)
        else -> Format.date(context, e.day)
    }
    val whenText = if (e.kind == Repository.Kind.STEPS || e.kind == Repository.Kind.GOAL_BONUS) dayName
    else "$dayName, ${Format.time(context, e.timeMs)}"
    val amount = if (e.amount > 0) "+${e.amount}" else "−${-e.amount}"
    val amountCd = res.getQuantityString(
        if (e.amount > 0) R.plurals.hist_plus_cd else R.plurals.hist_minus_cd, kotlin.math.abs(e.amount), kotlin.math.abs(e.amount),
    )
    Row(
        Modifier.fillMaxWidth().padding(vertical = 4.dp).semantics(mergeDescendants = true) {},
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(what, style = MaterialTheme.typography.titleMedium)
            Text(whenText, style = MaterialTheme.typography.bodyMedium)
        }
        Spacer(Modifier.width(12.dp))
        Text(
            amount,
            style = MaterialTheme.typography.titleLarge,
            color = if (e.amount > 0) extra.good else extra.bad,
            modifier = Modifier.semantics { contentDescription = amountCd },
        )
    }
}

// ---------------------------------------------------------------- settings

@Composable
private fun SettingsScreen(state: UiState, vm: AppViewModel, onBack: () -> Unit) {
    val context = LocalContext.current
    val s = state.settings
    var giftOpen by remember { mutableStateOf(false) }
    ScreenTitle(stringResource(R.string.settings), stringResource(R.string.back), onBack)

    Section(stringResource(R.string.set_goal)) {
        Stepper(
            value = pluralStringResource(R.plurals.steps_n, s.dailyGoal, Format.number(context, s.dailyGoal)),
            minusCd = stringResource(R.string.set_goal_less), plusCd = stringResource(R.string.set_goal_more),
            canMinus = s.dailyGoal > Settings.GOAL_RANGE.first, canPlus = s.dailyGoal < Settings.GOAL_RANGE.last,
            onMinus = { vm.updateSettings { it.copy(dailyGoal = (it.dailyGoal - 500).coerceIn(Settings.GOAL_RANGE)) } },
            onPlus = { vm.updateSettings { it.copy(dailyGoal = (it.dailyGoal + 500).coerceIn(Settings.GOAL_RANGE)) } },
        )
    }
    Section(stringResource(R.string.set_text_size)) {
        // One under the other: side by side the words would break at the larger sizes.
        val labels = listOf(R.string.size_normal, R.string.size_large, R.string.size_largest)
        for ((i, l) in labels.withIndex()) {
            OutlineButton(stringResource(l), Modifier.fillMaxWidth(), selected = s.textSize == i) { vm.updateSettings { it.copy(textSize = i) } }
        }
    }
    Section(stringResource(R.string.set_colors)) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlineButton(stringResource(R.string.colors_light), Modifier.weight(1f), selected = !s.darkTheme) { vm.updateSettings { it.copy(darkTheme = false) } }
            OutlineButton(stringResource(R.string.colors_dark), Modifier.weight(1f), selected = s.darkTheme) { vm.updateSettings { it.copy(darkTheme = true) } }
        }
    }
    Section {
        SwitchRow(stringResource(R.string.set_notify_goal), s.notifyGoal) { v -> vm.updateSettings { it.copy(notifyGoal = v) } }
        if (!state.notificationsAllowed) {
            Text(stringResource(R.string.notifications_off), style = MaterialTheme.typography.bodyMedium)
            OutlineButton(stringResource(R.string.open_app_settings), Modifier.fillMaxWidth()) { openAppSettings(context) }
        }
    }
    Section(stringResource(R.string.set_step_length)) {
        Stepper(
            value = stringResource(R.string.cm, s.stepLengthCm),
            minusCd = stringResource(R.string.set_step_length_less), plusCd = stringResource(R.string.set_step_length_more),
            canMinus = s.stepLengthCm > Settings.STEP_LENGTH_RANGE.first, canPlus = s.stepLengthCm < Settings.STEP_LENGTH_RANGE.last,
            onMinus = { vm.updateSettings { it.copy(stepLengthCm = (it.stepLengthCm - 5).coerceIn(Settings.STEP_LENGTH_RANGE)) } },
            onPlus = { vm.updateSettings { it.copy(stepLengthCm = (it.stepLengthCm + 5).coerceIn(Settings.STEP_LENGTH_RANGE)) } },
        )
    }
    Section(stringResource(R.string.set_vehicle_title)) {
        Text(stringResource(R.string.set_vehicle_desc), style = MaterialTheme.typography.bodyMedium)
        SwitchRow(stringResource(R.string.set_vehicle_switch), s.vehicleFilter) { v -> vm.updateSettings { it.copy(vehicleFilter = v) } }
    }
    if (!state.hasStepCounter) {
        Section(stringResource(R.string.set_fallback)) {
            Text(stringResource(R.string.set_fallback_desc), style = MaterialTheme.typography.bodyMedium)
            SwitchRow(stringResource(R.string.set_fallback_switch), s.accelerometerFallback) { v -> vm.updateSettings { it.copy(accelerometerFallback = v) } }
        }
    }
    Section(stringResource(R.string.set_rules)) {
        Text(stringResource(R.string.set_rules_desc), style = MaterialTheme.typography.bodyMedium)
        Text(stringResource(R.string.rule_steps_per_point), style = MaterialTheme.typography.titleMedium)
        Stepper(
            value = pluralStringResource(R.plurals.steps_n, s.stepsPerPoint, Format.number(context, s.stepsPerPoint)),
            minusCd = stringResource(R.string.less), plusCd = stringResource(R.string.more),
            canMinus = s.stepsPerPoint > Settings.STEPS_PER_POINT_RANGE.first, canPlus = s.stepsPerPoint < Settings.STEPS_PER_POINT_RANGE.last,
            onMinus = { vm.updateSettings { it.copy(stepsPerPoint = (it.stepsPerPoint - 100).coerceIn(Settings.STEPS_PER_POINT_RANGE)) } },
            onPlus = { vm.updateSettings { it.copy(stepsPerPoint = (it.stepsPerPoint + 100).coerceIn(Settings.STEPS_PER_POINT_RANGE)) } },
        )
        Text(stringResource(R.string.rule_levels_per_point), style = MaterialTheme.typography.titleMedium)
        Stepper(
            value = pluralStringResource(R.plurals.levels_n, s.levelsPerPoint, s.levelsPerPoint),
            minusCd = stringResource(R.string.less), plusCd = stringResource(R.string.more),
            canMinus = s.levelsPerPoint > Settings.LEVELS_PER_POINT_RANGE.first, canPlus = s.levelsPerPoint < Settings.LEVELS_PER_POINT_RANGE.last,
            onMinus = { vm.updateSettings { it.copy(levelsPerPoint = (it.levelsPerPoint - 1).coerceIn(Settings.LEVELS_PER_POINT_RANGE)) } },
            onPlus = { vm.updateSettings { it.copy(levelsPerPoint = (it.levelsPerPoint + 1).coerceIn(Settings.LEVELS_PER_POINT_RANGE)) } },
        )
        Text(stringResource(R.string.rule_goal_bonus), style = MaterialTheme.typography.titleMedium)
        Stepper(
            value = pluralStringResource(R.plurals.points_n, s.goalBonus, s.goalBonus),
            minusCd = stringResource(R.string.less), plusCd = stringResource(R.string.more),
            canMinus = s.goalBonus > Settings.GOAL_BONUS_RANGE.first, canPlus = s.goalBonus < Settings.GOAL_BONUS_RANGE.last,
            onMinus = { vm.updateSettings { it.copy(goalBonus = (it.goalBonus - 1).coerceIn(Settings.GOAL_BONUS_RANGE)) } },
            onPlus = { vm.updateSettings { it.copy(goalBonus = (it.goalBonus + 1).coerceIn(Settings.GOAL_BONUS_RANGE)) } },
        )
        OutlineButton(stringResource(R.string.gift_button), Modifier.fillMaxWidth()) { giftOpen = true }
    }
    Section(stringResource(R.string.about)) {
        Text(
            stringResource(if (state.hasStepCounter) R.string.sensor_counter else if (state.hasAccelerometer) R.string.sensor_accelerometer else R.string.sensor_none),
            style = MaterialTheme.typography.bodyLarge,
        )
        Text(stringResource(if (state.serviceRunning) R.string.service_running else R.string.service_stopped), style = MaterialTheme.typography.bodyLarge)
        Text(stringResource(R.string.about_text), style = MaterialTheme.typography.bodyMedium)
        Text(stringResource(R.string.version, BuildInfo.versionName(context)), style = MaterialTheme.typography.bodyMedium)
    }
    DebugMenu.Section(state.debuggable)

    if (giftOpen) GiftDialog(onDismiss = { giftOpen = false }) { n ->
        giftOpen = false
        vm.gift(n)
    }
}

@Composable
private fun GiftDialog(onDismiss: () -> Unit, onGive: (Int) -> Unit) {
    var n by rememberSaveable { mutableIntStateOf(1) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.gift_title), style = MaterialTheme.typography.titleLarge) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(stringResource(R.string.gift_desc), style = MaterialTheme.typography.bodyLarge)
                Stepper(
                    value = pluralStringResource(R.plurals.points_n, n, n),
                    minusCd = stringResource(R.string.less), plusCd = stringResource(R.string.more),
                    canMinus = n > 1, canPlus = n < 20,
                    onMinus = { n = (n - 1).coerceAtLeast(1) }, onPlus = { n = (n + 1).coerceAtMost(20) },
                )
            }
        },
        confirmButton = {
            TextButton(onClick = { onGive(n) }, modifier = Modifier.heightIn(min = 56.dp)) {
                Text(pluralStringResource(R.plurals.gift_give, n, n), style = MaterialTheme.typography.labelLarge)
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss, modifier = Modifier.heightIn(min = 56.dp)) {
                Text(stringResource(R.string.cancel), style = MaterialTheme.typography.labelLarge)
            }
        },
    )
}

/** − value + with big buttons. */
@Composable
fun Stepper(
    value: String,
    minusCd: String,
    plusCd: String,
    canMinus: Boolean,
    canPlus: Boolean,
    onMinus: () -> Unit,
    onPlus: () -> Unit,
) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        StepperButton("−", minusCd, canMinus, onMinus)
        Text(value, style = MaterialTheme.typography.titleLarge, textAlign = TextAlign.Center, modifier = Modifier.weight(1f))
        StepperButton("+", plusCd, canPlus, onPlus)
    }
}

@Composable
private fun StepperButton(symbol: String, cd: String, enabled: Boolean, onClick: () -> Unit) {
    androidx.compose.material3.Button(
        onClick = onClick,
        enabled = enabled,
        modifier = Modifier.size(64.dp).semantics { contentDescription = cd },
        shape = RoundedCornerShape(14.dp),
        contentPadding = androidx.compose.foundation.layout.PaddingValues(0.dp),
    ) {
        Text(symbol, style = MaterialTheme.typography.headlineMedium, modifier = Modifier.clearAndSetSemantics {})
    }
}

@Composable
private fun SwitchRow(label: String, checked: Boolean, onChange: (Boolean) -> Unit) {
    Row(
        Modifier
            .fillMaxWidth()
            .heightIn(min = 64.dp)
            .toggleable(value = checked, role = Role.Switch, onValueChange = onChange),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(label, style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
        Switch(checked = checked, onCheckedChange = null, modifier = Modifier.padding(start = 12.dp))
    }
}
