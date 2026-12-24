package tv.prism.app.ui

import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.tv.material3.Text
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import tv.prism.app.R
import kotlin.math.PI
import kotlin.math.exp
import kotlin.math.sin

/**
 * Netflix-style animated Prism launch intro on pure #000000 black with a synthesized
 * cinema-grade stereo launch chime. Runs over the live app so data loads in parallel.
 */
@Composable
fun PrismLaunchSplash(onFinished: () -> Unit) {
    val logoScale = remember { Animatable(0.68f) }
    val logoAlpha = remember { Animatable(0f) }
    val glowAlpha = remember { Animatable(0f) }
    val beamWidth = remember { Animatable(0f) }
    val textAlpha = remember { Animatable(0f) }
    val textSpacing = remember { Animatable(4f) }
    val overlayAlpha = remember { Animatable(1f) }

    LaunchedEffect(Unit) {
        // Play synthesized cinema chime on a background thread (never blocks UI or ExoPlayer).
        launch(Dispatchers.Default) { PrismLaunchSound.play() }

        // Phase 1: Prism emblem rises from darkness with spectral glow
        launch { logoAlpha.animateTo(1f, tween(480, easing = LinearOutSlowInEasing)) }
        launch { logoScale.animateTo(1.0f, tween(760, easing = FastOutSlowInEasing)) }
        launch { glowAlpha.animateTo(0.85f, tween(650, easing = FastOutSlowInEasing)) }

        delay(320)
        // Phase 2: Spectral light beam + PRISM wordmark reveal
        launch { beamWidth.animateTo(220f, tween(520, easing = FastOutSlowInEasing)) }
        launch { textAlpha.animateTo(1f, tween(460, easing = LinearOutSlowInEasing)) }
        launch { textSpacing.animateTo(14f, tween(780, easing = FastOutSlowInEasing)) }

        delay(1080)
        // Phase 3: Subtle final push-in + smooth dissolve into Home
        launch { logoScale.animateTo(1.08f, tween(380, easing = FastOutSlowInEasing)) }
        overlayAlpha.animateTo(0f, tween(380, easing = FastOutSlowInEasing))
        onFinished()
    }

    Box(
        Modifier
            .fillMaxSize()
            .alpha(overlayAlpha.value)
            .background(Color.Black),
        contentAlignment = Alignment.Center,
    ) {
        // Soft spectral aura behind the glass prism
        Box(
            Modifier
                .size(440.dp)
                .alpha(glowAlpha.value * 0.42f)
                .background(
                    Brush.radialGradient(
                        0.0f to Color(0xFF00E5FF),
                        0.45f to Color(0xFF7C5CFF).copy(alpha = 0.55f),
                        0.75f to Color(0xFFE056FD).copy(alpha = 0.18f),
                        1.0f to Color.Transparent,
                    ),
                ),
        )

        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center,
        ) {
            Image(
                painter = painterResource(R.drawable.prism_icon),
                contentDescription = "Prism TV",
                contentScale = ContentScale.Crop,
                modifier = Modifier
                    .size(144.dp)
                    .scale(logoScale.value)
                    .alpha(logoAlpha.value)
                    .clip(RoundedCornerShape(24.dp)),
            )
            Spacer(Modifier.height(22.dp))
            Text(
                text = "PRISM",
                color = Color.White,
                fontSize = 36.sp,
                fontWeight = FontWeight.Black,
                letterSpacing = textSpacing.value.sp,
                modifier = Modifier.alpha(textAlpha.value),
            )
            Spacer(Modifier.height(14.dp))
            Box(
                Modifier
                    .width(beamWidth.value.dp)
                    .height(3.dp)
                    .clip(RoundedCornerShape(2.dp))
                    .background(
                        Brush.horizontalGradient(
                            listOf(
                                Color.Transparent,
                                Color(0xFF00E5FF),
                                Color(0xFF7C5CFF),
                                Color(0xFFE056FD),
                                Color.Transparent,
                            ),
                        ),
                    ),
            )
        }
    }
}

