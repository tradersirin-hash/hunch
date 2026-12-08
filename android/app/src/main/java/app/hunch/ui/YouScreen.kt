package app.hunch.ui

import android.app.AlarmManager
import android.content.Context
import android.content.Intent
import android.os.Build
import android.provider.Settings
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import app.hunch.Fmt
import app.hunch.HunchViewModel
import app.hunch.Me
import app.hunch.RecentRound
import app.hunch.Share
import app.hunch.UiState
import app.hunch.Wallet
import java.util.Locale

@Composable
fun YouScreen(vm: HunchViewModel, s: UiState, padding: PaddingValues) {
    val me = s.me
    LazyColumn(
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = padding.calculateTopPadding() + 8.dp, bottom = padding.calculateBottomPadding() + 16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        item { Text("You", style = MaterialTheme.typography.headlineLarge) }
        if (s.wallet == null) {
            item { Centered("Connect a wallet on the Today tab to see your record.") }
        } else if (me == null) {
            item { Centered("Loading your record…") }
        } else {
            item { Headline(me) }
            item { Calibration(me) }
            item { Slots(me) }
            if (me.recent.isNotEmpty()) item { Recent(vm, me.recent) }
            item { WalletPnl(vm, s) }
        }
        item { SettingsPanel(vm, s) }
        item { Attribution() }
    }
}

@Composable
private fun Headline(me: Me) {
    Panel {
        Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Label("Your record · last 30 days", modifier = Modifier.weight(1f))
                if (me.seekerMint != null) Pill("◆ Seeker Genesis holder", Hue.Accent, filled = true)
            }
            Text(
                Fmt.versusCoinFlip(me.skill),
                style = MaterialTheme.typography.titleMedium,
                color = when {
                    me.skill == null -> Hue.Text
                    me.skill >= 0 -> Hue.Up
                    else -> Hue.Down
                },
            )
            Row {
                Stat("skill", me.skill?.let { String.format(Locale.US, "%.2f", it) } ?: "-", Modifier.weight(1f), if ((me.skill ?: 0.0) >= 0) Hue.Up else Hue.Down)
                Stat("hit rate", Fmt.share(me.hitRate), Modifier.weight(1f))
                Stat("points", Fmt.signed(me.points), Modifier.weight(1f))
            }
            Row {
                Stat("daily streak", "${me.streak}d", Modifier.weight(1f), Hue.Amber)
                Stat("calls", "${me.calls}", Modifier.weight(1f))
                Stat("rounds", "${me.roundsTotal}", Modifier.weight(1f))
            }
            if (me.roundsPending > 0) Text(if (me.roundsPending == 1) "1 sealed round is waiting for its result." else "${me.roundsPending} sealed rounds are waiting for results.", style = MaterialTheme.typography.bodySmall, color = Hue.Muted)
        }
    }
}

@Composable
private fun Calibration(me: Me) {
    Panel {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Label("Calibration")
            Text(
                "Across: how sure you said you were. Up: how often you were right. On the dashed line your confidence is honest; below it you are overconfident.",
                style = MaterialTheme.typography.bodySmall,
                color = Hue.Muted,
            )
            if (me.calls == 0) {
                Centered("Your chart fills in after your first scored round.")
            } else {
                val context = LocalContext.current
                CalibrationChart(me.calibration)
                Row(Modifier.fillMaxWidth()) {
                    me.calibration.forEach { b ->
                        Column(Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally) {
                            Text("${b.from}–${b.to}%", style = MaterialTheme.typography.labelSmall, color = Hue.Muted)
                            Text(if (b.n == 0) "-" else "${Fmt.share(b.actual)} of ${b.n}", style = MaterialTheme.typography.bodySmall, fontFamily = Numbers)
                        }
                    }
                }
                OutlinedButton(onClick = { Share.calibration(context, me) }, modifier = Modifier.fillMaxWidth()) {
                    Text("Share my calibration card", color = Hue.Text)
                }
            }
        }
    }
}

@Composable
private fun Slots(me: Me) {
    Panel {
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Label("Where your edge is")
            listOf("major" to "Solana majors", "longtail" to "Long-tail tokens", "stock" to "Tokenized stocks").forEach { (k, name) ->
                val st = me.bySlot[k]
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(name, modifier = Modifier.weight(1f))
                    Text(if (st == null || st.n == 0) "-" else "${Fmt.share(st.hitRate)} · skill ${String.format(Locale.US, "%.2f", st.skill ?: 0.0)} · ${st.n}", fontFamily = Numbers, color = Hue.Muted, style = MaterialTheme.typography.bodySmall)
                }
            }
        }
    }
}

