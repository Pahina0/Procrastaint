package ap.panini.procrastaint.ui.theme

import androidx.compose.animation.core.FiniteAnimationSpec
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.ReadOnlyComposable

/*
 * Shorthands for the theme's MotionScheme.
 *
 * Rule of thumb: use the spatial specs (which may overshoot / bounce) for size, offset, scale and
 * shape changes, and the effects specs (which never overshoot) for color and alpha changes.
 */

@Composable
@ReadOnlyComposable
fun <T> fastSpatial(): FiniteAnimationSpec<T> = MaterialTheme.motionScheme.fastSpatialSpec()

@Composable
@ReadOnlyComposable
fun <T> defaultSpatial(): FiniteAnimationSpec<T> = MaterialTheme.motionScheme.defaultSpatialSpec()

@Composable
@ReadOnlyComposable
fun <T> slowSpatial(): FiniteAnimationSpec<T> = MaterialTheme.motionScheme.slowSpatialSpec()

@Composable
@ReadOnlyComposable
fun <T> fastEffects(): FiniteAnimationSpec<T> = MaterialTheme.motionScheme.fastEffectsSpec()

@Composable
@ReadOnlyComposable
fun <T> defaultEffects(): FiniteAnimationSpec<T> = MaterialTheme.motionScheme.defaultEffectsSpec()
