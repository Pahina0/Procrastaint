package ap.panini.procrastaint.ui.onboarding

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.PagerState
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CenterAlignedTopAppBar
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.toPath
import androidx.compose.runtime.Composable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Matrix
import androidx.compose.ui.graphics.Outline
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.lerp
import androidx.graphics.shapes.Morph
import ap.panini.procrastaint.data.repositories.PreferenceRepository
import ap.panini.procrastaint.ui.components.ScreenScaffold
import kotlinx.coroutines.launch
import org.koin.compose.koinInject
import kotlin.math.abs
import kotlin.math.roundToInt

private val IndicatorHeight = 8.dp
private val IndicatorActiveWidth = 24.dp
private val BadgeSize = 40.dp
private val BadgeIconSize = 22.dp
private val BadgeTitleSpacing = 12.dp
private const val BadgeRotationPerPage = 90f

@OptIn(ExperimentalMaterial3Api::class, ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun OnBoardingScreen(
    modifier: Modifier = Modifier,
) {
    val pages = OnBoardingPage.entries.toList()

    val pagerState = rememberPagerState(pageCount = { pages.size })
    val coroutineScope = rememberCoroutineScope()

    val preferenceRepository: PreferenceRepository = koinInject()
    val pageScrollSpec = MaterialTheme.motionScheme.defaultSpatialSpec<Float>()
    val labelFadeSpec = MaterialTheme.motionScheme.fastEffectsSpec<Float>()

    ScreenScaffold(modifier = modifier) {
        Scaffold(
            modifier = Modifier.fillMaxSize(),
            topBar = {
                CenterAlignedTopAppBar(
                    title = {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(BadgeTitleSpacing)
                        ) {
                            MorphingPageBadge(pages = pages, pagerState = pagerState)
                            Text(
                                text = pages[pagerState.currentPage].topBarText,
                                style = MaterialTheme.typography.titleLargeEmphasized
                            )
                        }
                    }
                )
            },
            bottomBar = {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 24.dp, vertical = 20.dp),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    // Page indicator: the active dot stretches into a pill, tracking the swipe.
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.padding(bottom = 20.dp)
                    ) {
                        repeat(pages.size) { index ->
                            val closeness by remember(index) {
                                derivedStateOf {
                                    val position = pagerState.currentPage + pagerState.currentPageOffsetFraction
                                    (1f - abs(position - index)).coerceIn(0f, 1f)
                                }
                            }
                            Box(
                                modifier = Modifier
                                    .height(IndicatorHeight)
                                    .width(lerp(IndicatorHeight, IndicatorActiveWidth, closeness))
                                    .clip(CircleShape)
                                    .background(
                                        lerp(
                                            MaterialTheme.colorScheme.outlineVariant,
                                            MaterialTheme.colorScheme.primary,
                                            closeness
                                        )
                                    )
                            )
                        }
                    }

                    Button(
                        shapes = ButtonDefaults.shapesFor(ButtonDefaults.MediumContainerHeight),
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = ButtonDefaults.MediumContainerHeight),
                        contentPadding = ButtonDefaults.contentPaddingFor(ButtonDefaults.MediumContainerHeight),
                        onClick = {
                            coroutineScope.launch {
                                val currentPage = pagerState.currentPage
                                if (currentPage == pagerState.pageCount - 1) {
                                    preferenceRepository.putBoolean(
                                        PreferenceRepository.ON_BOARDING_COMPLETE,
                                        true
                                    )
                                } else {
                                    pagerState.animateScrollToPage(
                                        currentPage + 1,
                                        animationSpec = pageScrollSpec
                                    )
                                }
                            }
                        }
                    ) {
                        AnimatedContent(
                            targetState = pages[pagerState.currentPage].completeText,
                            transitionSpec = { fadeIn(labelFadeSpec) togetherWith fadeOut(labelFadeSpec) },
                            label = "OnBoardingButtonLabel"
                        ) { label ->
                            Text(
                                text = label,
                                style = ButtonDefaults.textStyleFor(ButtonDefaults.MediumContainerHeight)
                            )
                        }
                    }
                }
            }
        ) { paddingValues ->
            HorizontalPager(
                state = pagerState,
                modifier = Modifier
                    .fillMaxSize()
                    .padding(paddingValues)
            ) { pageNum ->
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(horizontal = 20.dp, vertical = 8.dp)
                ) {
                    pages[pageNum].content()
                }
            }
        }
    }
}

/**
 * Page badge whose outline morphs between each page's Material shape as the pager is swiped,
 * turning a little as it goes. Driven by the pager position, so it follows the user's finger.
 */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun MorphingPageBadge(
    pages: List<OnBoardingPage>,
    pagerState: PagerState,
    modifier: Modifier = Modifier
) {
    val morphs = remember(pages) {
        pages.zipWithNext { a, b -> Morph(a.badgeShape, b.badgeShape) }
    }
    val position by remember {
        derivedStateOf {
            (pagerState.currentPage + pagerState.currentPageOffsetFraction)
                .coerceIn(0f, (pages.size - 1).toFloat())
        }
    }
    val segment = position.toInt().coerceAtMost(morphs.lastIndex.coerceAtLeast(0))
    val shape = remember(segment, position) {
        if (morphs.isEmpty()) {
            CircleShape
        } else {
            MorphShape(morphs[segment], position - segment)
        }
    }

    Box(
        contentAlignment = Alignment.Center,
        modifier = modifier
            .size(BadgeSize)
            .graphicsLayer { rotationZ = position * BadgeRotationPerPage }
            .clip(shape)
            .background(MaterialTheme.colorScheme.primaryContainer)
    ) {
        Icon(
            imageVector = pages[position.roundToInt()].badgeIcon,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.onPrimaryContainer,
            modifier = Modifier
                .size(BadgeIconSize)
                .graphicsLayer { rotationZ = -position * BadgeRotationPerPage }
        )
    }
}

/** A [Shape] drawing [morph] at [progress], scaled from the unit square to the layout size. */
private class MorphShape(private val morph: Morph, private val progress: Float) : Shape {
    @OptIn(ExperimentalMaterial3ExpressiveApi::class)
    override fun createOutline(size: Size, layoutDirection: LayoutDirection, density: Density): Outline {
        val path = morph.toPath(progress)
        path.transform(Matrix().apply { scale(size.width, size.height) })
        return Outline.Generic(path)
    }
}
