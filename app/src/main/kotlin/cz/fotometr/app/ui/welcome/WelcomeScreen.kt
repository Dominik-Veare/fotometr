package cz.fotometr.app.ui.welcome

import androidx.annotation.DrawableRes
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.wrapContentHeight
import androidx.compose.foundation.layout.wrapContentWidth
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowForward
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import cz.fotometr.app.R
import kotlin.math.roundToInt

private sealed interface WelcomeCardType {
    val badge: String

    data class PhotoCard(@param:DrawableRes val imageRes: Int, override val badge: String) : WelcomeCardType
    data object Mini2DRoomCard : WelcomeCardType {
        override val badge = "2D Editor"
    }
    data object MiniPdfExportCard : WelcomeCardType {
        override val badge = "PDF & DXF"
    }
    data object MiniApartmentCard : WelcomeCardType {
        override val badge = "Celý byt"
    }
}

private val DeepNavy = Color(0xFF071422)
private val EmeraldAccent = Color(0xFF00E5B0)

@Composable
fun WelcomeScreen(
    onStart: () -> Unit
) {
    val arReal = WelcomeCardType.PhotoCard(R.drawable.welcome_card_ar_real, "AR Rohy")
    val arClean = WelcomeCardType.PhotoCard(R.drawable.welcome_card_ar, "AR Měření")
    val plan2d = WelcomeCardType.PhotoCard(R.drawable.welcome_card_2d, "Půdorys")
    val model3d = WelcomeCardType.PhotoCard(R.drawable.welcome_card_3d, "3D Model")
    val miniRoom = WelcomeCardType.Mini2DRoomCard
    val miniApt = WelcomeCardType.MiniApartmentCard
    val miniPdf = WelcomeCardType.MiniPdfExportCard

    // 5 dense strips with varied phase orders
    val strip1 = listOf(arReal, miniRoom, model3d, plan2d, miniPdf, arClean)
    val strip2 = listOf(plan2d, arClean, miniApt, arReal, model3d, miniRoom)
    val strip3 = listOf(model3d, miniPdf, arReal, plan2d, miniRoom, miniApt)
    val strip4 = listOf(miniRoom, arClean, model3d, miniPdf, arReal, plan2d)
    val strip5 = listOf(miniApt, model3d, arReal, miniRoom, arClean, miniPdf)

    val infiniteTransition = rememberInfiniteTransition(label = "welcome_marquee")
    val fastProgress by infiniteTransition.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 24000, easing = LinearEasing),
            repeatMode = RepeatMode.Restart
        ),
        label = "marquee_fast"
    )
    val slowProgress by infiniteTransition.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 31000, easing = LinearEasing),
            repeatMode = RepeatMode.Restart
        ),
        label = "marquee_slow"
    )

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(DeepNavy)
    ) {
        // 5 opposing diagonal marquee strips filling the entire tilted viewport seamlessly
        Column(
            modifier = Modifier
                .fillMaxSize()
                .wrapContentHeight(unbounded = true)
                .graphicsLayer {
                    rotationZ = -18f
                    scaleX = 1.24f
                    scaleY = 1.24f
                    translationY = -90f
                },
            verticalArrangement = Arrangement.spacedBy(10.dp, Alignment.CenterVertically)
        ) {
            DiagonalMarqueeRow(items = strip1, progress = fastProgress, reverse = false)
            DiagonalMarqueeRow(items = strip2, progress = slowProgress, reverse = true)
            DiagonalMarqueeRow(items = strip3, progress = fastProgress, reverse = false)
            DiagonalMarqueeRow(items = strip4, progress = slowProgress, reverse = true)
            DiagonalMarqueeRow(items = strip5, progress = fastProgress, reverse = false)
        }

        // Smooth top & bottom atmospheric vignette so foreground branding & CTA pop
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(
                    Brush.verticalGradient(
                        0.0f to DeepNavy.copy(alpha = 0.55f),
                        0.28f to DeepNavy.copy(alpha = 0.14f),
                        0.55f to DeepNavy.copy(alpha = 0.78f),
                        0.74f to DeepNavy.copy(alpha = 0.96f),
                        1.0f to DeepNavy
                    )
                )
        )

        // Subtle top capability badge
        Row(
            modifier = Modifier
                .align(Alignment.TopStart)
                .statusBarsPadding()
                .padding(horizontal = 20.dp, vertical = 14.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Surface(
                color = DeepNavy.copy(alpha = 0.76f),
                shape = RoundedCornerShape(20.dp),
                border = BorderStroke(1.dp, Color.White.copy(alpha = 0.18f))
            ) {
                Text(
                    text = "AR • 2D • 3D • PDF & DXF",
                    color = EmeraldAccent,
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp)
                )
            }
        }

        // Bottom hero overlay in easy thumb reach
        Column(
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .fillMaxWidth()
                .navigationBarsPadding()
                .padding(horizontal = 24.dp, vertical = 28.dp),
            horizontalAlignment = Alignment.Start,
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            Image(
                painter = painterResource(id = R.drawable.ic_fotometr_icon),
                contentDescription = "Ikona Fotometr",
                contentScale = ContentScale.Crop,
                modifier = Modifier
                    .size(68.dp)
                    .clip(RoundedCornerShape(18.dp))
                    .border(
                        width = 1.5.dp,
                        color = EmeraldAccent.copy(alpha = 0.75f),
                        shape = RoundedCornerShape(18.dp)
                    )
            )

            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(
                    text = "Fotometr",
                    color = Color.White,
                    fontSize = 36.sp,
                    fontWeight = FontWeight.ExtraBold,
                    letterSpacing = (-0.5).sp
                )
                Text(
                    text = "Zaměř místnosti kamerou, poskládej celý byt ve 2D i 3D a vyexportuj přesné podklady do PDF a DXF.",
                    color = Color(0xFFCBD5E1),
                    style = MaterialTheme.typography.bodyLarge,
                    lineHeight = 22.sp
                )
            }

            Spacer(Modifier.height(4.dp))

            Button(
                onClick = onStart,
                shape = RoundedCornerShape(28.dp),
                colors = ButtonDefaults.buttonColors(
                    containerColor = EmeraldAccent,
                    contentColor = Color(0xFF04221B)
                ),
                modifier = Modifier
                    .fillMaxWidth()
                    .height(58.dp)
            ) {
                Text(
                    text = "Začít",
                    fontSize = 18.sp,
                    fontWeight = FontWeight.Bold
                )
                Spacer(Modifier.width(8.dp))
                Icon(
                    imageVector = Icons.AutoMirrored.Filled.ArrowForward,
                    contentDescription = null,
                    modifier = Modifier.size(22.dp)
                )
            }

            Text(
                text = "Upozornění: AR měření přes kameru je orientační (±1–3 cm). Pro přesný stavební výkres doporučujeme rozměry ověřit metrem nebo digitálním laserovým metrem.",
                color = Color(0xFF94A3B8),
                fontSize = 11.sp,
                lineHeight = 15.sp
            )
        }
    }
}

