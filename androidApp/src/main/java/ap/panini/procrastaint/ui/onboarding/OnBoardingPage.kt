@file:OptIn(ExperimentalMaterial3ExpressiveApi::class)

package ap.panini.procrastaint.ui.onboarding

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.AutoAwesome
import androidx.compose.material.icons.outlined.EditNote
import androidx.compose.material.icons.outlined.Tune
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.MaterialShapes
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.graphics.shapes.RoundedPolygon
import ap.panini.procrastaint.ui.onboarding.pages.DemoPage
import ap.panini.procrastaint.ui.onboarding.pages.SetupPage
import ap.panini.procrastaint.ui.onboarding.pages.TryPage

enum class OnBoardingPage(
    val topBarText: String,
    val completeText: String,
    val badgeShape: RoundedPolygon,
    val badgeIcon: ImageVector,
    val content: @Composable () -> Unit
) {
    Demo(
        "Demo",
        "Next",
        MaterialShapes.Cookie9Sided,
        Icons.Outlined.AutoAwesome,
        { DemoPage() }
    ),

    Try(
        "Try",
        "Got it",
        MaterialShapes.Clover4Leaf,
        Icons.Outlined.EditNote,
        { TryPage() }
    ),

    Setup(
        "Setup",
        "Complete",
        MaterialShapes.Sunny,
        Icons.Outlined.Tune,
        { SetupPage() }
    )
}
