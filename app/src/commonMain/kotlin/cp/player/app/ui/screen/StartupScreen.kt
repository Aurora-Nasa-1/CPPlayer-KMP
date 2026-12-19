package cp.player.app.ui.screen

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import cp.player.app.ui.component.CpLoadingIndicator
import cp.player.app.ui.component.CpText
import cp.player.app.ui.component.LaunchEmblemBadge
import cp.player.app.ui.navigation.RoutePage
import cp.player.app.ui.theme.cpPageSurface

class StartupScreen(private val message: String) : RoutePage {
    @Composable
    override fun Content() {
        val morphProgress = remember { Animatable(0f) }
        LaunchedEffect(Unit) {
            while (true) {
                morphProgress.animateTo(1f, tween(1400, easing = LinearEasing))
                morphProgress.animateTo(0f, tween(1400, easing = LinearEasing))
            }
        }
        Column(
            modifier = Modifier
                .fillMaxSize()
                .background(cpPageSurface())
                .padding(24.dp),
            verticalArrangement = Arrangement.Center,
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            // 与全局 AppLaunchOverlay 视觉同源，避免任何过渡期外观跳变。
            LaunchEmblemBadge(
                morphProgressProvider = { morphProgress.value },
            )
            Spacer(Modifier.height(20.dp))
            CpText(
                text = "CPPlayer",
                style = MaterialTheme.typography.headlineSmall.copy(
                    fontWeight = FontWeight.Bold,
                    letterSpacing = (-0.3).sp,
                ),
                color = MaterialTheme.colorScheme.onSurface,
                textAlign = TextAlign.Center,
            )
            CpLoadingIndicator(
                modifier = Modifier.padding(top = 18.dp).size(30.dp),
                color = MaterialTheme.colorScheme.primary,
            )
            CpText(
                text = message,
                modifier = Modifier.padding(top = 8.dp),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center,
            )
        }
    }
}
