package app.hunch.ui

import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import app.hunch.Fmt
import app.hunch.HunchViewModel
import app.hunch.Round
import app.hunch.Today
import app.hunch.UiState
import com.solanamobile.seekerconnect.compose.SeekerConnectButton

@Composable
fun TodayScreen(host: ComponentActivity, vm: HunchViewModel, s: UiState, padding: PaddingValues) {
    val now by rememberNow(s.clockOffset)
    LazyColumn(
        contentPadding = PaddingValues(
            start = 16.dp,
            end = 16.dp,
            top = padding.calculateTopPadding() + 8.dp,
            bottom = padding.calculateBottomPadding() + 16.dp,
        ),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        item {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("Hunch", style = MaterialTheme.typography.headlineLarge, modifier = Modifier.weight(1f))
                s.wallet?.let { Pill(Fmt.shortAddress(it), Hue.Muted) }
                TextButton(onClick = { vm.refresh() }) { Text(if (s.loading) "…" else "↻", color = Hue.Muted) }
            }
        }
        s.error?.let { e ->
            item {
                Panel(borderColor = Hue.Down) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(e, color = Hue.Down, modifier = Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
                        TextButton(onClick = vm::dismissError) { Text("OK", color = Hue.Muted) }
                    }
                }
            }
        }
        if (s.wallet == null) item { Onboarding(host, vm, s) }
        val today = s.today
        if (today == null) {
            item { Centered(if (s.loading) "Loading today's moment…" else "Today's moment is not loaded yet.") }
        } else {
            item { DailyPanel(vm, s, today, now) }
            if (s.wallet != null) item { PracticePanel(vm, s, now) }
            today.previous?.takeIf { it.mine != null || it.state == "resolved" }?.let { prev -> item { PreviousPanel(vm, prev) } }
        }
        item { HowItWorks() }
        item { Attribution() }
    }
}

@Composable
private fun Onboarding(host: ComponentActivity, vm: HunchViewModel, s: UiState) {
    Panel {
        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text("One random minute a day. Three markets. One honest score.", style = MaterialTheme.typography.titleLarge)
            Text(
                "Each day at a random minute, three Solana markets open for 3 minutes: a blue chip, a long-tail token and a tokenized stock. Call each one higher or lower for the next hour and say how sure you are. Your wallet seals the calls on Solana, so they cannot change after the fact.",
                style = MaterialTheme.typography.bodyMedium,
                color = Hue.Muted,
            )
            SeekerConnectButton(onClick = { vm.connect(host) }, enabled = !s.connecting, darkTheme = true, modifier = Modifier.fillMaxWidth())
            Text("Free to play: seals go to Solana devnet and Hunch pays the fee.", style = MaterialTheme.typography.bodySmall, color = Hue.Muted)
        }
    }
}

@Composable
private fun DailyPanel(vm: HunchViewModel, s: UiState, today: Today, now: Long) {
    val d = today.daily
    val mine = d.mine
    val open = now >= d.opensAt && now < d.closesAt
    Panel(borderColor = if (open) Hue.Amber else Hue.Outline) {
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Label("Today's moment", if (open) Hue.Amber else Hue.Muted)
            Row(verticalAlignment = Alignment.Bottom) {
                Text(Fmt.localClock(d.opensAt), style = MaterialTheme.typography.headlineLarge, fontFamily = Numbers)
                Spacer(Modifier.width(8.dp))
                Text("${Fmt.utcClock(d.opensAt)} UTC", style = MaterialTheme.typography.bodySmall, color = Hue.Muted, modifier = Modifier.weight(1f))
            }
            when {
                now < d.opensAt -> {
                    Text("Opens in ${Fmt.countdown(d.opensAt - now)}", style = MaterialTheme.typography.titleMedium)
                    Text(
                        "When it opens you have 3 minutes to call 3 markets. They resolve ${today.dailyHorizonMin} minutes later. ${if (s.reminders) "We will ping you." else "Reminders are off (You tab)."}",
                        style = MaterialTheme.typography.bodyMedium,
                        color = Hue.Muted,
                    )
                }
                open && mine == null -> {
                    Text("Open now · ${Fmt.countdown(d.closesAt - now)} left", style = MaterialTheme.typography.titleLarge, color = Hue.Amber)
                    if (s.wallet != null) {
                        Button(
                            onClick = { vm.openRound(d) },
                            modifier = Modifier.fillMaxWidth().height(56.dp),
                            shape = RoundedCornerShape(16.dp),
                            colors = ButtonDefaults.buttonColors(containerColor = Hue.Amber, contentColor = Hue.Bg),
                        ) { Text("Play today's Hunch", fontWeight = FontWeight.Bold) }
                    } else {
                        Text("Connect a wallet above to play.", color = Hue.Muted)
                    }
                }
                mine != null -> {
                    val pts = mine.points
                    if (d.state == "resolved" && pts != null) {
                        Text("You scored ${Fmt.signed(pts)} · ${mine.hits ?: 0}/${mine.scored ?: 0} right", style = MaterialTheme.typography.titleLarge, color = if (pts >= 0) Hue.Up else Hue.Down)
                    } else {
                        Text("✓ Sealed · result at ${Fmt.localClock(d.resolveAt)}", style = MaterialTheme.typography.titleMedium, color = Hue.Up)
                    }
                    OutlinedButton(onClick = { vm.openRound(d) }, modifier = Modifier.fillMaxWidth()) { Text("View my calls", color = Hue.Text) }
                }
                else -> {
                    val players = d.crowd?.players ?: 0
                    Text(
                        when {
                            d.state == "missed" -> "Today's round did not run: the server could not deal the cards in its window. Practice rounds still work."
                            d.state == "resolved" -> "Today's round is scored. $players ${if (players == 1) "player" else "players"} sealed calls."
                            now >= d.resolveAt -> "Today's window has closed and the round is being scored."
                            else -> "Today's window has closed. $players ${if (players == 1) "player" else "players"} sealed calls; the result is at ${Fmt.localClock(d.resolveAt)}."
                        },
                        style = MaterialTheme.typography.bodyMedium,
                        color = Hue.Muted,
                    )
                    if (d.cards != null) OutlinedButton(onClick = { vm.openRound(d) }, modifier = Modifier.fillMaxWidth()) { Text("See today's cards", color = Hue.Text) }
                }
            }
            if (now >= d.closesAt) {
                Text("Tomorrow's moment: ${Fmt.localClock(today.next.opensAt)}", style = MaterialTheme.typography.bodySmall, color = Hue.Muted)
            }
        }
    }
}

