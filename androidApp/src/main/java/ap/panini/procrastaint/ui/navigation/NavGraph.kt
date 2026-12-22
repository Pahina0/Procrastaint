package ap.panini.procrastaint.ui.navigation

import androidx.compose.animation.AnimatedContentTransitionScope
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.MotionScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.unit.IntOffset
import androidx.navigation.NavBackStackEntry
import androidx.navigation.NavHostController
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.toRoute
import ap.panini.procrastaint.ui.agenda.AgendaScreen
import ap.panini.procrastaint.ui.onboarding.OnBoardingScreen
import ap.panini.procrastaint.ui.settings.SettingsScreen
import ap.panini.procrastaint.ui.settings.groups.AboutLibrariesScreen
import ap.panini.procrastaint.ui.settings.parser.ParserSettingsScreen
import ap.panini.procrastaint.ui.settings.sync.SyncScreen
import ap.panini.procrastaint.ui.tag.TagScreen

/**
 * Detail screens slide in by a fraction of the width (shared-axis style) rather than the full
 * width, so the expressive spatial spring can overshoot slightly without revealing the screen edge.
 */
private const val PushSlideFraction = 5

private typealias Enter = AnimatedContentTransitionScope<NavBackStackEntry>.() -> EnterTransition
private typealias Exit = AnimatedContentTransitionScope<NavBackStackEntry>.() -> ExitTransition

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
private val Motion = MotionScheme.expressive()

/** Fade-through used between top-level screens. */
private val FadeThroughEnter: Enter = { fadeIn(Motion.defaultEffectsSpec()) }
private val FadeThroughExit: Exit = { fadeOut(Motion.fastEffectsSpec()) }

/** Push transition for detail screens: slide + fade forward, reversed on back. */
private val PushEnter: Enter = {
    slideInHorizontally(Motion.defaultSpatialSpec<IntOffset>()) { it / PushSlideFraction } +
        fadeIn(Motion.defaultEffectsSpec())
}
private val PushExit: Exit = { fadeOut(Motion.fastEffectsSpec()) }
private val PushPopEnter: Enter = { fadeIn(Motion.defaultEffectsSpec()) }
private val PushPopExit: Exit = {
    slideOutHorizontally(Motion.defaultSpatialSpec<IntOffset>()) { it / PushSlideFraction } +
        fadeOut(Motion.fastEffectsSpec())
}

@Composable
fun NavGraph(navController: NavHostController, startDestination: Route) {
    NavHost(
        navController = navController,
        startDestination = startDestination,
        enterTransition = FadeThroughEnter,
        exitTransition = FadeThroughExit,
        popEnterTransition = FadeThroughEnter,
        popExitTransition = FadeThroughExit
    ) {
        composable<Route.OnBoarding> { OnBoardingScreen() }

        composable<Route.Agenda> {
            AgendaScreen(
                onNavigateToSettings = { navController.navigate(Route.Settings) },
                onNavigateToTag = { navController.navigate(it) }
            )
        }

        composable<Route.Tag>(
            enterTransition = PushEnter,
            exitTransition = PushExit,
            popEnterTransition = PushPopEnter,
            popExitTransition = PushPopExit
        ) {
            TagScreen(
                args = it.toRoute(),
                onNavigateBack = { navController.popBackStack() }
            )
        }

        composable<Route.Settings> {
            SettingsScreen(
                onNavigateBack = { navController.popBackStack() },
                onNavigateToAboutLibraries = { navController.navigate(Route.AboutLibraries) },
                onNavigateToSync = { navController.navigate(Route.Sync) },
                onNavigateToParserSettings = { navController.navigate(Route.ParserSettings) }
            )
        }

        composable<Route.AboutLibraries>(
            enterTransition = PushEnter,
            exitTransition = PushExit,
            popEnterTransition = PushPopEnter,
            popExitTransition = PushPopExit
        ) {
            AboutLibrariesScreen(
                onNavigateBack = { navController.popBackStack() }
            )
        }

        composable<Route.Sync>(
            enterTransition = PushEnter,
            exitTransition = PushExit,
            popEnterTransition = PushPopEnter,
            popExitTransition = PushPopExit
        ) {
            SyncScreen(
                onNavigateBack = { navController.popBackStack() }
            )
        }

        composable<Route.ParserSettings>(
            enterTransition = PushEnter,
            exitTransition = PushExit,
            popEnterTransition = PushPopEnter,
            popExitTransition = PushPopExit
        ) {
            ParserSettingsScreen(
                onNavigateBack = { navController.popBackStack() }
            )
        }
    }
}
