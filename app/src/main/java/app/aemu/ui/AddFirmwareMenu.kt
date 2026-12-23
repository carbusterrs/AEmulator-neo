/* "Add firmware" FAB menu + firmware service shortcuts, 2026-12-23. GPL-3.0; see NOTICE.md. */
package app.aemu.ui

import android.content.Intent
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.FileOpen
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material3.FloatingActionButtonMenu
import androidx.compose.material3.FloatingActionButtonMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.ToggleFloatingActionButton
import androidx.compose.material3.ToggleFloatingActionButtonDefaults.animateIcon
import androidx.compose.runtime.Composable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.aemu.R

/** A firmware service reachable from the "Add firmware" menu, opened in the in-app WebView. */
enum class FirmwareService(val titleRes: Int, val url: String) {
    FORUM(R.string.add_service_forum, "https://forum.aemulator.fun/t/firmware"),
    SAMFW(R.string.add_service_samfw, "https://samfw.com/"),
    SAMSONY(R.string.add_service_samsony, "https://samsony.net/en/firmwares"),
    NEEDROM(R.string.add_service_needrom, "https://needrom.com/"),
    MIFIRM(R.string.add_service_mifirm, "https://mifirm.net/"),
}

/**
 * The "Add firmware" Material 3 Expressive FAB menu (expandable / speed-dial FAB).
 * It floats over the home screen with no scrim or panel behind it, so the app
 * stays visible while the menu is open. Icon and label only, no descriptions.
 */
@Composable
fun AddFirmwareFabMenu(
    expanded: Boolean,
    onExpandedChange: (Boolean) -> Unit,
    canClone: Boolean,
    onFromFile: () -> Unit,
    onClone: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val ctx = LocalContext.current
    FloatingActionButtonMenu(
        expanded = expanded,
        modifier = modifier,
        button = {
            ToggleFloatingActionButton(
                checked = expanded,
                onCheckedChange = onExpandedChange,
            ) {
                val imageVector by remember {
                    derivedStateOf { if (checkedProgress > 0.5f) Icons.Rounded.Close else Icons.Rounded.Add }
                }
                Icon(
                    imageVector,
                    contentDescription = stringResource(R.string.add_firmware),
                    modifier = Modifier.animateIcon({ checkedProgress }),
                )
            }
        },
    ) {
        FloatingActionButtonMenuItem(
            onClick = { onExpandedChange(false); onFromFile() },
            text = { Text(stringResource(R.string.add_from_file)) },
            icon = { Icon(Icons.Rounded.FileOpen, null) },
        )
        FloatingActionButtonMenuItem(
            onClick = { if (canClone) { onExpandedChange(false); onClone() } },
            text = { Text(stringResource(R.string.add_clone)) },
            icon = { Icon(Icons.Rounded.ContentCopy, null) },
            modifier = Modifier.alpha(if (canClone) 1f else 0.4f),
        )
        for (service in FirmwareService.entries) {
            FloatingActionButtonMenuItem(
                onClick = {
                    onExpandedChange(false)
                    ctx.startActivity(
                        Intent(ctx, FirmwareWebActivity::class.java)
                            .putExtra(FirmwareWebActivity.EXTRA_SERVICE, service.name)
                    )
                },
                text = { Text(stringResource(service.titleRes)) },
                icon = { ServiceIcon(service) },
            )
        }
    }
}

/**
 * Service icons drawn in the app's own style, inspired by each service's logo
 * (the original logo files are not shipped): æ for the forum, a gear for SamFW,
 * a silver disc for SamSony, an NR monogram for NeedROM and an orange mascot
 * face for MiFirm.
 */
