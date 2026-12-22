package ap.panini.procrastaint.ui

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.MediumFloatingActionButton
import androidx.compose.material3.Scaffold
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import androidx.navigation.toRoute
import ap.panini.procrastaint.crash.GlobalExceptionHandler
import ap.panini.procrastaint.data.repositories.PreferenceRepository
import ap.panini.procrastaint.ui.navigation.NavGraph
import ap.panini.procrastaint.ui.navigation.Route
import ap.panini.procrastaint.ui.navigation.isEntryIn
import ap.panini.procrastaint.ui.onboarding.OnBoardingScreen
import ap.panini.procrastaint.ui.theme.ProcrastaintTheme
import org.koin.android.ext.android.inject
import org.koin.androidx.viewmodel.ext.android.viewModel

/** Minimum per-frame scroll (px) that toggles the FAB, so tiny jitters don't flicker it. */
private const val FabScrollThreshold = 6f
private val FabTransformOrigin = TransformOrigin(1f, 1f)

/** Matches the Material 3 Expressive FAB show/hide target scale. */
private const val FabHiddenScale = 0.2f

class MainActivity : ComponentActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)

        val viewModel by viewModel<MainActivityViewModel>()
        val preferences by inject<PreferenceRepository>()

        Thread.setDefaultUncaughtExceptionHandler(GlobalExceptionHandler(this))

        if (intent?.getStringExtra("action") == "add_task") {
            viewModel.onShow()
        }

        setContent {
            ProcrastaintTheme {
                val onBoardComplete by preferences
                    .getBoolean(PreferenceRepository.ON_BOARDING_COMPLETE)
                    .collectAsStateWithLifecycle(initialValue = false)

                if (!onBoardComplete) {
                    OnBoardingScreen()
                } else {
                    MainContent(viewModel)
                }
            }
        }
    }

    override fun onNewIntent(intent: android.content.Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        val viewModel by viewModel<MainActivityViewModel>()
        if (intent.getStringExtra("action") == "add_task") {
            viewModel.onShow()
        }
    }

    @OptIn(ExperimentalMaterial3ExpressiveApi::class)
    @Composable
    private fun MainContent(viewModel: MainActivityViewModel) {
        val navController = rememberNavController()

        val navBackStackEntry by navController.currentBackStackEntryAsState()
        val currentDestination = navBackStackEntry?.destination

        val showFab = remember(currentDestination) {
            listOf(
                Route.Agenda::class,
                Route.Tag::class
            ).isEntryIn(currentDestination)
        }

        // Hide the FAB while the user scrolls content down and bring it back on scroll up. Any
        // scrollable inside the NavHost reports through nested scroll, so screens need no wiring.
        var fabScrolledAway by remember { mutableStateOf(false) }
        LaunchedEffect(currentDestination) { fabScrolledAway = false }
        val fabScrollConnection = remember {
            object : NestedScrollConnection {
                override fun onPostScroll(
                    consumed: Offset,
                    available: Offset,
                    source: NestedScrollSource
                ): Offset {
                    when {
                        consumed.y < -FabScrollThreshold -> fabScrolledAway = true
                        consumed.y > FabScrollThreshold -> fabScrolledAway = false
                    }
                    return Offset.Zero
                }
            }
        }

        val state by viewModel.uiState.collectAsStateWithLifecycle()
        Scaffold(
            floatingActionButton = {
                // AnimatedVisibility (rather than Modifier.animateFloatingActionButton) so the hidden
                // FAB leaves composition and can't swallow taps meant for the list beneath it.
                AnimatedVisibility(
                    visible = showFab && !fabScrolledAway,
                    enter = scaleIn(
                        animationSpec = MaterialTheme.motionScheme.fastSpatialSpec(),
                        initialScale = FabHiddenScale,
                        transformOrigin = FabTransformOrigin
                    ) + fadeIn(MaterialTheme.motionScheme.fastEffectsSpec()),
                    exit = scaleOut(
                        animationSpec = MaterialTheme.motionScheme.fastSpatialSpec(),
                        targetScale = FabHiddenScale,
                        transformOrigin = FabTransformOrigin
                    ) + fadeOut(MaterialTheme.motionScheme.fastEffectsSpec())
                ) {
                    MediumFloatingActionButton(
                        onClick = {
                            if (listOf(Route.Tag::class).isEntryIn(currentDestination)) {
                                val tagId = navBackStackEntry?.toRoute<Route.Tag>()?.tagId
                                viewModel.onShow(tagId = tagId)
                            } else {
                                viewModel.onShow()
                            }
                        }
                    ) {
                        Icon(imageVector = Icons.Outlined.Add, contentDescription = "New task")
                    }
                }
            },
        ) { padding ->
            if (state.visible) {
                TaskBottomSheet(
                    state,
                    viewModel::updateTask,
                    viewModel::updateDescription,
                    viewModel::viewNextParsed,
                    viewModel::onHide,
                    viewModel::getTagsStarting,
                    viewModel::save,
                    viewModel::deleteEditTask,
                    viewModel::removeFutureRepeatsEditTask
                )
            }

            Box(
                modifier = Modifier
                    .padding(bottom = padding.calculateBottomPadding())
                    .nestedScroll(fabScrollConnection)
            ) {
                NavGraph(navController, Route.Agenda)
            }
        }
    }
}
