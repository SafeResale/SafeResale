package com.saferesale.app.ui.components

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.draw.clip
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.*
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.*
import com.saferesale.app.ui.theme.*

private val graphite = Color(0xFF203334)

@Composable
fun InkPanel(modifier: Modifier = Modifier, content: @Composable BoxScope.() -> Unit) {
    Box(modifier.fillMaxWidth().clip(RoundedCornerShape(26.dp))
        .background(Brush.linearGradient(listOf(graphite, BrandInk)))) {
        Canvas(Modifier.matchParentSize()) {
            repeat(4) {
                drawCircle(BrandLime.copy(alpha = .09f), size.width * (.26f + .085f * it),
                    Offset(size.width, 0f), style = Stroke(1.dp.toPx()))
            }
        }
        CompositionLocalProvider(LocalContentColor provides Color.White) { content() }
    }
}

// Draw at the device's native density, with the same proportions in both hero sizes.
@Composable
fun GearArt(modifier: Modifier) {
    Canvas(modifier) {
        val unit = minOf(size.width / 190f, size.height / 150f)
        withTransform({
            translate((size.width - 190 * unit) / 2, (size.height - 150 * unit) / 2)
            scale(unit, unit, Offset.Zero)
        }) {
            fun slab(x: Float, y: Float, w: Float, h: Float, radius: Float, a: Color, b: Color, c: Color? = null, d: Color? = null) {
                drawRoundRect(Brush.linearGradient(listOfNotNull(a,b,c,d), Offset(x,y), Offset(x+w,y+h)),
                    Offset(x,y), Size(w,h), CornerRadius(radius))
            }
            drawCircle(BrandLime, 59f, Offset(96f,75f))
            rotate(-17f, Offset(69f,75f)) {
                slab(36f,16f,67f,121f,13f,Color.White,graphite,Color.White,BrandInk)
                slab(36f,15f,64f,119f,12f,Color.White, Color(0xFFB7C6C1),Color.White)
                slab(40f,20f,33f,33f,9f,Color.White,Color(0xFF889A95))
                for (p in listOf(Offset(49f,29f),Offset(49f,44f),Offset(64f,36f))) {
                    drawCircle(BrandInk,7f,p)
                    drawCircle(graphite,4f,p)
                    drawCircle(Color.White,.95f,p-Offset(1f,1f))
                }
                drawCircle(Color.White, 2f, Offset(64f,25f))
                drawArc(BrandInk,35f,275f,false,Offset(60f,70f),Size(16f,16f),style=Stroke(3f, cap=StrokeCap.Round))
            }
            rotate(23f, Offset(131f,90f)) {
                drawArc(BrandInk,155f,230f,false,Offset(96f,45f),Size(70f,81f),style=Stroke(13f))
                drawArc(Color(0xFF63716F),180f,180f,false,Offset(91f,40f),Size(80f,91f),style=Stroke(2f))
                for (x in listOf(88f,146f)) {
                    slab(x,87f,28f,45f,13f,graphite,Color.Black)
                    slab(x+2f,88f,21f,43f,11f,Color(0xFF657672),BrandInk,graphite)
                    slab(x+5f,92f,15f,35f,8f,graphite,Color.Black)
                    drawCircle(BrandLime,2f,Offset(x+12f,110f))
                }
            }
            for (p in listOf(Offset(18f,37f), Offset(151f,19f), Offset(66f,139f))) {
                val r = if (p.x == 66f) 6f else 10f
                drawPath(Path().apply {
                    moveTo(p.x,p.y-r)
                    for (i in listOf(1f,-1f)) {
                        quadraticBezierTo(p.x,p.y,p.x+r*i,p.y)
                        quadraticBezierTo(p.x,p.y,p.x,p.y+r*i)
                    }
                },Color.White)
            }
        }
    }
}

@Composable
fun Steps(current: Int) {
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        listOf("Details","Photos","Verification").forEachIndexed { index, label ->
            Column(Modifier.weight(1f)) {
                Box(Modifier.fillMaxWidth().height(5.dp).clip(RoundedCornerShape(4.dp))
                    .background(if (index <= current) BrandLime else MaterialTheme.colorScheme.outlineVariant))
                Text(label, Modifier.padding(top = 6.dp), style = MaterialTheme.typography.labelMedium,
                    fontWeight = if (index == current) FontWeight.ExtraBold else FontWeight.Medium,
                    color = if (index == current) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
}

@Composable
fun ScorePanel(score: Int?, label: String, title: String, subtitle: String) {
    var ready by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) { ready = true }
    val progress by animateFloatAsState(if (ready) (score ?: 0) / 100f else 0f, tween(850), label = "Score")
    InkPanel {
        Row(Modifier.fillMaxWidth().padding(20.dp), verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(18.dp)) {
            if (score != null) Box(Modifier.size(102.dp), contentAlignment = Alignment.Center) {
                Canvas(Modifier.fillMaxSize().padding(5.dp)) {
                    val stroke = Stroke(8.dp.toPx(), cap = StrokeCap.Round)
                    drawCircle(Color.White.copy(.16f), style = stroke)
                    drawArc(BrandLime, -90f, progress * 360, false, style = stroke)
                }
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Text(score.toString(), style = MaterialTheme.typography.headlineLarge, color = Color.White)
                    Text("of 100", style = MaterialTheme.typography.labelMedium, color = Color.White.copy(.8f))
                }
            }
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(5.dp)) {
                Text(label.uppercase(), color = BrandLime, style = MaterialTheme.typography.labelMedium, letterSpacing = 1.sp)
                Text(title, style = MaterialTheme.typography.titleLarge, color = Color.White)
                if (subtitle.isNotBlank()) Text(subtitle, style = MaterialTheme.typography.bodySmall, color = Color.White.copy(.82f))
            }
        }
    }
}
