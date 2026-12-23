/* Historical benchmark, 2026-12-23. GPL-3.0; see LICENSE and NOTICE.md. */
package app.aemu.ui

import android.content.Context
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.background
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
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Card
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.aemu.AppPrefs
import app.aemu.R
import app.aemu.benchmark.BenchmarkStats
import app.aemu.benchmark.BenchmarkStore
import app.aemu.benchmark.BootResult
import app.aemu.benchmark.DeviceBenchmark
import java.text.DateFormat
import java.util.Date

/**
 * Historical benchmark: real boot times recorded by the app, grouped per device,
 * with a comparison of the user's own collection on one screen.
 */
class BenchmarkActivity : ComponentActivity() {
    override fun attachBaseContext(base: Context) = super.attachBaseContext(AppPrefs.wrap(base))
    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        setContent { AemuTheme { BenchmarkScreen(::finish) } }
    }
}

private fun fmtMs(ms: Long): String =
    if (ms < 60_000) "%.1f s".format(ms / 1000.0) else "%d m %.0f s".format(ms / 60_000, (ms % 60_000) / 1000.0)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun BenchmarkScreen(onBack: () -> Unit) {
    val ctx = LocalContext.current
    var results by remember { mutableStateOf(BenchmarkStore.read(ctx)) }
    var confirmClearAll by remember { mutableStateOf(false) }
    var confirmClearDevice by remember { mutableStateOf<DeviceBenchmark?>(null) }
    val groups = remember(results) { BenchmarkStats.group(results) }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.bench_title)) },
                navigationIcon = {
                    IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Rounded.ArrowBack, stringResource(R.string.back)) }
                },
                actions = {
                    if (results.isNotEmpty()) IconButton(onClick = { confirmClearAll = true }) {
                        Icon(Icons.Rounded.Delete, stringResource(R.string.bench_clear_all))
                    }
                },
            )
        },
    ) { pad ->
        if (groups.isEmpty()) {
            Column(
                Modifier.fillMaxSize().padding(pad).padding(24.dp),
                verticalArrangement = Arrangement.Center,
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Text(stringResource(R.string.bench_empty_title), style = MaterialTheme.typography.titleLarge)
                Spacer(Modifier.height(8.dp))
                Text(stringResource(R.string.bench_empty), style = MaterialTheme.typography.bodyMedium)
            }
            return@Scaffold
        }
        LazyColumn(
            Modifier.fillMaxSize().padding(pad),
            contentPadding = androidx.compose.foundation.layout.PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            item {
                Text(
                    stringResource(R.string.bench_host_note, BenchmarkStore.hostModel()),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            item { ComparisonCard(groups) }
            items(groups, key = { it.deviceId }) { g ->
                DeviceCard(g, onClear = { confirmClearDevice = g })
            }
        }
    }

    if (confirmClearAll) AlertDialog(
        onDismissRequest = { confirmClearAll = false },
        title = { Text(stringResource(R.string.bench_clear_all)) },
        text = { Text(stringResource(R.string.bench_clear_confirm)) },
        confirmButton = {
            TextButton(onClick = {
                BenchmarkStore.clear(ctx); results = emptyList(); confirmClearAll = false
            }) { Text(stringResource(R.string.delete)) }
        },
        dismissButton = { TextButton(onClick = { confirmClearAll = false }) { Text(stringResource(R.string.cancel)) } },
    )
    confirmClearDevice?.let { g ->
        AlertDialog(
            onDismissRequest = { confirmClearDevice = null },
            title = { Text(stringResource(R.string.bench_clear_device, g.deviceName)) },
            text = { Text(stringResource(R.string.bench_clear_confirm)) },
            confirmButton = {
                TextButton(onClick = {
                    BenchmarkStore.clear(ctx, g.deviceId); results = BenchmarkStore.read(ctx); confirmClearDevice = null
                }) { Text(stringResource(R.string.delete)) }
            },
            dismissButton = { TextButton(onClick = { confirmClearDevice = null }) { Text(stringResource(R.string.cancel)) } },
        )
    }
}

/** Best boot time per device as bars; shorter is faster. */
@Composable
private fun ComparisonCard(groups: List<DeviceBenchmark>) {
    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text(stringResource(R.string.bench_compare), style = MaterialTheme.typography.titleMedium)
            val max = groups.maxOf { it.bestMs }.coerceAtLeast(1)
            groups.forEach { g ->
                Column {
                    Row(Modifier.fillMaxWidth()) {
                        Text(g.deviceName, Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis,
                            style = MaterialTheme.typography.bodyMedium)
                        Text(fmtMs(g.bestMs), style = MaterialTheme.typography.bodyMedium)
                    }
                    Spacer(Modifier.height(4.dp))
                    Box(
                        Modifier.fillMaxWidth().height(14.dp).clip(RoundedCornerShape(7.dp))
                            .background(MaterialTheme.colorScheme.surfaceVariant)
                    ) {
                        Box(
                            Modifier.fillMaxHeight()
                                .fillMaxWidth((g.bestMs.toFloat() / max).coerceIn(0.03f, 1f))
                                .clip(RoundedCornerShape(7.dp))
                                .background(MaterialTheme.colorScheme.primary)
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun DeviceCard(g: DeviceBenchmark, onClear: () -> Unit) {
    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(g.deviceName, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(
                        stringResource(R.string.bench_device_sub, g.androidRelease, g.api, g.count),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                IconButton(onClick = onClear) {
                    Icon(Icons.Rounded.Delete, stringResource(R.string.bench_clear_device, g.deviceName))
                }
            }
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                Stat(stringResource(R.string.bench_best), fmtMs(g.bestMs))
                Stat(stringResource(R.string.bench_average), fmtMs(g.averageMs))
                Stat(stringResource(R.string.bench_last), fmtMs(g.lastMs))
            }
            g.results.take(10).forEach { r -> ResultRow(r) }
        }
    }
}

@Composable
private fun Stat(label: String, value: String) {
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Text(value, style = MaterialTheme.typography.titleMedium)
        Text(label, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
private fun ResultRow(r: BootResult) {
    val date = remember(r.timestampMs) {
        DateFormat.getDateTimeInstance(DateFormat.SHORT, DateFormat.SHORT).format(Date(r.timestampMs))
    }
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text(date, Modifier.weight(1f), style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant)
        if (r.screenMs > 0) {
            Text(stringResource(R.string.bench_screen, fmtMs(r.screenMs)), style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant)
            Spacer(Modifier.width(10.dp))
        }
        if (r.firstBoot) {
            Text(stringResource(R.string.bench_first_boot), style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.primary)
            Spacer(Modifier.width(10.dp))
        }
        Text(fmtMs(r.bootMs), style = MaterialTheme.typography.bodyMedium)
    }
}
