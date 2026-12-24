/* Added for OneAEmu on 2026-12-16: the pieces that let Compose content sit inside the One UI (SESL) screens.
 * GPL-3.0; see NOTICE.md.
 * Copied into AEmulator Neo on 2026-12-24 for the OneAEmu style (GPL-3.0; see NOTICE.md and README Credits).
 * Neo changes: the VM-settings embed holder is dropped (Neo has no such screen), and SESL widgets are
 * inflated from a OneUITheme-wrapped context (seslThemed) because Neo activities are ComponentActivity,
 * not AppCompatActivity, and the style must stay an option next to Material 3 and Honeycomb. */
package app.aemu.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.runtime.remember
import androidx.compose.material.icons.outlined.Info
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.verticalScroll
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.res.stringResource
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import app.aemu.R
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView

/** True under a SESL (AppCompat + OneUITheme) activity: SESL widgets can be inflated from its context. */
val LocalSeslHost = compositionLocalOf { false }

/** True inside a [SeslGroup]: the group shows the section title, so the content does not repeat it. */
val LocalInSeslGroup = compositionLocalOf { false }

/** Neo: SESL widgets need a OneUITheme context; Neo activities keep their own theme for the other styles. */
internal fun android.content.Context.seslThemed(): android.content.Context =
    android.view.ContextThemeWrapper(this, R.style.Theme_OneAEmu)

/** One UI's list group: a small gray title, then the rows on a rounded card (SESL's background_color). */
@Composable
fun SeslGroup(title: String?, content: @Composable ColumnScope.() -> Unit) {
    Column(Modifier.fillMaxWidth().padding(bottom = 18.dp)) {
        if (title != null) Text(title, fontSize = 14.sp, fontWeight = FontWeight.SemiBold,
            color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(start = 18.dp, bottom = 8.dp))
        // the card is drawn by hand, not by a Surface, so it hands its text colour down itself
        androidx.compose.runtime.CompositionLocalProvider(androidx.compose.material3.LocalContentColor provides MaterialTheme.colorScheme.onSurface) {
            Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(26.dp)).background(MaterialTheme.colorScheme.surfaceContainer)
                .padding(horizontal = 6.dp, vertical = 8.dp), content = content)
        }
    }
}

/** SESL's own switch (androidx.appcompat.widget.SwitchCompat from sesl-appcompat) in a Compose row. */
@Composable
fun SeslSwitch(checked: Boolean, onCheckedChange: (Boolean) -> Unit, enabled: Boolean = true) {
    val change by rememberUpdatedState(onCheckedChange)
    AndroidView(
        factory = { ctx ->
            androidx.appcompat.widget.SwitchCompat(ctx.seslThemed()).apply {
                // tag = the state Compose last asked for; only a change away from it is the user's
                setOnCheckedChangeListener { v, on -> if (on != v.tag) change(on) }
            }
        },
        update = { v ->
            v.tag = checked
            if (v.isChecked != checked) v.isChecked = checked
            v.isEnabled = enabled
        },
    )
}

/**
 * A SESL (AppCompat) AlertDialog shown from Compose while this is in the composition: One UI's dialog with its
 * buttons, list rows or a text box. Leaving the composition closes it; Back / outside touches call [onDismiss].
 * [items]: rows to tap ([onItem]); with [checkedItem] and [positive] they are radio rows and [onItem] gets the
 * choice when the positive button is pressed. [input]: the starting text of a single-line box, handed to
 * [onPositive]. [onNegative] defaults to [onDismiss]; [cancelable] false ignores Back and outside touches.
 */
