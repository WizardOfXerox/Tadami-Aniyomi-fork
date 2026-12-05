package eu.kanade.tachiyomi.ui.takami

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material3.Card
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import cafe.adriel.voyager.navigator.LocalNavigator
import cafe.adriel.voyager.navigator.currentOrThrow
import com.tadami.aurora.BuildConfig
import eu.kanade.presentation.util.Screen
import eu.kanade.tachiyomi.takami.fetch.BreakerState
import androidx.compose.material3.Switch
import eu.kanade.tachiyomi.takami.fetch.HostReport
import eu.kanade.tachiyomi.takami.fetch.ReportsView
import eu.kanade.tachiyomi.takami.fetch.VerificationStatus
import eu.kanade.tachiyomi.takami.fetch.NetworkDiagnostics
import kotlinx.coroutines.launch

/**
  * Экран «Диагностика»: сколько запросов ушло к каждому сайту,
  * сколько осталось,
 * не отступили ли мы от сайта после серии ошибок.
 *
   * Экран ничего не запрашивает у сайтов — только читает
   * счётчики.
  * Иначе сама
 * попытка посмотреть расход создавала бы расход.
 */
class DiagnosticsScreen : Screen() {

    @OptIn(ExperimentalMaterial3Api::class)
    @Composable
    override fun Content() {
        val navigator = LocalNavigator.currentOrThrow
        val scope = rememberCoroutineScope()
        var reports by remember { mutableStateOf<List<HostReport>>(emptyList()) }
        var loaded by remember { mutableStateOf(false) }
        var waiting by remember { mutableStateOf<List<VerificationStatus>>(emptyList()) }
        var reportStatus by remember { mutableStateOf(ReportsView()) }

        suspend fun reload() {
            reports = NetworkDiagnostics.report()
            waiting = NetworkDiagnostics.verifications()
            reportStatus = NetworkDiagnostics.reports()
            loaded = true
        }

        LaunchedEffect(Unit) { reload() }

        Scaffold(
            topBar = {
                TopAppBar(
                    title = { Text(text = "Network Diagnostics") },
                    navigationIcon = {
                        IconButton(onClick = { navigator.pop() }) {
                            Icon(
                                imageVector = Icons.AutoMirrored.Outlined.ArrowBack,
                                contentDescription = "Back",
                            )
                        }
                    },
                )
            },
        ) { padding ->
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(padding)
                    .verticalScroll(rememberScrollState())
                    .padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Text(
                    text = "Daily request usage per host",
                    style = MaterialTheme.typography.titleMedium,
                )
                Text(
                    text = "Cap: 300 requests per host per day. " +
                        "After three consecutive errors the host cools down for 15 minutes.",
                    style = MaterialTheme.typography.bodySmall,
                )

                if (loaded && reports.isEmpty()) {
                    Text(
                        text = "No requests recorded yet: open a forged catalog to view traffic stats here.",
                        style = MaterialTheme.typography.bodyMedium,
                    )
                }

                reports.forEach { report ->
                    HostCard(report = report)
                }

                if (waiting.isNotEmpty()) {
                    Text(
                        text = "Hosts awaiting verification",
                        style = MaterialTheme.typography.titleMedium,
                    )
                    waiting.forEach { status ->
                        Card(Modifier.fillMaxWidth()) {
                            Column(Modifier.padding(12.dp)) {
                                Text(text = status.host, style = MaterialTheme.typography.bodyLarge)
                                Text(
                                    text = status.reason,
                                    style = MaterialTheme.typography.bodySmall,
                                )
                                OutlinedButton(
                                    modifier = Modifier.padding(top = 6.dp),
                                    onClick = { navigator.push(VerificationScreen(status.host)) },
                                ) {
                                    Text("Open verification")
                                }
                            }
                        }
                    }
                }

                Text(
                    text = "Local diagnostics ledger only (offline; no remote telemetry is transmitted).",
                    style = MaterialTheme.typography.bodySmall,
                )

                Card(Modifier.fillMaxWidth()) {
                    Column(Modifier.padding(12.dp)) {
                        Text(text = "Failure ledger", style = MaterialTheme.typography.bodyLarge)
                        Text(
                            text = "Queued: " + reportStatus.queued,
                            style = MaterialTheme.typography.bodyMedium,
                        )
                        Text(
                            text = "Recorded total: " + reportStatus.totalSent,
                            style = MaterialTheme.typography.bodyMedium,
                        )
                        Text(
                            text = if (reportStatus.lastSentAt == 0L) {
                                "No entries yet"
                            } else {
                                "Last updated: " + formatSent(reportStatus.lastSentAt)
                            },
                            style = MaterialTheme.typography.bodySmall,
                        )
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(
                                text = "Record failure diagnostics locally",
                                modifier = Modifier.weight(1f),
                                style = MaterialTheme.typography.bodyMedium,
                            )
                            Switch(
                                checked = reportStatus.enabled,
                                onCheckedChange = { value ->
                                    scope.launch {
                                        NetworkDiagnostics.setReportsEnabled(value)
                                        reportStatus = NetworkDiagnostics.reports()
                                    }
                                },
                            )
                        }
                        if (BuildConfig.DEBUG) {
                            OutlinedButton(
                                onClick = {
                                    scope.launch {
                                        NetworkDiagnostics.clearReports()
                                        reportStatus = NetworkDiagnostics.reports()
                                    }
                                },
                            ) {
                                Text("Clear queue")
                            }
                        }
                    }
                }

                if (BuildConfig.DEBUG) {
                    OutlinedButton(
                        onClick = {
                            scope.launch {
                                NetworkDiagnostics.resetCounters()
                                reload()
                            }
                        },
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Text(text = "Reset counters (debug build)")
                    }
                }
            }
        }
    }

    @Composable
    private fun HostCard(report: HostReport) {
        Card(modifier = Modifier.fillMaxWidth()) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(12.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Text(text = report.host, style = MaterialTheme.typography.titleSmall)
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Text(
                        text = "Requests today: " + report.used,
                        style = MaterialTheme.typography.bodyMedium,
                    )
                    Text(
                        text = "Remaining: " + report.remaining + " / " + report.limit,
                        style = MaterialTheme.typography.bodyMedium,
                    )
                }
                HorizontalDivider()
                Text(
                    text = "Breaker: " + breakerText(report),
                    style = MaterialTheme.typography.bodyMedium,
                )
                Text(
                    text = "Last error: " + (report.lastError ?: "none"),
                    style = MaterialTheme.typography.bodySmall,
                )
            }
        }
    }

    private fun breakerText(report: HostReport): String = when (report.breaker) {
        BreakerState.CLOSED -> "active"
        BreakerState.OPEN -> "cooldown " + (report.pauseLeftMs / 60_000L + 1L) + " min left"
        BreakerState.HALF_OPEN -> "probing: one test request"
    }
}

private fun formatSent(at: Long): String =
    java.text.SimpleDateFormat("dd.MM.yyyy HH:mm", java.util.Locale.getDefault())
        .format(java.util.Date(at))
