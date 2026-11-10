package com.trnzdeus.reed.ui

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.sp
import com.trnzdeus.reed.ui.theme.Cream
import com.trnzdeus.reed.ui.theme.DarkSurface
import com.trnzdeus.reed.ui.theme.Manrope
import com.trnzdeus.reed.ui.theme.PanelKey
import com.trnzdeus.reed.ui.theme.PanelMuted
import com.trnzdeus.reed.ui.theme.PanelTrack
import com.trnzdeus.reed.ui.theme.ReedText

// Small controls for Reed's dark panels (design.md "Preparing books"). Every one is at least 48 dp to touch.

/** A switch: a cream thumb on a dark track (on = cream track, dark thumb). Only the knob; see [DarkSwitchRow]. */
@Composable
fun DarkSwitch(checked: Boolean, modifier: Modifier = Modifier) {
    val track by animateColorAsState(if (checked) Cream else PanelTrack, tween(180), label = "track")
    val thumb by animateColorAsState(if (checked) DarkSurface else PanelMuted, tween(180), label = "thumb")
    val x by animateDpAsState(if (checked) 20.dp else 0.dp, tween(180), label = "thumbX")
    Box(modifier.size(44.dp, 24.dp).clip(CircleShape).background(track).padding(3.dp)) {
        Box(Modifier.offset(x = x).size(18.dp).clip(CircleShape).background(thumb))
    }
}

/** A whole row that toggles: label (and an optional caption) on the left, the switch on the right. */
@Composable
fun DarkSwitchRow(label: String, checked: Boolean, onChange: (Boolean) -> Unit, modifier: Modifier = Modifier, caption: String? = null) {
    Row(
        modifier
            .fillMaxWidth()
            .heightIn(min = 52.dp)
            .clip(RoundedCornerShape(14.dp))
            .toggleable(value = checked, role = Role.Switch, onValueChange = onChange)
            .padding(vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(label, color = Cream, fontFamily = Manrope, fontWeight = FontWeight.Medium, fontSize = 14.5.sp)
            caption?.let { Text(it, color = PanelMuted, fontFamily = Manrope, fontSize = 12.5.sp, modifier = Modifier.padding(top = 2.dp)) }
        }
        DarkSwitch(checked, Modifier.padding(start = 12.dp))
    }
}

/** A checkbox: a rounded square outline; ticked = cream fill with a dark tick. Only the box (the row toggles it). */
@Composable
fun DarkCheckbox(checked: Boolean, modifier: Modifier = Modifier) {
    Box(
        modifier
            .size(22.dp)
            .clip(RoundedCornerShape(6.dp))
            .background(if (checked) Cream else Color.Transparent)
            .border(1.5.dp, if (checked) Cream else PanelKey, RoundedCornerShape(6.dp)),
        contentAlignment = Alignment.Center,
    ) {
        if (checked) Text("✓", color = DarkSurface, fontFamily = Manrope, fontWeight = FontWeight.Bold, fontSize = 14.sp)
    }
}

/** A quick-choice chip: outlined; on = cream. */
@Composable
fun DarkChip(label: String, on: Boolean, onClick: () -> Unit, modifier: Modifier = Modifier) {
    Box(
        modifier
            .heightIn(min = 48.dp)
            .clip(CircleShape)
            .clickable(role = Role.Button, onClick = onClick)
            .padding(vertical = 6.dp),
        contentAlignment = Alignment.Center,
    ) {
        Box(
            Modifier
                .clip(CircleShape)
                .background(if (on) Cream else Color.Transparent)
                .border(1.dp, if (on) Cream else PanelKey, CircleShape)
                .padding(horizontal = 14.dp, vertical = 8.dp),
        ) {
            Text(label, color = if (on) DarkSurface else Cream, fontFamily = Manrope, fontWeight = FontWeight.SemiBold, fontSize = 13.5.sp)
        }
    }
}

/** A segmented choice (as the Aa panel's Highlight): a dark track; the chosen option is a cream pill with dark text. */
@Composable
fun <T> DarkSegmented(
    options: List<T>,
    selected: T,
    label: @Composable (T) -> String,
    onSelect: (T) -> Unit,
    modifier: Modifier = Modifier,
    textSize: TextUnit = 15.sp,
) {
    Row(
        modifier
            .height(56.dp) // each option 48 dp to touch
            .background(PanelTrack, RoundedCornerShape(28.dp))
            .padding(4.dp)
            .selectableGroup(),
    ) {
        options.forEach { option ->
            val on = option == selected
            Box(
                Modifier
                    .weight(1f)
                    .fillMaxHeight()
                    .clip(RoundedCornerShape(24.dp))
                    .background(if (on) Cream else Color.Transparent)
                    .selectable(selected = on, role = Role.RadioButton) { onSelect(option) },
                contentAlignment = Alignment.Center,
            ) {
                Text(label(option), color = if (on) DarkSurface else Cream, fontFamily = Manrope, fontWeight = FontWeight.SemiBold, fontSize = textSize,
                    maxLines = 1)
            }
        }
    }
}

/** The main button of a dark panel: a cream pill. Disabled = dimmed, not tappable. */
@Composable
fun CreamButton(label: String, onClick: () -> Unit, modifier: Modifier = Modifier, enabled: Boolean = true) {
    Box(
        modifier
            .heightIn(min = 48.dp)
            .clip(CircleShape)
            .background(if (enabled) Cream else Cream.copy(alpha = 0.35f))
            .clickable(enabled = enabled, role = Role.Button, onClick = onClick)
            .padding(horizontal = 22.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(label, color = DarkSurface, fontFamily = Manrope, fontWeight = FontWeight.Bold, fontSize = 15.sp)
    }
}

/** A text button on a dark panel ("Cancel", "Prepare…"). */
@Composable
fun PanelTextButton(label: String, onClick: () -> Unit, modifier: Modifier = Modifier) {
    Box(
        modifier.heightIn(min = 48.dp).clip(CircleShape).clickable(role = Role.Button, onClick = onClick).padding(horizontal = 14.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(label, color = Cream, fontFamily = Manrope, fontWeight = FontWeight.SemiBold, fontSize = 15.sp)
    }
}

/** A mono technical label in capitals (design.md), in the secondary colour. */
@Composable
fun MonoLabel(text: String, modifier: Modifier = Modifier, color: Color = PanelKey) {
    Text(text.uppercase(), color = color, style = ReedText.mono.copy(fontSize = 10.5.sp, letterSpacing = 0.14.em, fontWeight = FontWeight.Normal),
        maxLines = 1, modifier = modifier)
}

/** Space between a panel's groups. */
val PanelGap = 18.dp
/** Horizontal room between chips. */
val ChipGap = Arrangement.spacedBy(8.dp)
/** The width of the small things after a chapter's length (its dot, or the thin preparing line). */
val StatusWidth = 18.dp

@Composable
internal fun WidthSpacer(width: androidx.compose.ui.unit.Dp) = androidx.compose.foundation.layout.Spacer(Modifier.width(width))