@Composable
fun SeslDialog(
    title: CharSequence?,
    message: CharSequence? = null,
    positive: String? = null,
    negative: String? = null,
    neutral: String? = null,
    destructive: Boolean = false,
    cancelable: Boolean = true,
    items: List<CharSequence>? = null,
    checkedItem: Int = -1,
    input: String? = null,
    inputHint: String? = null,
    onItem: (Int) -> Unit = {},
    onPositive: (String) -> Unit = {},
    onNegative: (() -> Unit)? = null,
    onNeutral: () -> Unit = {},
    onDismiss: () -> Unit,
) {
    val ctx = androidx.compose.ui.platform.LocalContext.current
    val dismiss by rememberUpdatedState(onDismiss)
    val pos by rememberUpdatedState(onPositive)
    val item by rememberUpdatedState(onItem)
    val neg by rememberUpdatedState(onNegative ?: onDismiss)
    val neu by rememberUpdatedState(onNeutral)
    androidx.compose.runtime.DisposableEffect(Unit) {
        var box: android.widget.EditText? = null
        var sel = checkedItem
        val b = androidx.appcompat.app.AlertDialog.Builder(ctx.seslThemed())
        if (title != null) b.setTitle(title)
        if (message != null && items != null && checkedItem >= 0) {
            // AlertDialog shows either a message or a list, never both: text and SESL radio buttons in one view
            val dp = ctx.resources.displayMetrics.density
            val group = android.widget.RadioGroup(ctx.seslThemed())
            items.forEachIndexed { i, label ->
                group.addView(androidx.appcompat.widget.AppCompatRadioButton(ctx.seslThemed()).apply {
                    id = android.view.View.generateViewId(); text = label; textSize = 16f
                    minHeight = (48 * dp).toInt(); isChecked = i == checkedItem
                    setOnCheckedChangeListener { _, on -> if (on) { sel = i; if (positive == null) item(i) } }
                })
            }
            val body = android.widget.LinearLayout(ctx.seslThemed()).apply {
                orientation = android.widget.LinearLayout.VERTICAL
                setPadding((24 * dp).toInt(), (4 * dp).toInt(), (24 * dp).toInt(), 0)
                addView(android.widget.TextView(ctx.seslThemed()).apply {
                    text = message; textSize = 15f
                    setTextColor(com.google.android.material.color.MaterialColors.getColor(ctx, android.R.attr.textColorSecondary, 0xFF848487.toInt()))
                    setPadding(0, 0, 0, (8 * dp).toInt())
                })
                addView(group)
            }
            b.setView(android.widget.ScrollView(ctx.seslThemed()).apply { addView(body) })
        } else if (message != null) b.setMessage(message)
        if (items != null && !(message != null && checkedItem >= 0)) {
            val arr = items.toTypedArray()
            when {
                checkedItem >= 0 && positive != null -> b.setSingleChoiceItems(arr, checkedItem) { _, i -> sel = i }
                checkedItem >= 0 -> b.setSingleChoiceItems(arr, checkedItem) { _, i -> item(i) }
                else -> b.setItems(arr) { _, i -> item(i) }
            }
        }
        if (input != null) {
            box = androidx.appcompat.widget.AppCompatEditText(ctx.seslThemed()).apply {
                setText(input); setSelection(input.length); isSingleLine = true; hint = inputHint
            }
            val pad = (24 * ctx.resources.displayMetrics.density).toInt()
            b.setView(android.widget.FrameLayout(ctx.seslThemed()).apply { setPadding(pad, pad / 3, pad, 0); addView(box) })
        }
        if (positive != null) b.setPositiveButton(positive) { _, _ ->
            if (items != null && checkedItem >= 0) item(sel)
            pos(box?.text?.toString() ?: "")
        }
        if (negative != null) b.setNegativeButton(negative) { _, _ -> neg() }
        if (neutral != null) b.setNeutralButton(neutral) { _, _ -> neu() }
        b.setCancelable(cancelable)
        b.setOnCancelListener { dismiss() }
        val d = b.create()
        if (input != null) d.window?.setSoftInputMode(android.view.WindowManager.LayoutParams.SOFT_INPUT_STATE_VISIBLE)
        d.show()
        if (destructive) d.getButton(android.content.DialogInterface.BUTTON_POSITIVE)?.setTextColor(0xFFE63E3E.toInt())
        onDispose { d.setOnCancelListener(null); d.dismiss() }
    }
}