@Composable
fun ServiceIcon(service: FirmwareService) {
    when (service) {
        FirmwareService.FORUM -> Box(
            Modifier.size(36.dp).clip(CircleShape).background(MaterialTheme.colorScheme.primaryContainer),
            contentAlignment = Alignment.Center,
        ) {
            Text("æ", fontSize = 22.sp, fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.onPrimaryContainer)
        }
        FirmwareService.SAMFW -> Box(Modifier.size(36.dp), contentAlignment = Alignment.Center) {
            Icon(Icons.Rounded.Settings, null, tint = Color(0xFF5B2A86), modifier = Modifier.size(36.dp))
            Text("S", fontSize = 16.sp, fontWeight = FontWeight.Bold, color = Color(0xFF2E7CF6))
        }
        FirmwareService.SAMSONY -> Box(
            Modifier.size(36.dp).clip(CircleShape)
                .background(Brush.linearGradient(listOf(Color(0xFFF2F2F2), Color(0xFFB9BDC4)))),
            contentAlignment = Alignment.Center,
        ) {
            Text("S", fontSize = 18.sp, fontWeight = FontWeight.Bold, color = Color(0xFF3A3F46))
        }
        FirmwareService.NEEDROM -> Box(
            Modifier.size(36.dp).clip(RoundedCornerShape(10.dp)).background(Color(0xFF12263A)),
            contentAlignment = Alignment.Center,
        ) {
            Row {
                Text("N", fontSize = 15.sp, fontWeight = FontWeight.Bold, color = Color.White)
                Text("R", fontSize = 15.sp, fontWeight = FontWeight.Bold, color = Color(0xFFF5A800))
            }
        }
        FirmwareService.MIFIRM -> MiFirmIcon()
    }
}

/** Orange tile with a white mascot face (ears, star, glasses, scarf), after the MiFirm reference. */
@Composable
private fun MiFirmIcon() {
    val orange = Color(0xFFFF6900)
    Box(
        Modifier.size(36.dp).clip(RoundedCornerShape(10.dp)).background(orange),
        contentAlignment = Alignment.Center,
    ) {
        Canvas(Modifier.size(30.dp)) {
            val w = size.width
            val h = size.height
            // ears
            drawOval(Color.White, topLeft = Offset(w * 0.04f, h * 0.02f), size = Size(w * 0.26f, h * 0.34f))
            drawOval(Color.White, topLeft = Offset(w * 0.70f, h * 0.02f), size = Size(w * 0.26f, h * 0.34f))
            // head
            drawOval(Color.White, topLeft = Offset(w * 0.08f, h * 0.14f), size = Size(w * 0.84f, h * 0.68f))
            // star on the forehead
            val cx = w * 0.5f
            val cy = h * 0.34f
            val r = w * 0.09f
            val star = Path()
            for (i in 0 until 10) {
                val angle = -Math.PI / 2 + i * Math.PI / 5
                val rad = if (i % 2 == 0) r else r * 0.45f
                val x = cx + (rad * kotlin.math.cos(angle)).toFloat()
                val y = cy + (rad * kotlin.math.sin(angle)).toFloat()
                if (i == 0) star.moveTo(x, y) else star.lineTo(x, y)
            }
            star.close()
            drawPath(star, orange)
            // glasses
            drawArc(orange, startAngle = 0f, sweepAngle = 180f, useCenter = false,
                topLeft = Offset(w * 0.16f, h * 0.42f), size = Size(w * 0.30f, h * 0.30f),
                style = Stroke(width = w * 0.035f))
            drawArc(orange, startAngle = 0f, sweepAngle = 180f, useCenter = false,
                topLeft = Offset(w * 0.54f, h * 0.42f), size = Size(w * 0.30f, h * 0.30f),
                style = Stroke(width = w * 0.035f))
            drawLine(orange, Offset(w * 0.46f, h * 0.50f), Offset(w * 0.54f, h * 0.50f), strokeWidth = w * 0.035f)
            // eyes
            drawOval(orange, topLeft = Offset(w * 0.26f, h * 0.50f), size = Size(w * 0.10f, h * 0.05f))
            drawOval(orange, topLeft = Offset(w * 0.64f, h * 0.50f), size = Size(w * 0.10f, h * 0.05f))
            // scarf knot
            val scarf = Path().apply {
                moveTo(w * 0.38f, h * 0.84f)
                lineTo(w * 0.62f, h * 0.84f)
                lineTo(w * 0.50f, h * 0.98f)
                close()
            }
            drawPath(scarf, Color.White)
        }
    }
}