@Composable
private fun DiagonalMarqueeRow(
    items: List<WelcomeCardType>,
    progress: Float,
    reverse: Boolean
) {
    val cardWidthDp = 98.dp
    val cardHeightDp = 152.dp
    val spacingDp = 10.dp
    val density = LocalDensity.current

    val cycleWidthPx = with(density) { ((cardWidthDp + spacingDp) * items.size).toPx() }
    // Seamless infinite loop offset: moves by exactly 1 full cycle width per period
    val offsetPx = if (reverse) {
        -cycleWidthPx + (cycleWidthPx * progress)
    } else {
        -(cycleWidthPx * progress)
    }

    // 3 full cycles = 18 cards in an unbounded horizontal strip so edges never empty or jump
    val repeated = items + items + items

    Row(
        modifier = Modifier
            .wrapContentWidth(unbounded = true, align = Alignment.Start)
            .offset { IntOffset(offsetPx.roundToInt(), 0) },
        horizontalArrangement = Arrangement.spacedBy(spacingDp)
    ) {
        repeated.forEach { card ->
            Box(
                modifier = Modifier
                    .width(cardWidthDp)
                    .height(cardHeightDp)
                    .clip(RoundedCornerShape(14.dp))
                    .border(
                        width = 1.dp,
                        color = Color.White.copy(alpha = 0.24f),
                        shape = RoundedCornerShape(14.dp)
                    )
            ) {
                when (card) {
                    is WelcomeCardType.PhotoCard -> {
                        Image(
                            painter = painterResource(id = card.imageRes),
                            contentDescription = card.badge,
                            contentScale = ContentScale.Crop,
                            modifier = Modifier.fillMaxSize()
                        )
                    }
                    WelcomeCardType.Mini2DRoomCard -> Mini2DRoomPreviewCard()
                    WelcomeCardType.MiniApartmentCard -> MiniApartmentPreviewCard()
                    WelcomeCardType.MiniPdfExportCard -> MiniPdfExportPreviewCard()
                }

                Surface(
                    color = DeepNavy.copy(alpha = 0.80f),
                    shape = RoundedCornerShape(8.dp),
                    modifier = Modifier
                        .align(Alignment.BottomStart)
                        .padding(6.dp)
                ) {
                    Text(
                        text = card.badge,
                        color = Color.White,
                        fontSize = 10.sp,
                        fontWeight = FontWeight.SemiBold,
                        modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                    )
                }
            }
        }
    }
}