@Composable
private fun Recent(vm: HunchViewModel, recent: List<RecentRound>) {
    Panel {
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Label("Recent rounds")
            recent.take(10).forEach { r ->
                Row(Modifier.fillMaxWidth().clickable { vm.openRoundById(r.seal.roundId) }, verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text("${if (r.kind == "daily") "Daily" else "Practice"} · ${r.day}", style = MaterialTheme.typography.bodySmall, color = Hue.Muted)
                        Text(
                            r.symbols.mapIndexed { i, sym ->
                                val c = r.seal.calls.getOrNull(i)
                                val res = r.seal.result?.getOrNull(i)
                                val mark = when {
                                    res == null -> ""
                                    res.void -> " ·"
                                    res.hit -> " ✓"
                                    else -> " ✗"
                                }
                                "$sym ${if (c?.dir == 'U') "▲" else "▼"}${c?.conf ?: ""}$mark"
                            }.joinToString("   "),
                            fontFamily = Numbers,
                            style = MaterialTheme.typography.bodySmall,
                        )
                    }
                    val p = r.seal.points
                    Text(if (p == null) "…" else Fmt.signed(p), fontFamily = Numbers, color = when {
                        p == null -> Hue.Muted
                        p >= 0 -> Hue.Up
                        else -> Hue.Down
                    })
                }
            }
        }
    }
}

@Composable
private fun WalletPnl(vm: HunchViewModel, s: UiState) {
    Panel {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Label("Your on-chain trading, for contrast")
            Text(
                "Hunch measures your calls. Coingecko's wallet PnL shows how this wallet's actual Solana trades went. Shown only on request.",
                style = MaterialTheme.typography.bodySmall,
                color = Hue.Muted,
            )
            val p = s.pnl
            when {
                p != null -> {
                    Row {
                        Stat("realized PnL", Fmt.usd(p.realizedUsd), Modifier.weight(1f), if ((p.realizedUsd ?: 0.0) >= 0) Hue.Up else Hue.Down)
                        Stat("unrealized", Fmt.usd(p.unrealizedUsd), Modifier.weight(1f), if ((p.unrealizedUsd ?: 0.0) >= 0) Hue.Up else Hue.Down)
                        Stat("tokens", "${p.tokens}", Modifier.weight(1f))
                    }
                    p.top.forEach { t ->
                        Row {
                            Text(t.symbol ?: t.name ?: "?", modifier = Modifier.weight(1f), style = MaterialTheme.typography.bodySmall)
                            Text("${Fmt.usd(t.realizedUsd)} realized", fontFamily = Numbers, style = MaterialTheme.typography.bodySmall, color = Hue.Muted)
                        }
                    }
                }
                s.pnlLoading -> Text("Loading…", color = Hue.Muted)
                else -> {
                    s.pnlError?.let { Text(it, color = Hue.Down, style = MaterialTheme.typography.bodySmall) }
                    OutlinedButton(onClick = { vm.loadPnl() }) { Text("Show my wallet PnL", color = Hue.Text) }
                }
            }
        }
    }
}

@Composable
private fun SettingsPanel(vm: HunchViewModel, s: UiState) {
    val context = LocalContext.current
    Panel {
        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Label("Settings")
            Text("Seal network", style = MaterialTheme.typography.titleMedium)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf(Wallet.DEVNET to "Devnet · free", Wallet.MAINNET to "Mainnet · you pay").forEach { (k, label) ->
                    FilterChip(
                        selected = s.network == k,
                        onClick = { vm.setNetwork(k) },
                        label = { Text(label) },
                        colors = FilterChipDefaults.filterChipColors(selectedContainerColor = Hue.Accent.copy(alpha = 0.25f), selectedLabelColor = Hue.Text),
                    )
                }
            }
            Text(
                "Devnet seals are paid by Hunch. Mainnet seals cost your wallet about 0.000005 SOL and live on mainnet for good.",
                style = MaterialTheme.typography.bodySmall,
                color = Hue.Muted,
            )
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text("Daily moment reminder", style = MaterialTheme.typography.titleMedium)
                    Text("A notification when the round opens, and when your results are in.", style = MaterialTheme.typography.bodySmall, color = Hue.Muted)
                }
                Switch(checked = s.reminders, onCheckedChange = vm::setReminders)
            }
            if (s.reminders && !canExact(context) && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                TextButton(onClick = {
                    runCatching { context.startActivity(Intent(Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
                }, modifier = Modifier.padding(0.dp)) { Text("Allow on-the-minute reminders") }
            }
            if (s.wallet != null) {
                Button(onClick = { vm.disconnect() }) { Text("Disconnect wallet") }
            }
        }
    }
}

private fun canExact(context: Context): Boolean =
    Build.VERSION.SDK_INT < Build.VERSION_CODES.S || context.getSystemService(AlarmManager::class.java).canScheduleExactAlarms()
