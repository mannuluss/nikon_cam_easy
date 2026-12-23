package com.mannuluss.nikoncameasy.ui

import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.FileDownload
import androidx.compose.material.icons.outlined.Image
import androidx.compose.material.icons.outlined.PhotoCamera
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/** Colors of the approved design; the app has a single fixed (dark navy + yellow) theme. */
object Pal {
    val Sun = Color(0xFFFFD045)
    val SunDeep = Color(0xFFFFC01F)
    val SunTrack = Color(0xFFDDA91B)
    val SunSoft = Color(0xFFFFDF80)
    val Ink = Color(0xFF0A1F38)
    val Bg = Color(0xFF0D2541)
    val Card = Color(0xFF1C3B5C)
    val CardLine = Color(0xFF355675)
    val Sheet = Color(0xFF14304F)
    val Muted = Color(0xFFB3C4D7)
    val IdleHero = Color(0xFFE4EAF1)
    val IdleGhost = Color(0xFFD3DCE7)
    val Black = Color(0xFF06101D)
    val BlackCard = Color(0xFF1A2C42)
}

/** Space screens must leave free at the bottom so the last items scroll clear of the floating bar. */
val DockClearance = 120.dp

private val tabs = listOf(
    "Cámara" to Icons.Outlined.PhotoCamera,
    "Fotos" to Icons.Outlined.Image,
    "Descargas" to Icons.Outlined.FileDownload,
)

/** Container shared by the navigation pill and the selection bar. */
@Composable
fun DockSurface(modifier: Modifier = Modifier, content: @Composable () -> Unit) {
    Surface(
        modifier.height(68.dp),
        shape = RoundedCornerShape(34.dp),
        color = Pal.Card,
        border = BorderStroke(1.dp, Pal.CardLine),
        shadowElevation = 12.dp,
    ) { Box(Modifier.padding(7.dp), contentAlignment = Alignment.Center) { content() } }
}

@Composable
fun FloatingNav(tab: Int, onTab: (Int) -> Unit, modifier: Modifier = Modifier) {
    DockSurface(modifier) {
        Row(horizontalArrangement = Arrangement.spacedBy(4.dp), verticalAlignment = Alignment.CenterVertically) {
            tabs.forEachIndexed { i, (label, icon) ->
                val on = i == tab
                Row(
                    Modifier.height(52.dp).clip(CircleShape)
                        .background(if (on) Pal.Sun else Color.Transparent)
                        .clickable(role = Role.Tab) { onTab(i) }
                        .animateContentSize()
                        .then(if (on) Modifier.padding(start = 18.dp, end = 22.dp) else Modifier.width(60.dp)),
                    horizontalArrangement = Arrangement.spacedBy(9.dp, Alignment.CenterHorizontally),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Icon(icon, if (on) null else label, Modifier.size(24.dp), tint = if (on) Pal.Ink else Color(0xFFC6D4E4))
                    if (on) Text(label, color = Pal.Ink, fontSize = 15.sp, fontWeight = FontWeight.Bold, maxLines = 1)
                }
            }
        }
    }
}

@Composable
fun CircleButton(
    icon: ImageVector,
    label: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    bg: Color = Pal.Card,
    fg: Color = Color.White,
    size: Dp = 48.dp,
) {
    Box(
        modifier.size(size).clip(CircleShape).background(bg).clickable(role = Role.Button, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) { Icon(icon, label, Modifier.size(22.dp), tint = fg) }
}

/** Big yellow pill: the main action of a screen. */
@Composable
fun SunButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    icon: ImageVector? = null,
    height: Dp = 64.dp,
    enabled: Boolean = true,
) {
    Button(
        onClick, modifier.height(height), enabled = enabled, shape = CircleShape,
        colors = ButtonDefaults.buttonColors(
            containerColor = Pal.Sun, contentColor = Pal.Ink,
            disabledContainerColor = Pal.Card, disabledContentColor = Pal.Muted,
        ),
    ) {
        if (icon != null) Icon(icon, null, Modifier.padding(end = 10.dp).size(23.dp))
        Text(text, fontSize = 17.sp, fontWeight = FontWeight.Bold, maxLines = 1)
    }
}

/** 44dp filter pill. */
@Composable
fun PillChip(text: String, selected: Boolean, onClick: () -> Unit, leading: (@Composable () -> Unit)? = null) {
    Row(
        Modifier.height(44.dp).clip(CircleShape).background(if (selected) Pal.Sun else Pal.Card)
            .clickable(role = Role.Button, onClick = onClick).padding(horizontal = 17.dp),
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        leading?.invoke()
        Text(text, color = if (selected) Pal.Ink else Color.White, fontSize = 15.sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
    }
}