@Composable
private fun Mini2DRoomPreviewCard() {
    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color(0xFFF8FAFC))
    ) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            val w = size.width
            val h = size.height
            // Top bar
            drawRect(Color(0xFF0E5A8A), Offset.Zero, Size(w, h * 0.14f))
            // Room rectangle + CAD dimension lines
            val left = w * 0.22f
            val top = h * 0.28f
            val rw = w * 0.56f
            val rh = h * 0.44f
            drawRect(Color(0xFFD2E8F8).copy(alpha = 0.45f), Offset(left, top), Size(rw, rh))
            drawRect(Color(0xFF0F172A), Offset(left, top), Size(rw, rh), style = Stroke(width = 4.5f))
            // Green door arc on bottom wall
            drawLine(Color(0xFFF8FAFC), Offset(left + rw * 0.2f, top + rh), Offset(left + rw * 0.55f, top + rh), strokeWidth = 6f)
            drawLine(Color(0xFF059669), Offset(left + rw * 0.2f, top + rh), Offset(left + rw * 0.2f, top + rh - rw * 0.35f), strokeWidth = 3f)
            drawArc(
                color = Color(0xFF059669),
                startAngle = -90f,
                sweepAngle = 90f,
                useCenter = false,
                topLeft = Offset(left + rw * 0.2f - rw * 0.35f, top + rh - rw * 0.35f),
                size = Size(rw * 0.7f, rw * 0.7f),
                style = Stroke(width = 2f)
            )
            // Blue window on top wall
            drawLine(Color(0xFF0284C7), Offset(left + rw * 0.25f, top), Offset(left + rw * 0.75f, top), strokeWidth = 5f)
            // Dimension pill top & right
            drawRoundRect(Color.White, Offset(w * 0.35f, top - 18f), Size(w * 0.3f, 12f), CornerRadius(6f, 6f))
            drawRoundRect(Color(0xFF64748B), Offset(w * 0.35f, top - 18f), Size(w * 0.3f, 12f), CornerRadius(6f, 6f), style = Stroke(1.2f))
            // Corner handles
            listOf(
                Offset(left, top), Offset(left + rw, top),
                Offset(left + rw, top + rh), Offset(left, top + rh)
            ).forEach { pt ->
                drawCircle(Color(0xFF0E5A8A), radius = 4.5f, center = pt)
            }
            // Bottom action bar
            drawRect(Color(0xFFE2E8F0), Offset(0f, h * 0.84f), Size(w, h * 0.16f))
        }
    }
}

