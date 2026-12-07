package com.pebble.battery

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.Remove
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/*
 * The Pebble panel kit. Every bottom sheet is built from these pieces, the same way the Menu is:
 *   PanelTitle   title (and an optional round Back button)
 *   Tiles / Tile a row of big square buttons for the things you do most (one tap, thumb-sized)
 *   PanelGroup   a soft rounded card that holds rows
 *   PanelRow     icon, title, optional second line, optional control on the right. At least 56dp tall.
 *   PanelToggle  a row with a switch; the whole row is the tap target
 *   PanelControl a row with a control underneath it, full width (segmented choices are never squeezed to the right)
 *   WideSegmented  equal-width choices, 40dp tall
 *   BigButton    a 52dp pill for the main action, always at the bottom of the panel
 * Everything is sized for a thumb and sits in the lower half of the screen.
 */

@Composable
fun PanelTitle(title: String, sub: String? = null, onBack: (() -> Unit)? = null) = Row(
    Modifier.fillMaxWidth().padding(bottom = 14.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp),
) {
    if (onBack != null) Box(Modifier.bouncy(onClick = onBack).size(44.dp).clip(CircleShape).background(PB.Chip), contentAlignment = Alignment.Center) {
        Icon(PmIcons.Back, "Back", Modifier.size(20.dp), PB.Blue)
    }
    Column(Modifier.weight(1f)) {
        Text(title, fontSize = 22.sp, fontWeight = FontWeight.ExtraBold, color = PB.Ink, maxLines = 1, overflow = TextOverflow.Ellipsis)
        if (sub != null) Text(sub, fontSize = 12.sp, color = PB.Muted, lineHeight = 16.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
    }
}

@Composable
fun Tile(icon: ImageVector, label: String, modifier: Modifier = Modifier, on: Boolean = false, enabled: Boolean = true, onClick: () -> Unit) {
    val bg by animateColorAsState(if (on) PB.Blue else PB.Chip, tween(240), label = "tileBg")
    Column(modifier.bouncy(enabled = enabled, onClick = onClick), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Box(Modifier.fillMaxWidth().height(56.dp).clip(RoundedCornerShape(20.dp)).background(bg), contentAlignment = Alignment.Center) {
            Icon(icon, label, Modifier.size(22.dp), if (on) PB.OnAccent else if (enabled) PB.Blue else PB.Muted.copy(.5f))
        }
        Text(label, fontSize = 12.sp, color = PB.Ink, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

/** A row of equal tiles. Put [Tile]s inside with Modifier.weight(1f). */
@Composable
fun Tiles(content: @Composable RowScope.() -> Unit) = Row(Modifier.fillMaxWidth().staggerIn(0), horizontalArrangement = Arrangement.spacedBy(10.dp), content = content)

@Composable
fun PanelGroup(content: @Composable ColumnScope.() -> Unit) = Column(
    Modifier.fillMaxWidth().padding(top = 14.dp).staggerIn(1, 70).clip(RoundedCornerShape(24.dp)).background(PB.Chip).padding(4.dp), content = content,
)

@Composable
fun PanelRow(
    title: String, icon: ImageVector? = null, sub: String? = null, subLines: Int = 2, tint: Color = PB.Blue,
    leading: (@Composable () -> Unit)? = null, trailing: (@Composable () -> Unit)? = null,
    onLongClick: (() -> Unit)? = null, onClick: (() -> Unit)? = null,
) {
    val base = Modifier.fillMaxWidth().clip(RoundedCornerShape(18.dp))
    Row(
        (if (onClick != null || onLongClick != null) base.bouncy(onLongClick = onLongClick, onClick = onClick ?: {}) else base)
            .padding(horizontal = 14.dp, vertical = 13.dp).heightIn(min = 30.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        if (leading != null) leading() else if (icon != null) Icon(icon, null, Modifier.size(22.dp), tint)
        Column(Modifier.weight(1f)) {
            Text(title, fontSize = 15.sp, fontWeight = FontWeight.SemiBold, color = PB.Ink)
            if (sub != null) Text(sub, fontSize = 12.sp, color = PB.Muted, lineHeight = 16.sp, maxLines = subLines, overflow = TextOverflow.Ellipsis)
        }
        trailing?.invoke()
    }
}

@Composable
fun PanelToggle(title: String, sub: String?, checked: Boolean, icon: ImageVector? = null, onChange: (Boolean) -> Unit) =
    PanelRow(title, icon, sub, subLines = 4, trailing = { PBSwitch(checked, onChange) }, onClick = { onChange(!checked) })

/** A row with its control on a line of its own, full width, so choices are big enough to hit with a thumb. */
@Composable
fun PanelControl(title: String, icon: ImageVector? = null, sub: String? = null, content: @Composable () -> Unit) = Column(
    Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 12.dp), verticalArrangement = Arrangement.spacedBy(10.dp),
) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(16.dp)) {
        if (icon != null) Icon(icon, null, Modifier.size(22.dp), PB.Blue)
        Column {
            Text(title, fontSize = 15.sp, fontWeight = FontWeight.SemiBold, color = PB.Ink)
            if (sub != null) Text(sub, fontSize = 12.sp, color = PB.Muted, lineHeight = 16.sp)
        }
    }
    content()
}

@Composable
fun WideSegmented(options: List<String>, selected: Int, onSelect: (Int) -> Unit) = Row(
    Modifier.fillMaxWidth().clip(RoundedCornerShape(50)).background(PB.Card).padding(3.dp), horizontalArrangement = Arrangement.spacedBy(2.dp),
) {
    options.forEachIndexed { i, o ->
        val on = i == selected
        val bg by animateColorAsState(if (on) PB.Blue else Color.Transparent, tween(220), label = "wsegBg")
        val fg by animateColorAsState(if (on) PB.OnAccent else PB.Muted, tween(220), label = "wsegFg")
        Box(Modifier.weight(1f).height(40.dp).clip(RoundedCornerShape(50)).background(bg).bouncy { onSelect(i) }, contentAlignment = Alignment.Center) {
            Text(o, fontSize = 13.sp, fontWeight = FontWeight.Bold, color = fg, maxLines = 1)
        }
    }
}

@Composable
fun BigButton(text: String, modifier: Modifier = Modifier, primary: Boolean = true, danger: Boolean = false, enabled: Boolean = true, onClick: () -> Unit) {
    val bg = when { danger -> PB.Danger.copy(.14f); primary -> PB.Blue; else -> PB.Chip }
    val fg = when { danger -> PB.Danger; primary -> PB.OnAccent; else -> PB.Blue }
    Box(
        modifier.bouncy(enabled = enabled, onClick = onClick).height(52.dp).clip(RoundedCornerShape(26.dp)).background(bg).alpha(if (enabled) 1f else .5f),
        contentAlignment = Alignment.Center,
    ) { Text(text, color = fg, fontSize = 15.sp, fontWeight = FontWeight.Bold) }
}

@Composable
fun PanelHint(text: String) = Text(text, fontSize = 12.sp, color = PB.Muted, lineHeight = 16.sp, modifier = Modifier.padding(start = 6.dp, end = 6.dp, top = 12.dp))

/** The minus / value / plus control used for text size. */
@Composable
fun Stepper(value: String, onMinus: () -> Unit, onPlus: () -> Unit) = Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
    Box(Modifier.bouncy(onClick = onMinus).size(40.dp).clip(CircleShape).background(PB.Card), contentAlignment = Alignment.Center) { Icon(Icons.Outlined.Remove, "Smaller", Modifier.size(20.dp), PB.Blue) }
    Text(value, fontSize = 14.sp, fontWeight = FontWeight.Bold, color = PB.Ink, modifier = Modifier.widthIn(min = 44.dp), textAlign = androidx.compose.ui.text.style.TextAlign.Center)
    Box(Modifier.bouncy(onClick = onPlus).size(40.dp).clip(CircleShape).background(PB.Card), contentAlignment = Alignment.Center) { Icon(Icons.Outlined.Add, "Larger", Modifier.size(20.dp), PB.Blue) }
}

// Old names used by the Menu, kept so Simple.kt reads the same.
@Composable fun MenuGroup(content: @Composable ColumnScope.() -> Unit) = PanelGroup(content)
@Composable fun MenuItem(icon: ImageVector, label: String, sub: String? = null, onClick: () -> Unit) = PanelRow(label, icon, sub, subLines = 1, onClick = onClick)

/** A 44 dp button for compact cards (the update prompt). */
@Composable
fun SmallButton(text: String, modifier: Modifier = Modifier, primary: Boolean = true, enabled: Boolean = true, onClick: () -> Unit) {
    val bg = if (primary) PB.Blue else PB.Chip
    val fg = if (primary) PB.OnAccent else PB.Blue
    Box(modifier.bouncy(enabled = enabled, onClick = onClick).height(44.dp).clip(RoundedCornerShape(22.dp)).background(bg).alpha(if (enabled) 1f else .6f), contentAlignment = Alignment.Center) {
        Text(text, color = fg, fontSize = 14.sp, fontWeight = FontWeight.Bold, maxLines = 1)
    }
}