/**
 * A full-screen One UI page shown from Compose: the big centered title of an expanded SESL app bar that scrolls
 * away, and a small bar with Back and the title that fades in once it has. For pickers that were bottom sheets.
 */
@Composable
fun SeslFullScreen(title: String, onBack: () -> Unit, content: @Composable ColumnScope.() -> Unit) {
    androidx.compose.ui.window.Dialog(onDismissRequest = onBack, properties = androidx.compose.ui.window.DialogProperties(
        usePlatformDefaultWidth = false, decorFitsSystemWindows = false)) {
        val scroll = androidx.compose.foundation.rememberScrollState()
        val density = androidx.compose.ui.platform.LocalDensity.current
        // like SESL's expanded app bar: the big title, then the bar with Back below it; once both have scrolled
        // away, a pinned bar with Back and the small title takes their place
        val headerPx = with(density) { 256.dp.toPx() }
        val onBg = MaterialTheme.colorScheme.onBackground
        val back = androidx.compose.ui.res.painterResource(androidx.appcompat.R.drawable.sesl_ic_ab_back_light)
        @Composable
        fun BackButton() = androidx.compose.material3.IconButton(onClick = onBack) {
            androidx.compose.material3.Icon(back, stringResource(R.string.back), Modifier.size(24.dp), tint = onBg)
        }
        androidx.compose.material3.Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
        androidx.compose.foundation.layout.Box(Modifier.fillMaxSize()) {
            Column(Modifier.fillMaxSize().verticalScroll(scroll).statusBarsPadding().navigationBarsPadding().imePadding()) {
                androidx.compose.foundation.layout.Box(Modifier.fillMaxWidth().height(200.dp),
                    contentAlignment = androidx.compose.ui.Alignment.Center) {
                    Text(title, fontSize = 32.sp, lineHeight = 40.sp, fontWeight = FontWeight.SemiBold, color = onBg,
                        textAlign = androidx.compose.ui.text.style.TextAlign.Center, modifier = Modifier.padding(horizontal = 24.dp)
                            .graphicsLayer { alpha = (1f - scroll.value / (headerPx * 0.6f)).coerceIn(0f, 1f) })
                }
                Row(Modifier.fillMaxWidth().height(56.dp).padding(horizontal = 4.dp),
                    verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) { BackButton() }
                Column(Modifier.padding(horizontal = 10.dp)) { content() }
            }
            val pinned = ((scroll.value - headerPx * 0.8f) / (headerPx * 0.2f)).coerceIn(0f, 1f)
            if (pinned > 0f) Row(Modifier.fillMaxWidth().graphicsLayer { alpha = pinned }
                .background(MaterialTheme.colorScheme.background).statusBarsPadding().height(56.dp).padding(horizontal = 4.dp),
                verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
                BackButton()
                Text(title, fontSize = 20.sp, fontWeight = FontWeight.SemiBold, color = onBg,
                    maxLines = 1, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis)
            }
        }
        }
    }
}

/**
 * One UI's own pop-up menu (SESL PopupMenu) for a Compose button: while [expanded] it shows [items] (label, action)
 * under a one-pixel anchor placed by [modifier] (put it at the button's bottom end). Items from [dividerBefore] on are
 * a second group, set apart by a divider. Each action closes the menu itself; a touch outside calls [onDismiss].
 */