@Composable
private fun MiniApartmentPreviewCard() {
    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color(0xFFF1F5F9))
    ) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            val w = size.width
            val h = size.height
            drawRect(Color(0xFF0E5A8A), Offset.Zero, Size(w, h * 0.13f))
            // 3 snapped rooms
            val r1 = Pair(Offset(w * 0.12f, h * 0.24f), Size(w * 0.44f, h * 0.34f))
            val r2 = Pair(Offset(w * 0.59f, h * 0.24f), Size(w * 0.29f, h * 0.24f))
            val r3 = Pair(Offset(w * 0.12f, h * 0.61f), Size(w * 0.76f, h * 0.19f))
            listOf(r1, r2, r3).forEachIndexed { idx, (tl, sz) ->
                val fill = if (idx == 0) Color(0xFFD2E8F8) else Color(0xFFE2E8F0)
                val stroke = if (idx == 0) Color(0xFF0E5A8A) else Color(0xFF1E293B)
                drawRect(fill, tl, sz)
                drawRect(stroke, tl, sz, style = Stroke(width = 3.5f))
            }
            // Doors connecting rooms
            drawLine(Color(0xFF059669), Offset(w * 0.56f, h * 0.34f), Offset(w * 0.59f, h * 0.34f), strokeWidth = 5f, cap = StrokeCap.Round)
            drawLine(Color(0xFF059669), Offset(w * 0.34f, h * 0.58f), Offset(w * 0.34f, h * 0.61f), strokeWidth = 5f, cap = StrokeCap.Round)
            // Bottom bar
            drawRect(Color.White, Offset(0f, h * 0.86f), Size(w, h * 0.14f))
        }
    }
}

@Composable
private fun MiniPdfExportPreviewCard() {
    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color(0xFF1E293B))
    ) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            val w = size.width
            val h = size.height
            // Crisp white A4 sheet inside dark preview
            val pad = w * 0.11f
            val sheetW = w - pad * 2f
            val sheetH = h * 0.76f
            val sheetTop = h * 0.10f
            drawRoundRect(Color.White, Offset(pad, sheetTop), Size(sheetW, sheetH), CornerRadius(6f, 6f))
            // Title header bar on PDF
            drawRect(Color(0xFF0E5A8A), Offset(pad + 6f, sheetTop + 8f), Size(sheetW - 12f, 10f))
            // Blueprint plan box
            drawRect(
                Color(0xFF334155),
                Offset(pad + 10f, sheetTop + 26f),
                Size(sheetW - 20f, sheetH * 0.42f),
                style = Stroke(width = 2f)
            )
            // Mini room lines inside PDF
            drawLine(
                Color(0xFF0E5A8A),
                Offset(pad + sheetW * 0.52f, sheetTop + 26f),
                Offset(pad + sheetW * 0.52f, sheetTop + 26f + sheetH * 0.42f),
                strokeWidth = 2f
            )
            // Room summary table lines
            val tableTop = sheetTop + 34f + sheetH * 0.42f
            for (row in 0..3) {
                val y = tableTop + row * 10f
                drawLine(Color(0xFF94A3B8), Offset(pad + 10f, y), Offset(pad + sheetW - 10f, y), strokeWidth = 1.5f)
            }
            // Emerald DXF pill
            drawRoundRect(EmeraldAccent, Offset(pad + 8f, sheetTop + sheetH - 18f), Size(sheetW * 0.4f, 11f), CornerRadius(5f, 5f))
        }
    }
}
