package co.electriccoin.zcash.ui.design.component

import android.provider.Settings
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import co.electriccoin.zcash.ui.design.util.orDark
import com.airbnb.lottie.compose.LottieAnimation
import com.airbnb.lottie.compose.LottieCompositionSpec
import com.airbnb.lottie.compose.LottieConstants
import com.airbnb.lottie.compose.rememberLottieComposition

/**
 * The Quantum Safe medallion: the designers' animation for [style], looping, light or dark by theme. With the system's
 * animations off (animator duration scale 0) it shows the first frame still.
 */
@Composable
fun QuantumSafeMedallion(
    style: QuantumSafeMedallionStyle,
    modifier: Modifier = Modifier
) {
    val composition by rememberLottieComposition(LottieCompositionSpec.RawRes(style.light orDark style.dark))
    val context = LocalContext.current
    val isAnimated =
        remember(context) {
            Settings.Global.getFloat(context.contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1f) != 0f
        }
    Box(
        modifier = modifier.fillMaxWidth().height(style.heightDp.dp),
        contentAlignment = Alignment.Center
    ) {
        LottieAnimation(
            modifier = Modifier.requiredSize(ART_SIDE_DP.dp),
            composition = composition,
            isPlaying = isAnimated,
            iterations = LottieConstants.IterateForever,
        )
    }
}

/** Every animation is drawn at this side; the designers export each on a canvas three times larger. */
private const val ART_SIDE_DP = 232