/**
 * Pure-Kotlin stereo PCM synthesizer for Prism TV's signature cinema launch chime:
 * warm sub-bass two-pulse ("thump-bloom") + shimmering Cadd9 glass-prism refraction chord.
 */
private object PrismLaunchSound {
    private const val SAMPLE_RATE = 44_100
    private const val DURATION_SEC = 1.65

    fun play() {
        runCatching {
            val frames = (SAMPLE_RATE * DURATION_SEC).toInt()
            val pcm = ShortArray(frames * 2) // stereo interleaved

            // Harmonic notes for the glass-prism Cadd9 shimmer chord (Hz)
            val chord = doubleArrayOf(261.63, 392.00, 587.33, 659.25, 783.99)
            val amps = doubleArrayOf(0.20, 0.16, 0.12, 0.11, 0.07)

            for (i in 0 until frames) {
                val t = i.toDouble() / SAMPLE_RATE

                // Beat 1: deep warm cinema sub-pulse at t = 0.02s
                var sub = 0.0
                if (t >= 0.02) {
                    val dt = t - 0.02
                    val env = (1.0 - exp(-dt * 95.0)) * exp(-dt * 6.5)
                    val pitch = 65.41 * (1.0 + 0.18 * exp(-dt * 28.0))
                    sub += (sin(2.0 * PI * pitch * dt) * 0.55 + sin(2.0 * PI * pitch * 2.0 * dt) * 0.22) * env
                }

                // Beat 2: richer resonant pulse at t = 0.28s
                if (t >= 0.28) {
                    val dt = t - 0.28
                    val env = (1.0 - exp(-dt * 80.0)) * exp(-dt * 2.6)
                    sub += (sin(2.0 * PI * 65.41 * dt) * 0.60 + sin(2.0 * PI * 130.81 * dt) * 0.28) * env
                }

                // Glass-prism harmonic refraction chord blooming at t = 0.26s
                var leftPad = 0.0
                var rightPad = 0.0
                if (t >= 0.26) {
                    val dt = t - 0.26
                    val env = (1.0 - exp(-dt * 7.5)) * exp(-dt * 2.2)
                    for (k in chord.indices) {
                        val f = chord[k]
                        // Subtle stereo detune gives a lush widescreen TV-speaker spread
                        leftPad += sin(2.0 * PI * (f - 0.45) * dt) * amps[k] * env
                        rightPad += sin(2.0 * PI * (f + 0.45) * dt) * amps[k] * env
                    }
                }

                // Smooth master fade-out on the last 180ms so there's never a click
                val tail = if (t > DURATION_SEC - 0.18) ((DURATION_SEC - t) / 0.18).coerceIn(0.0, 1.0) else 1.0
                val l = ((sub * 0.55 + leftPad * 0.65) * tail * 0.72).coerceIn(-0.98, 0.98)
                val r = ((sub * 0.55 + rightPad * 0.65) * tail * 0.72).coerceIn(-0.98, 0.98)

                pcm[i * 2] = (l * Short.MAX_VALUE).toInt().toShort()
                pcm[i * 2 + 1] = (r * Short.MAX_VALUE).toInt().toShort()
            }

            val bufBytes = pcm.size * 2
            val track = AudioTrack.Builder()
                .setAudioAttributes(
                    AudioAttributes.Builder()
                        .setUsage(AudioAttributes.USAGE_MEDIA)
                        .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                        .build(),
                )
                .setAudioFormat(
                    AudioFormat.Builder()
                        .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                        .setSampleRate(SAMPLE_RATE)
                        .setChannelMask(AudioFormat.CHANNEL_OUT_STEREO)
                        .build(),
                )
                .setTransferMode(AudioTrack.MODE_STATIC)
                .setBufferSizeInBytes(bufBytes)
                .build()

            track.write(pcm, 0, pcm.size)
            track.play()
            Thread.sleep((DURATION_SEC * 1000).toLong() + 120L)
            track.stop()
            track.release()
        }
    }
}
