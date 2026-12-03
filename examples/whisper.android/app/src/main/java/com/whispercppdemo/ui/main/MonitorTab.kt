package com.whispercppdemo.ui.main

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.whispercppdemo.monitor.MonitorSnapshot
import com.whispercppdemo.ui.theme.Amber
import com.whispercppdemo.ui.theme.Coral
import kotlin.math.max

@Composable
fun MonitorTab(viewModel: MainScreenViewModel) {
    val scheme = MaterialTheme.colorScheme
    val stats = viewModel.stats

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 16.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        if (stats == null) {
            Panel { Text("Collecting measurements...", color = scheme.onSurfaceVariant) }
        } else {
            MemoryPanel(viewModel, stats)
            CpuPanel(viewModel, stats)
            GpuPanel(viewModel, stats)
            ModelPanel(viewModel, stats)
            Panel {
                SectionTitle("Tools")
                Spacer(modifier = Modifier.height(8.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(
                        onClick = { viewModel.benchmark() },
                        enabled = viewModel.canRunTools
                    ) { Text("Benchmark") }
                    OutlinedButton(
                        onClick = { viewModel.transcribeSample() },
                        enabled = viewModel.canRunTools
                    ) { Text("Transcribe sample") }
                }
                Spacer(modifier = Modifier.height(6.dp))
                Text(
                    text = "The sample result appears in the Live tab; the benchmark takes minutes and reports in the Log tab.",
                    style = MaterialTheme.typography.bodySmall,
                    color = scheme.onSurfaceVariant
                )
            }
        }
        Spacer(modifier = Modifier.height(12.dp))
    }
}

@Composable
private fun BigNumber(value: String, caption: String, color: androidx.compose.ui.graphics.Color) {
    Row(verticalAlignment = Alignment.Bottom) {
        Text(
            text = value,
            style = MaterialTheme.typography.headlineSmall,
            fontWeight = FontWeight.Bold,
            color = color
        )
        Spacer(modifier = Modifier.width(8.dp))
        Text(
            text = caption,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(bottom = 3.dp)
        )
    }
}

@Composable
private fun MemoryPanel(viewModel: MainScreenViewModel, stats: MonitorSnapshot) {
    val scheme = MaterialTheme.colorScheme
    val usedPercent = if (stats.sysTotalMb > 0f) (stats.sysTotalMb - stats.sysAvailMb) / stats.sysTotalMb * 100f else 0f
    val ramTop = max(256f, (viewModel.ramHistory.maxOrNull() ?: 0f) * 1.25f)

    Panel {
        SectionTitle("Memory (RAM)")
        Spacer(modifier = Modifier.height(6.dp))
        BigNumber(formatMb(stats.rssMb), "used by this app right now (RSS)", scheme.primary)
        Spacer(modifier = Modifier.height(8.dp))
        Sparkline(
            values = viewModel.ramHistory,
            maxValue = ramTop,
            color = scheme.primary,
            modifier = Modifier
                .fillMaxWidth()
                .height(56.dp)
        )
        Spacer(modifier = Modifier.height(10.dp))
        StatRow("Model + buffers (private memory)", formatMb(stats.anonMb))
        StatRow("Mapped files (libraries)", formatMb(stats.fileMb))
        StatRow("PSS (Android accounting)", formatMb(stats.pssMb))
        StatRow("Native heap", formatMb(stats.nativeHeapMb))
        if (viewModel.loadedModel != null) {
            StatRow("Loaded model file", formatMb(viewModel.modelFileMb))
            StatRow("RAM added when it loaded", "about " + formatMb(viewModel.modelLoadRamMb))
        }
        Spacer(modifier = Modifier.height(10.dp))
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = "Phone memory",
                style = MaterialTheme.typography.bodyMedium,
                color = scheme.onSurfaceVariant
            )
            Text(
                text = formatMb(stats.sysAvailMb) + " free of " + formatMb(stats.sysTotalMb),
                style = MaterialTheme.typography.bodyMedium,
                color = scheme.onSurface
            )
        }
        Spacer(modifier = Modifier.height(6.dp))
        LinearProgressIndicator(
            progress = (usedPercent / 100f).coerceIn(0f, 1f),
            modifier = Modifier
                .fillMaxWidth()
                .height(8.dp)
                .clip(RoundedCornerShape(4.dp)),
            color = usageColor(usedPercent),
            trackColor = scheme.surfaceVariant
        )
        if (stats.lowMemory) {
            Spacer(modifier = Modifier.height(6.dp))
            Pill("Android reports low memory", Coral)
        }
    }
}

