package com.mediaviewer.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.Image
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.filled.*
import androidx.compose.material.icons.outlined.BookmarkBorder
import androidx.compose.material.icons.outlined.FavoriteBorder
import androidx.compose.material3.Icon
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.Text
import androidx.compose.ui.Alignment
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.sp
import com.mediaviewer.ui.theme.CircleShape
import org.jetbrains.compose.resources.DrawableResource
import org.jetbrains.compose.resources.painterResource
import com.mediaviewer.resources.*
import androidx.compose.foundation.layout.Box
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawOutline
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.unit.dp
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin
import kotlin.random.Random

/**
 * Babyfur theme (prototype branch only): solid pastel pages with big
 * scribbly doodle stars instead of the space sky, chunky toy-like buttons
 * (a pastel body, a darker lip under it, a gloss band and plush stitching)
 * instead of glass, plum text instead of white, and toys on the shortcut
 * wheel. Everything keys off [ON], so the theme is one switch.
 */
object Babyfur {
    const val ON = true

    /** Text and icon color: a soft dark plum (black and white both look harsh on pastels). */
    val ink = Color(0xFF5A4870)

    /** The theme's pastels, for things with no color of their own. */
    val palette = listOf(
        Color(0xFFFFB8D2), Color(0xFFB9D9FF), Color(0xFFFFE38A),
        Color(0xFFA8EBCB), Color(0xFFD3C2FF), Color(0xFFFFC9A8)
    )

    /** Brighter crayon colors for the doodles drawn on the pages. */
    val doodleColors = listOf(
        Color(0xFFFF9EC4), Color(0xFF8FC3FF), Color(0xFFFFD36E),
        Color(0xFF7FDDB0), Color(0xFFB9A2FF), Color(0xFFFFB088)
    )

    /** A pastel of [c]'s hue at [lightness] (0..1). Grays and near-blacks
     *  (no hue to keep) become the theme's lilac. */
    fun pastel(c: Color, lightness: Float = 0.84f): Color {
        val r = c.red; val g = c.green; val b = c.blue
        val mx = max(r, max(g, b)); val mn = min(r, min(g, b))
        val d = mx - mn
        if (d < 0.08f) return lerp(Color(0xFFC9B6FF), Color.White, ((lightness - 0.84f) * 3f).coerceIn(0f, 0.8f))
        val h = when (mx) {
            r -> 60f * (((g - b) / d) % 6f)
            g -> 60f * ((b - r) / d + 2f)
            else -> 60f * ((r - g) / d + 4f)
        }.let { if (it < 0f) it + 360f else it }
        return Color.hsl(h, 0.85f, lightness.coerceIn(0f, 0.97f))
    }

    /** The darker lip under a toy of color [c]. */
    fun lip(c: Color): Color = lerp(c, Color(0xFF6B4F86), 0.22f)
}

/** A toy button/panel body in [tint]'s pastel: the darker lip under it, a
 *  soft top-to-bottom fill, a gloss band and (on bigger ones) stitching. */
fun Modifier.toyFill(tint: Color, shape: Shape, strong: Boolean = false, lightness: Float = if (strong) 0.78f else 0.86f): Modifier {
    val c = Babyfur.pastel(tint, lightness)
    val lip = Babyfur.lip(c)
    return this
        .drawBehind {
            val o = shape.createOutline(size, layoutDirection, this)
            translate(top = 4.dp.toPx()) { drawOutline(o, lip) }
        }
        .clip(shape)
        .background(Brush.verticalGradient(listOf(lerp(c, Color.White, 0.35f), c)))
        .drawBehind {
            val h = size.height
            if (h > 18.dp.toPx()) {
                val gh = min(7.dp.toPx(), h * 0.16f)
                drawRoundRect(
                    Color.White.copy(alpha = 0.55f),
                    topLeft = Offset(min(14.dp.toPx(), size.width * 0.1f), 3.dp.toPx()),
                    size = Size(size.width * 0.45f, gh), cornerRadius = CornerRadius(gh / 2f)
                )
            }
            if (size.minDimension > 34.dp.toPx()) {
                val i = 4.5.dp.toPx()
                val inner = shape.createOutline(Size(size.width - 2 * i, size.height - 2 * i), layoutDirection, this)
                translate(i, i) {
                    drawOutline(
                        inner, Color.White.copy(alpha = 0.85f),
                        style = Stroke(
                            width = 1.6.dp.toPx(), cap = StrokeCap.Round,
                            pathEffect = PathEffect.dashPathEffect(floatArrayOf(5.dp.toPx(), 4.dp.toPx()))
                        )
                    )
                }
            }
        }
}

/** The page background: [color]'s pastel with big scribbly crayon stars,
 *  swirls, sparkles and dots drawn over it (they hold still). */
