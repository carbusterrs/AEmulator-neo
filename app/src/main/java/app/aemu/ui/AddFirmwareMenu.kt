/* "Add firmware" menu + firmware service shortcuts, 2026-12-23. GPL-3.0; see NOTICE.md. */
package app.aemu.ui

import android.content.Intent
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.FileOpen
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import app.aemu.R

/** A firmware service reachable from the "Add firmware" menu, opened in the in-app WebView. */
enum class FirmwareService(val titleRes: Int, val url: String) {
    FORUM(R.string.add_service_forum, "https://forum.aemulator.fun/t/firmware"),
    SAMFW(R.string.add_service_samfw, "https://samfw.com/"),
    SAMSONY(R.string.add_service_samsony, "https://samsony.net/en/firmwares"),
    NEEDROM(R.string.add_service_needrom, "https://needrom.com/"),
}

/**
 * The rebuilt "Add firmware" menu, after the user's reference: a dark screen with the
 * choices as a column of large pills on the right and a round close button below.
 * No descriptions under the buttons — icon and label only, Material 3 Expressive.
 */
@Composable
fun AddFirmwareMenu(
    canClone: Boolean,
    onDismiss: () -> Unit,
    onFromFile: () -> Unit,
    onClone: () -> Unit,
) {
    val ctx = LocalContext.current
    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Surface(color = MaterialTheme.colorScheme.surfaceContainerLowest, modifier = Modifier.fillMaxSize()) {
            Row(Modifier.fillMaxSize().padding(24.dp)) {
                // Left: title and the list of what is on offer (icon + name, like the reference).
                Column(
                    Modifier.weight(1f).fillMaxHeight().verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.Center,
                ) {
                    Text(stringResource(R.string.add_firmware),
                        style = MaterialTheme.typography.headlineLarge, fontWeight = FontWeight.Bold)
                    Spacer(Modifier.height(28.dp))
                    MenuListRow(stringResource(R.string.add_from_file)) { PillIconVector(Icons.Rounded.FileOpen) }
                    MenuListRow(stringResource(R.string.add_clone)) { PillIconVector(Icons.Rounded.ContentCopy) }
                    for (service in FirmwareService.entries) {
                        MenuListRow(stringResource(service.titleRes)) { ServiceIcon(service) }
                    }
                }
                Spacer(Modifier.width(16.dp))
                // Right: the big pills, then the round close button under them.
                Column(
                    Modifier.width(208.dp).fillMaxHeight().verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.Center,
                    horizontalAlignment = Alignment.End,
                ) {
                    AddPill(stringResource(R.string.add_from_file), onFromFile) { PillIconVector(Icons.Rounded.FileOpen) }
                    Spacer(Modifier.height(12.dp))
                    AddPill(stringResource(R.string.add_clone), onClone, enabled = canClone) { PillIconVector(Icons.Rounded.ContentCopy) }
                    for (service in FirmwareService.entries) {
                        Spacer(Modifier.height(12.dp))
                        AddPill(stringResource(service.titleRes), {
                            ctx.startActivity(Intent(ctx, FirmwareWebActivity::class.java)
                                .putExtra(FirmwareWebActivity.EXTRA_SERVICE, service.name))
                            onDismiss()
                        }) { ServiceIcon(service) }
                    }
                    Spacer(Modifier.height(28.dp))
                    Surface(
                        shape = CircleShape,
                        color = MaterialTheme.colorScheme.primaryContainer,
                        modifier = Modifier.size(64.dp).clip(CircleShape).clickable(onClick = onDismiss),
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Icon(Icons.Rounded.Close, stringResource(R.string.close),
                                tint = MaterialTheme.colorScheme.onPrimaryContainer, modifier = Modifier.size(30.dp))
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun MenuListRow(text: String, icon: @Composable () -> Unit) {
    Row(
        Modifier.padding(bottom = 22.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.size(44.dp), contentAlignment = Alignment.Center) { icon() }
        Spacer(Modifier.width(14.dp))
        Text(text, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.SemiBold, maxLines = 1)
    }
}

@Composable
private fun AddPill(label: String, onClick: () -> Unit, enabled: Boolean = true, icon: @Composable () -> Unit) {
    Surface(
        shape = RoundedCornerShape(50),
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
        modifier = Modifier.fillMaxWidth().height(64.dp)
            .alpha(if (enabled) 1f else 0.4f)
            .clip(RoundedCornerShape(50))
            .clickable(enabled = enabled, onClick = onClick),
    ) {
        Row(Modifier.padding(horizontal = 18.dp), verticalAlignment = Alignment.CenterVertically) {
            icon()
            Spacer(Modifier.width(12.dp))
            Text(label, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold, maxLines = 1)
        }
    }
}

@Composable
private fun PillIconVector(vector: ImageVector) {
    Icon(vector, null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(28.dp))
}

/**
 * Service icons drawn in the app's own style, inspired by each service's logo
 * (the original logo files are not shipped): æ for the forum, a gear for SamFW,
 * a silver disc for SamSony, an NR monogram for NeedROM.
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
    }
}