@Composable
private fun PracticePanel(vm: HunchViewModel, s: UiState, now: Long) {
    val p = s.practice
    val active = p != null && p.state != "resolved" && (p.mine != null || now < p.closesAt)
    Panel {
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Label("Practice")
            Text(
                "Any time: three fresh cards, 3 minutes to call, resolved ${s.today?.practiceHorizonMin ?: 10} minutes later. Practice counts toward your calibration, not the league.",
                style = MaterialTheme.typography.bodyMedium,
                color = Hue.Muted,
            )
            if (active && p != null) {
                val status = when {
                    p.mine == null -> "Open · ${Fmt.countdown(p.closesAt - now)} left to call"
                    now < p.resolveAt -> "Sealed · result in ${Fmt.countdown(p.resolveAt - now)}"
                    else -> "Sealed · scoring…"
                }
                Text(status, style = MaterialTheme.typography.titleMedium, color = if (p.mine == null) Hue.Amber else Hue.Up)
                Button(onClick = { vm.openRound(p) }, modifier = Modifier.fillMaxWidth()) { Text(if (p.mine == null) "Continue practice" else "View practice round") }
            } else {
                if (p != null && p.state == "resolved" && p.mine?.points != null) {
                    Text("Last practice: ${Fmt.signed(p.mine.points)} · ${p.mine.hits}/${p.mine.scored} right", style = MaterialTheme.typography.titleMedium)
                }
                Button(onClick = { vm.startPractice() }, enabled = !s.loading, modifier = Modifier.fillMaxWidth()) { Text("Start a practice round") }
            }
        }
    }
}

@Composable
private fun PreviousPanel(vm: HunchViewModel, prev: Round) {
    Panel {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Label("Yesterday")
                val mine = prev.mine
                Text(
                    when {
                        mine?.points != null -> "${Fmt.signed(mine.points)} points · ${mine.hits}/${mine.scored} right"
                        mine != null -> "Sealed, scoring…"
                        else -> "${prev.crowd?.players ?: 0} players · you sat it out"
                    },
                    style = MaterialTheme.typography.titleMedium,
                )
            }
            TextButton(onClick = { vm.openRound(prev) }) { Text("Open") }
        }
    }
}

@Composable
private fun HowItWorks() {
    Panel {
        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Label("How scoring works")
            Text(
                "Each call is a probability: ▲ at 70% means you think there is a 70% chance the price ends above the line. Hunch scores it with the Brier rule, turned into points: 100 × (1 − 4 × Brier). A 70% call earns +64 when right and costs −96 when wrong; a 50% call is always 0. Saying exactly how sure you are is the best strategy, and your calibration chart shows how honest your hunches are.",
                style = MaterialTheme.typography.bodySmall,
                color = Hue.Muted,
            )
            Text(
                "Lines and results use the same Solana pool on Coingecko's on-chain data: the line is the last 5-minute close when the round opens, the result is the 1-minute close at the resolve time. A card with no trade or no move is void.",
                style = MaterialTheme.typography.bodySmall,
                color = Hue.Muted,
            )
        }
    }
}