@Composable
fun BabyfurSky(color: Color, modifier: Modifier = Modifier, bottomColor: Color? = null) {
    val top = remember(color) { Babyfur.pastel(color, 0.93f) }
    val bottom = remember(bottomColor) { bottomColor?.let { Babyfur.pastel(it, 0.93f) } }
    Box(
        modifier.drawWithCache {
            val rnd = Random(20261209)
            val w = size.width; val h = size.height
            val unit = min(w, h)
            val doodles = ArrayList<Pair<Path, Pair<Color, Float>>>()
            val hatches = ArrayList<Triple<Path, Path, Color>>()
            fun star(cx: Float, cy: Float, s: Float, rot: Float, jitter: Float): Path {
                val p = Path()
                for (k in 0 until 10) {
                    val rr = (if (k % 2 == 1) s * 0.46f else s) * (1f + (rnd.nextFloat() - 0.5f) * jitter)
                    val a = rot - PI.toFloat() / 2f + k * PI.toFloat() / 5f + (rnd.nextFloat() - 0.5f) * jitter * 0.3f
                    val x = cx + rr * cos(a); val y = cy + rr * sin(a)
                    if (k == 0) p.moveTo(x, y) else p.lineTo(x, y)
                }
                p.close(); return p
            }
            val count = (w * h / (unit * unit) * 7f).toInt().coerceIn(7, 22)
            for (n in 0 until count) {
                val big = n < count / 2
                val s = if (big) unit * (0.14f + rnd.nextFloat() * 0.11f) else unit * (0.045f + rnd.nextFloat() * 0.05f)
                val cx = rnd.nextFloat() * w; val cy = rnd.nextFloat() * h
                val rot = rnd.nextFloat() * 1.2f
                val col = Babyfur.doodleColors[n % Babyfur.doodleColors.size]
                val outline = star(cx, cy, s, rot, 0.12f)
                doodles += outline to (col to max(3.dp.toPx(), s * 0.1f))
                doodles += star(cx, cy, s, rot, 0.16f) to (col.copy(alpha = 0.7f) to max(2.dp.toPx(), s * 0.055f))
                if (big || rnd.nextBoolean()) {
                    val z = Path(); val step = s * 0.18f
                    var y = cy - s
                    while (y < cy + s) { z.moveTo(cx - s - 4f, y); z.lineTo(cx + s + 4f, y + step * 0.9f); y += step }
                    hatches += Triple(outline, z, col.copy(alpha = 0.5f))
                }
            }
            val spirals = (0 until 3).map {
                val cx = rnd.nextFloat() * w; val cy = rnd.nextFloat() * h; val s = unit * (0.04f + rnd.nextFloat() * 0.03f)
                val p = Path(); p.moveTo(cx, cy)
                var t = 0f
                while (t < 14f) { val rr = s * t / 14f; p.lineTo(cx + rr * cos(t), cy + rr * sin(t)); t += 0.35f }
                p to Babyfur.doodleColors[(it + 2) % Babyfur.doodleColors.size]
            }
            val dots = (0 until 18).map { Triple(Offset(rnd.nextFloat() * w, rnd.nextFloat() * h), (2f + rnd.nextFloat() * 3f) * density, Babyfur.doodleColors[it % 6]) }
            val fill = if (bottom != null) Brush.verticalGradient(listOf(top, bottom)) else null
            onDrawBehind {
                if (fill != null) drawRect(fill) else drawRect(top)
                for ((outline, z, col) in hatches) clipPath(outline) {
                    drawPath(z, col, style = Stroke(width = 3.dp.toPx(), cap = StrokeCap.Round))
                }
                for ((p, cw) in doodles) drawPath(p, cw.first, style = Stroke(width = cw.second, cap = StrokeCap.Round, join = StrokeJoin.Round))
                for ((p, col) in spirals) drawPath(p, col.copy(alpha = 0.8f), style = Stroke(width = 3.dp.toPx(), cap = StrokeCap.Round))
                for ((o, r, col) in dots) drawCircle(col.copy(alpha = 0.8f), r, o)
            }
        }
    )
}

/** The toy pictures (rendered from prototypes/babyfur-theme/toys.js). */
object BabyfurToys {
    val like get() = Res.drawable.toy_heart
    val send get() = Res.drawable.toy_plane
    val repost get() = Res.drawable.toy_ring
    val quote get() = Res.drawable.toy_blocks
    val download get() = Res.drawable.toy_bucket
    val block get() = Res.drawable.toy_stop
    val bookmark get() = Res.drawable.toy_chest
    val gif get() = Res.drawable.toy_tv
    val edit get() = Res.drawable.toy_crayon
    val star get() = Res.drawable.toy_star_plush

    private var byIcon: Map<ImageVector, DrawableResource>? = null

