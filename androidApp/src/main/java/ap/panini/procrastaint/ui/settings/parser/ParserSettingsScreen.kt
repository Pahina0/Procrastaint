package ap.panini.procrastaint.ui.settings.parser

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.outlined.Bedtime
import androidx.compose.material.icons.outlined.LightMode
import androidx.compose.material.icons.outlined.RestartAlt
import androidx.compose.material.icons.outlined.Update
import androidx.compose.material.icons.outlined.WbSunny
import androidx.compose.material.icons.outlined.WbTwilight
import androidx.compose.material3.ButtonGroupDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.MediumFlexibleTopAppBar
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.ToggleButton
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.rememberTopAppBarState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import ap.panini.procrastaint.data.models.DateFormatMode
import ap.panini.procrastaint.data.models.TimeFormatMode
import ap.panini.procrastaint.ui.components.ScreenScaffold
import ap.panini.procrastaint.ui.settings.components.Section
import ap.panini.procrastaint.ui.settings.components.SettingsItem
import ap.panini.procrastaint.ui.settings.components.SettingsSwitch
import ap.panini.procrastaint.ui.settings.parser.components.ComparisonDiffCard
import ap.panini.procrastaint.ui.settings.parser.components.HourPickerDialog
import ap.panini.procrastaint.ui.settings.parser.components.formatHour
import org.koin.androidx.compose.koinViewModel

private val HorizontalSectionPadding = 16.dp
private val FormatsTilePadding = 16.dp
private val ChoiceHorizontalPadding = 8.dp
private val HourPillHorizontalPadding = 12.dp
private val HourPillVerticalPadding = 6.dp
private val ScreenBottomPadding = 24.dp
private val FormatsSpacing = 16.dp
private val ControlItemSpacing = 6.dp
private val CardVerticalPadding = 8.dp