@Composable
fun SeslPopup(expanded: Boolean, onDismiss: () -> Unit, items: List<Pair<String, () -> Unit>>, modifier: Modifier = Modifier, dividerBefore: Int = -1) {
    var anchor by androidx.compose.runtime.remember { mutableStateOf<android.view.View?>(null) }
    AndroidView(factory = { android.view.View(it).also { v -> anchor = v } }, modifier = modifier.size(1.dp))
    val dismiss by rememberUpdatedState(onDismiss)
    val acts by rememberUpdatedState(items)
    androidx.compose.runtime.DisposableEffect(expanded, anchor) {
        val a = anchor
        if (!expanded || a == null) return@DisposableEffect onDispose {}
        val p = androidx.appcompat.widget.PopupMenu(a.context.seslThemed(), a, android.view.Gravity.END)
        acts.forEachIndexed { i, (label, _) -> p.menu.add(if (dividerBefore in 0..i) 1 else 0, i, i, label) }
        androidx.core.view.MenuCompat.setGroupDividerEnabled(p.menu, true)
        p.setOnMenuItemClickListener { acts[it.itemId].second(); true }
        p.setOnDismissListener { dismiss() }
        p.show()
        onDispose { p.setOnDismissListener(null); p.dismiss() }
    }
}

/** A SESL dialog with a checkbox per item; [onDone] gets the ticks when the positive button is pressed. */
@Composable
fun SeslMultiChoiceDialog(title: String, items: List<String>, checked: List<Boolean>, positive: String, negative: String,
                          onDone: (List<Boolean>) -> Unit, onDismiss: () -> Unit) {
    val ctx = androidx.compose.ui.platform.LocalContext.current
    val done by rememberUpdatedState(onDone)
    val dismiss by rememberUpdatedState(onDismiss)
    androidx.compose.runtime.DisposableEffect(Unit) {
        val ticks = checked.toBooleanArray()
        val d = androidx.appcompat.app.AlertDialog.Builder(ctx.seslThemed())
            .setTitle(title)
            .setMultiChoiceItems(items.toTypedArray(), ticks) { _, i, on -> ticks[i] = on }
            .setPositiveButton(positive) { _, _ -> done(ticks.toList()) }
            .setNegativeButton(negative) { _, _ -> dismiss() }
            .setOnCancelListener { dismiss() }
            .create()
        d.show()
        onDispose { d.setOnCancelListener(null); d.dismiss() }
    }
}

/**
 * A setting's description. In the One UI screens a long one shows its first sentence (two lines at most) and an
 * info mark; touching it shows the whole text in a SESL dialog, as Samsung's own settings do. Elsewhere: the text.
 */
@Composable
fun SettingText(text: String) {
    if (!LocalSeslHost.current || text.length <= LONG_TEXT) { Text(text); return }
    var open by remember { mutableStateOf(false) }
    val cut = Regex("""\.(\s|$)""").find(text)?.range?.first
    val short = if (cut != null && cut in 20..LONG_TEXT) text.substring(0, cut + 1) else text
    Row(Modifier.clickable { open = true }, verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
        Text(short, maxLines = 2, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f, fill = false))
        androidx.compose.material3.Icon(androidx.compose.material.icons.Icons.Outlined.Info, null,
            Modifier.padding(start = 6.dp).size(18.dp), tint = MaterialTheme.colorScheme.primary)
    }
    if (open) SeslDialog(null, message = text, positive = stringResource(R.string.ok), onPositive = { open = false }, onDismiss = { open = false })
}

private const val LONG_TEXT = 110

/**
 * A group of settings that in the One UI screens is one row (its [title] and a [summary] of what is set) opening
 * its own page, like Samsung's sub-settings. Elsewhere the settings are shown in place.
 */
@Composable
fun SeslSubPage(title: String, summary: String?, content: @Composable ColumnScope.() -> Unit) {
    if (!LocalSeslHost.current) { Column(content = content); return }
    var open by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf(false) }
    Column(Modifier.fillMaxWidth().clickable { open = true }.padding(horizontal = 16.dp, vertical = 12.dp)) {
        Text(title, style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurface)
        if (!summary.isNullOrEmpty()) Text(summary, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.primary,
            maxLines = 3, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis)
    }
    if (open) SeslFullScreen(title, { open = false }) {
        androidx.compose.runtime.CompositionLocalProvider(LocalInSeslGroup provides true) { SeslGroup(null) { content() } }
    }
}