    /** The toy that stands in for [icon], if there is one. Small utility
     *  marks (close, back, add, check, rating stars) stay plain icons. */
    fun forIcon(icon: ImageVector): DrawableResource? {
        val m = byIcon ?: mapOf(
            Icons.Filled.Favorite to Res.drawable.toy_heart,
            Icons.Outlined.FavoriteBorder to Res.drawable.toy_heart,
            Icons.Filled.Bookmark to Res.drawable.toy_chest,
            Icons.Outlined.BookmarkBorder to Res.drawable.toy_chest,
            Icons.Filled.Repeat to Res.drawable.toy_ring,
            Icons.AutoMirrored.Filled.Send to Res.drawable.toy_plane,
            Icons.Filled.Send to Res.drawable.toy_plane,
            Icons.Filled.FormatQuote to Res.drawable.toy_blocks,
            Icons.Filled.Download to Res.drawable.toy_bucket,
            Icons.Filled.Block to Res.drawable.toy_stop,
            Icons.Filled.Edit to Res.drawable.toy_crayon,
            Icons.Filled.StickyNote2 to Res.drawable.toy_crayon,
            Icons.Filled.Search to Res.drawable.toy_rattle,
            Icons.Filled.Groups to Res.drawable.toy_teddy,
            Icons.Filled.Person to Res.drawable.toy_teddy,
            Icons.Filled.Chat to Res.drawable.toy_bubble,
            Icons.Filled.ChatBubble to Res.drawable.toy_bubble,
            Icons.Filled.Email to Res.drawable.toy_envelope,
            Icons.Filled.CalendarMonth to Res.drawable.toy_calendar,
            Icons.Filled.History to Res.drawable.toy_clock,
            Icons.Filled.Schedule to Res.drawable.toy_clock,
            Icons.Filled.Timer to Res.drawable.toy_clock,
            Icons.Filled.Calculate to Res.drawable.toy_abacus,
            Icons.Filled.Settings to Res.drawable.toy_pinwheel,
            Icons.Filled.Notifications to Res.drawable.toy_bell,
            Icons.Filled.Home to Res.drawable.toy_house,
            Icons.Filled.Public to Res.drawable.toy_balloon,
            Icons.Filled.Inventory2 to Res.drawable.toy_chest,
            Icons.Filled.Bedtime to Res.drawable.toy_moon,
            Icons.Filled.Cloud to Res.drawable.toy_cloud,
        ).also { byIcon = it }
        return m[icon]
    }
}

/** Icon, but in Babyfur the app's everyday icons are little toys instead
 *  (see [BabyfurToys.forIcon]); everything else is the same icon. */
@Composable
fun ToyIcon(imageVector: ImageVector, contentDescription: String?, modifier: Modifier = Modifier, tint: Color = LocalContentColor.current) {
    val toy = if (Babyfur.ON) BabyfurToys.forIcon(imageVector) else null
    if (toy == null) { Icon(imageVector, contentDescription, modifier, tint); return }
    // (The toy art has room around it, so it's drawn bigger than the icon.)
    Image(
        painterResource(toy), contentDescription,
        modifier.size(24.dp).graphicsLayer { scaleX = 1.75f; scaleY = 1.75f }
    )
}

@Composable
fun ToyIcon(painter: Painter, contentDescription: String?, modifier: Modifier = Modifier, tint: Color = LocalContentColor.current) =
    Icon(painter, contentDescription, modifier, tint)

@Composable
fun ToyIcon(bitmap: ImageBitmap, contentDescription: String?, modifier: Modifier = Modifier, tint: Color = LocalContentColor.current) =
    Icon(bitmap, contentDescription, modifier, tint)

/** A row's name in Babyfur: big, chunky, plum, with a pink crayon squiggle under it. */
@Composable
fun BabyfurRowTitle(label: String, edge: Dp, headerTop: Dp?, onEdit: (() -> Unit)?, trailing: (@Composable () -> Unit)?) {
    Row(
        Modifier.fillMaxWidth().padding(horizontal = edge).padding(top = headerTop ?: 16.dp, bottom = 14.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            label, color = Babyfur.ink, fontSize = 22.sp, fontWeight = FontWeight.Bold,
            maxLines = 1, overflow = TextOverflow.Ellipsis,
            modifier = Modifier.widthIn(max = 280.dp).drawBehind {
                val y = size.height + 2.dp.toPx()
                val amp = 2.2.dp.toPx(); val wave = 8.dp.toPx()
                val p = Path(); p.moveTo(0f, y)
                var x = 0f; var up = true
                while (x < size.width) {
                    p.quadraticTo(x + wave / 2f, if (up) y - amp * 2f else y + amp * 2f, x + wave, y)
                    x += wave; up = !up
                }
                drawPath(p, Color(0xFFFF9EC4), style = Stroke(width = 3.dp.toPx(), cap = StrokeCap.Round))
            }
        )
        if (onEdit != null) Box(
            Modifier.padding(start = 6.dp).size(32.dp).clip(CircleShape).clickable { onEdit() },
            contentAlignment = Alignment.Center
        ) { ToyIcon(Icons.Filled.Edit, contentDescription = "Edit", modifier = Modifier.size(16.dp)) }
        Spacer(Modifier.weight(1f))
        trailing?.invoke()
    }
}