@OptIn(ExperimentalMaterial3Api::class, ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun ParserSettingsScreen(
    onNavigateBack: () -> Unit,
    modifier: Modifier = Modifier,
    viewModel: ParserSettingsViewModel = koinViewModel()
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val scrollState = rememberScrollState()
    var activeHourPicker by rememberSaveable { mutableStateOf<String?>(null) }

    when (activeHourPicker) {
        "morning" -> {
            HourPickerDialog(
                title = "Set Morning Hour",
                initialHour = state.morningHour,
                use24 = state.use24,
                onHourSelected = { hour ->
                    viewModel.setMorningHour(hour)
                    activeHourPicker = null
                },
                onDismiss = { activeHourPicker = null }
            )
        }

        "afternoon" -> {
            HourPickerDialog(
                title = "Set Afternoon Hour",
                initialHour = state.afternoonHour,
                use24 = state.use24,
                onHourSelected = { hour ->
                    viewModel.setAfternoonHour(hour)
                    activeHourPicker = null
                },
                onDismiss = { activeHourPicker = null }
            )
        }

        "evening" -> {
            HourPickerDialog(
                title = "Set Evening Hour",
                initialHour = state.eveningHour,
                use24 = state.use24,
                onHourSelected = { hour ->
                    viewModel.setEveningHour(hour)
                    activeHourPicker = null
                },
                onDismiss = { activeHourPicker = null }
            )
        }

        "night" -> {
            HourPickerDialog(
                title = "Set Night Hour",
                initialHour = state.nightHour,
                use24 = state.use24,
                onHourSelected = { hour ->
                    viewModel.setNightHour(hour)
                    activeHourPicker = null
                },
                onDismiss = { activeHourPicker = null }
            )
        }
    }

    val scrollBehavior = TopAppBarDefaults.exitUntilCollapsedScrollBehavior(rememberTopAppBarState())

    ScreenScaffold(
        modifier = modifier
            .fillMaxSize()
            .nestedScroll(scrollBehavior.nestedScrollConnection),
        topBar = {
            MediumFlexibleTopAppBar(
                scrollBehavior = scrollBehavior,
                title = { Text("Date & Time") },
                subtitle = { Text("How dates and times are read and shown") },
                navigationIcon = {
                    IconButton(onClick = onNavigateBack, shapes = IconButtonDefaults.shapes()) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                            contentDescription = "Back"
                        )
                    }
                },
                actions = {
                    IconButton(onClick = viewModel::resetToDefaults, shapes = IconButtonDefaults.shapes()) {
                        Icon(
                            imageVector = Icons.Outlined.RestartAlt,
                            contentDescription = "Reset to defaults"
                        )
                    }
                }
            )
        }
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .verticalScroll(scrollState)
                .padding(bottom = ScreenBottomPadding)
        ) {
            Section("Time of Day Hours") {
                SettingsItem(
                    icon = Icons.Outlined.WbSunny,
                    text = "Morning",
                    onClick = { activeHourPicker = "morning" },
                    trailingItem = { HourPill(formatHour(state.morningHour, state.use24)) }
                )
                SettingsItem(
                    icon = Icons.Outlined.LightMode,
                    text = "Afternoon",
                    onClick = { activeHourPicker = "afternoon" },
                    trailingItem = { HourPill(formatHour(state.afternoonHour, state.use24)) }
                )
                SettingsItem(
                    icon = Icons.Outlined.WbTwilight,
                    text = "Evening",
                    onClick = { activeHourPicker = "evening" },
                    trailingItem = { HourPill(formatHour(state.eveningHour, state.use24)) }
                )
                SettingsItem(
                    icon = Icons.Outlined.Bedtime,
                    text = "Night",
                    onClick = { activeHourPicker = "night" },
                    trailingItem = { HourPill(formatHour(state.nightHour, state.use24)) }
                )
            }

            Section("Date & Time Formats") {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(MaterialTheme.colorScheme.surfaceContainer)
                        .padding(horizontal = HorizontalSectionPadding, vertical = FormatsTilePadding),
                    verticalArrangement = Arrangement.spacedBy(FormatsSpacing)
                ) {
                    Column(verticalArrangement = Arrangement.spacedBy(ControlItemSpacing)) {
                        Text(
                            text = "Time Format",
                            style = MaterialTheme.typography.titleSmallEmphasized
                        )
                        val timeFormatOptions = listOf(
                            TimeFormatMode.SYSTEM to "System",
                            TimeFormatMode.H12 to "12-Hour",
                            TimeFormatMode.H24 to "24-Hour"
                        )
                        ConnectedChoiceRow(
                            options = timeFormatOptions,
                            selected = state.timeFormatMode,
                            onSelect = viewModel::setTimeFormatMode
                        )
                        val timeSubtext = when (state.timeFormatMode) {
                            TimeFormatMode.SYSTEM -> if (state.is24HourResolved) {
                                "Currently: 24-Hour (from device)"
                            } else {
                                "Currently: 12-Hour (from device)"
                            }
                            TimeFormatMode.H12 -> "Currently: 12-Hour"
                            TimeFormatMode.H24 -> "Currently: 24-Hour"
                        }
                        Text(
                            text = timeSubtext,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }

                    Column(verticalArrangement = Arrangement.spacedBy(ControlItemSpacing)) {
                        Text(
                            text = "Date Format",
                            style = MaterialTheme.typography.titleSmallEmphasized
                        )
                        val dateFormatOptions = listOf(
                            DateFormatMode.SYSTEM to "System",
                            DateFormatMode.MDY to "MM/DD/YYYY",
                            DateFormatMode.DMY to "DD/MM/YYYY"
                        )
                        ConnectedChoiceRow(
                            options = dateFormatOptions,
                            selected = state.dateFormatMode,
                            onSelect = viewModel::setDateFormatMode
                        )
                        val dateSubtext = when (state.dateFormatMode) {
                            DateFormatMode.SYSTEM -> if (state.isEuropeanDateResolved) {
                                "Currently: DD/MM/YYYY (from device)"
                            } else {
                                "Currently: MM/DD/YYYY (from device)"
                            }
                            DateFormatMode.MDY -> "Currently: MM/DD/YYYY"
                            DateFormatMode.DMY -> "Currently: DD/MM/YYYY"
                        }
                        Text(
                            text = dateSubtext,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }

            Section("Passed Dates") {
                SettingsItem(
                    icon = Icons.Outlined.Update,
                    text = "Prefer future dates",
                    subtext = if (state.preferFuture) {
                        "Dates and times that have passed move to their next occurrence"
                    } else {
                        "Dates and times that have passed stay in the past"
                    },
                    trailingItem = {
                        SettingsSwitch(
                            checked = state.preferFuture,
                            onCheckedChange = viewModel::setPreferFuture
                        )
                    }
                )
            }

            Section("Changes Comparison", grouped = false) {
                ComparisonDiffCard(
                    diffs = state.comparisonDiffs,
                    modifier = Modifier.padding(
                        horizontal = HorizontalSectionPadding,
                        vertical = CardVerticalPadding
                    )
                )
            }
        }
    }
}

/**
 * Single-choice connected button group (the Material 3 Expressive successor to segmented
 * buttons): outer corners round, inner corners tight, and the selected option morphs to a pill.
 */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun <T> ConnectedChoiceRow(
    options: List<Pair<T, String>>,
    selected: T,
    onSelect: (T) -> Unit,
    modifier: Modifier = Modifier
) {
    Row(
        modifier = modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(ButtonGroupDefaults.ConnectedSpaceBetween)
    ) {
        options.forEachIndexed { index, (value, label) ->
            ToggleButton(
                checked = selected == value,
                onCheckedChange = { onSelect(value) },
                shapes = when (index) {
                    0 -> ButtonGroupDefaults.connectedLeadingButtonShapes()
                    options.lastIndex -> ButtonGroupDefaults.connectedTrailingButtonShapes()
                    else -> ButtonGroupDefaults.connectedMiddleButtonShapes()
                },
                contentPadding = PaddingValues(horizontal = ChoiceHorizontalPadding),
                modifier = Modifier
                    .weight(1f)
                    .semantics { role = Role.RadioButton }
            ) {
                Text(
                    text = label,
                    style = MaterialTheme.typography.labelMedium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }
}

/** The configured hour shown as a tonal pill in the row's trailing slot. */
@Composable
private fun HourPill(text: String, modifier: Modifier = Modifier) {
    Surface(
        modifier = modifier,
        shape = CircleShape,
        color = MaterialTheme.colorScheme.secondaryContainer,
        contentColor = MaterialTheme.colorScheme.onSecondaryContainer
    ) {
        Text(
            text = text,
            style = MaterialTheme.typography.labelLarge,
            modifier = Modifier.padding(
                horizontal = HourPillHorizontalPadding,
                vertical = HourPillVerticalPadding
            )
        )
    }
}