/** Neo, 2026-12-24: SESL's own button (androidx.appcompat.widget.AppCompatButton from sesl-appcompat),
 * in the same AndroidView pattern as [SeslSwitch] above, for the OneAEmu style. */
@Composable
fun SeslButton(text: String, onClick: () -> Unit, modifier: Modifier = Modifier, enabled: Boolean = true) {
    val click by rememberUpdatedState(onClick)
    AndroidView(
        factory = { ctx ->
            androidx.appcompat.widget.AppCompatButton(ctx.seslThemed()).apply {
                setOnClickListener { click() }
            }
        },
        update = { v ->
            v.text = text
            v.isEnabled = enabled
        },
        modifier = modifier,
    )
}

/** Neo, 2026-12-24: SESL's own check box (androidx.appcompat.widget.AppCompatCheckBox from
 * sesl-appcompat), in the same AndroidView pattern as [SeslSwitch] above. */
@Composable
fun SeslCheckBox(checked: Boolean, onCheckedChange: (Boolean) -> Unit, enabled: Boolean = true) {
    val change by rememberUpdatedState(onCheckedChange)
    AndroidView(
        factory = { ctx ->
            androidx.appcompat.widget.AppCompatCheckBox(ctx.seslThemed()).apply {
                setOnCheckedChangeListener { v, on -> if (on != v.tag) change(on) }
            }
        },
        update = { v ->
            v.tag = checked
            if (v.isChecked != checked) v.isChecked = checked
            v.isEnabled = enabled
        },
    )
}

/** Neo, 2026-12-24: SESL's own radio button (androidx.appcompat.widget.AppCompatRadioButton from
 * sesl-appcompat), in the same AndroidView pattern as [SeslSwitch] above. A null [onClick] makes it
 * a passive indicator inside a clickable row, like Material 3's RadioButton. */
@Composable
fun SeslRadioButton(selected: Boolean, onClick: (() -> Unit)?, modifier: Modifier = Modifier) {
    val click by rememberUpdatedState(onClick)
    AndroidView(
        factory = { ctx ->
            androidx.appcompat.widget.AppCompatRadioButton(ctx.seslThemed()).apply {
                setOnClickListener { click?.invoke() }
            }
        },
        update = { v ->
            if (v.isChecked != selected) v.isChecked = selected
            v.isClickable = click != null
        },
        modifier = modifier,
    )
}

/** Neo, 2026-12-24: the switch of the current style - SESL's own in the OneAEmu style
 * ([LocalSeslHost]), Material 3's in the other styles. Same choice SeslWidgets makes per widget. */
@Composable
fun StyleSwitch(checked: Boolean, onCheckedChange: (Boolean) -> Unit, enabled: Boolean = true) {
    if (LocalSeslHost.current) SeslSwitch(checked, onCheckedChange, enabled)
    else androidx.compose.material3.Switch(checked, onCheckedChange, enabled = enabled)
}

/** Neo, 2026-12-24: the check box of the current style, like [StyleSwitch]. */
@Composable
fun StyleCheckBox(checked: Boolean, onCheckedChange: (Boolean) -> Unit, enabled: Boolean = true) {
    if (LocalSeslHost.current) SeslCheckBox(checked, onCheckedChange, enabled)
    else androidx.compose.material3.Checkbox(checked, onCheckedChange, enabled = enabled)
}

/** Neo, 2026-12-24: the radio button of the current style, like [StyleSwitch]. */
@Composable
fun StyleRadioButton(selected: Boolean, onClick: (() -> Unit)?, modifier: Modifier = Modifier) {
    if (LocalSeslHost.current) SeslRadioButton(selected, onClick, modifier)
    else androidx.compose.material3.RadioButton(selected, onClick, modifier)
}