@Composable
private fun CpuPanel(viewModel: MainScreenViewModel, stats: MonitorSnapshot) {
    val scheme = MaterialTheme.colorScheme
    val share = stats.cpuPercent / stats.cores
    val cpuTop = max(100f, (viewModel.cpuHistory.maxOrNull() ?: 0f) * 1.2f)
    val systemInfo = viewModel.systemInfo

    Panel {
        SectionTitle("Processor (CPU)")
        Spacer(modifier = Modifier.height(6.dp))
        BigNumber(
            formatNumber(stats.cpuPercent, 0) + "%",
            "of one core (" + formatNumber(share, 0) + "% of all " + stats.cores + " cores)",
            usageColor(share)
        )
        Spacer(modifier = Modifier.height(8.dp))
        Sparkline(
            values = viewModel.cpuHistory,
            maxValue = cpuTop,
            color = usageColor(share),
            modifier = Modifier
                .fillMaxWidth()
                .height(56.dp)
        )
        Spacer(modifier = Modifier.height(10.dp))
        StatRow("Threads used by Whisper", viewModel.whisperThreads.toString())
        StatRow("Threads in this app", stats.processThreads.toString())
        StatRow("Cores on this phone", stats.cores.toString())
        if (systemInfo.isNotEmpty()) {
            Spacer(modifier = Modifier.height(4.dp))
            Text(
                text = systemInfo,
                style = MaterialTheme.typography.bodySmall,
                color = scheme.onSurfaceVariant
            )
        }
        Spacer(modifier = Modifier.height(10.dp))
        if (stats.coreFreqMhz.any { it > 0 }) {
            Text(
                text = "Core clock speed",
                style = MaterialTheme.typography.titleSmall,
                color = scheme.onSurface
            )
            Spacer(modifier = Modifier.height(4.dp))
            stats.coreFreqMhz.forEachIndexed { index, mhz ->
                val maxMhz = if (index < stats.coreMaxMhz.size) stats.coreMaxMhz[index] else 0
                val fraction = if (mhz > 0 && maxMhz > 0) (mhz.toFloat() / maxMhz).coerceIn(0f, 1f) else 0f
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 3.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "cpu" + index,
                        style = MaterialTheme.typography.labelSmall,
                        color = scheme.onSurfaceVariant,
                        modifier = Modifier.width(44.dp)
                    )
                    LinearProgressIndicator(
                        progress = fraction,
                        modifier = Modifier
                            .weight(1f)
                            .height(6.dp)
                            .clip(RoundedCornerShape(3.dp)),
                        color = scheme.secondary,
                        trackColor = scheme.surfaceVariant
                    )
                    Text(
                        text = if (mhz > 0) mhz.toString() + " MHz" else "-",
                        style = MaterialTheme.typography.labelSmall,
                        color = scheme.onSurface,
                        textAlign = TextAlign.End,
                        modifier = Modifier.width(76.dp)
                    )
                }
            }
        } else {
            Text(
                text = "Per-core clock speed is not readable on this phone.",
                style = MaterialTheme.typography.bodySmall,
                color = scheme.onSurfaceVariant
            )
        }
    }
}

@Composable
private fun GpuPanel(viewModel: MainScreenViewModel, stats: MonitorSnapshot) {
    val scheme = MaterialTheme.colorScheme
    Panel {
        SectionTitle("Graphics (GPU)")
        Spacer(modifier = Modifier.height(6.dp))
        StatRow("GPU", if (viewModel.gpuName.isNotEmpty()) viewModel.gpuName else "Unknown")
        StatRow(
            "Current GPU load",
            if (stats.gpuLoadPercent >= 0) stats.gpuLoadPercent.toString() + "%" else "Not readable"
        )
        Spacer(modifier = Modifier.height(8.dp))
        Pill("Used by the model: no", Amber)
        Spacer(modifier = Modifier.height(6.dp))
        Text(
            text = "This build runs Whisper on the CPU (ARM NEON). The GPU stays idle while transcribing. " +
                "Android only lets apps read the GPU load on some phones, otherwise it shows as not readable.",
            style = MaterialTheme.typography.bodySmall,
            color = scheme.onSurfaceVariant
        )
    }
}

@Composable
private fun ModelPanel(viewModel: MainScreenViewModel, stats: MonitorSnapshot) {
    val scheme = MaterialTheme.colorScheme
    val seconds = viewModel.liveAudioSec
    val millis = viewModel.liveInferMs
    Panel {
        SectionTitle("Model and device")
        Spacer(modifier = Modifier.height(6.dp))
        StatRow("Loaded model", viewModel.loadedModel?.let { prettyModelName(it) } ?: "none")
        StatRow("Speed boost", if (viewModel.speedBoost) "on" else "off")
        if (seconds > 0f && millis > 0L) {
            val ratio = millis / 1000f / seconds
            StatRow("Last live pass", formatNumber(millis / 1000f, 2) + " s for " + formatNumber(seconds, 1) + " s of audio")
            StatRow(
                "Speed vs real time",
                formatNumber(ratio, 2) + "x" + (if (ratio <= 1f) " (fast enough)" else " (too slow for live)")
            )
        }
        StatRow(
            "Battery temperature",
            if (stats.batteryTempC >= 0f) formatNumber(stats.batteryTempC, 1) + " C" else "Unknown"
        )
        Spacer(modifier = Modifier.height(4.dp))
        Text(
            text = "Speed vs real time below 1x means the phone transcribes faster than you talk.",
            style = MaterialTheme.typography.bodySmall,
            color = scheme.onSurfaceVariant
        )
    }
}
