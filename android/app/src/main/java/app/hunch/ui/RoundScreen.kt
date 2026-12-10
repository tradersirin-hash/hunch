package app.hunch.ui

import androidx.activity.ComponentActivity
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import app.hunch.Call
import app.hunch.Card
import app.hunch.CardResult
import app.hunch.Fmt
import app.hunch.HunchViewModel
import app.hunch.LivePrice
import app.hunch.Outcome
import app.hunch.Points
import app.hunch.Round
import app.hunch.SealStep
import app.hunch.Share
import app.hunch.UiState
import app.hunch.Wallet
import kotlin.math.roundToInt

@Composable
fun RoundScreen(host: ComponentActivity, vm: HunchViewModel, s: UiState, round: Round) {
    val now by rememberNow(s.clockOffset)
    val context = LocalContext.current
    val cards = round.cards.orEmpty()
    val sealed = round.mine
    val editable = sealed == null && round.state == "open" && now < round.closesAt
    Column(Modifier.fillMaxSize().background(Hue.Bg).statusBarsPadding().navigationBarsPadding()) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            TextButton(onClick = vm::closeRound) { Text("← Back", color = Hue.Muted) }
            Spacer(Modifier.weight(1f))
            StatusChip(round, now)
            Spacer(Modifier.width(8.dp))
        }
        LazyColumn(
            Modifier.weight(1f),
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = 16.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            item {
                Column {
                    Text(if (round.isDaily) "Daily Hunch" else "Practice round", style = MaterialTheme.typography.headlineMedium)
                    val horizon = ((round.resolveAt - round.opensAt) / 60_000).toInt()
                    Text(
                        "Will each price be above or below its line at ${Fmt.localClock(round.resolveAt)}, $horizon minutes after the round opened? Pick a side, then say how sure you are.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = Hue.Muted,
                    )
                }
            }
            if (cards.isEmpty()) item { Centered("The cards appear when the round opens.") }
            items(cards.size) { i ->
                MarketCard(
                    card = cards[i],
                    call = s.draft.getOrNull(i),
                    editable = editable,
                    onCall = { vm.setCall(i, it) },
                    live = s.live?.cards?.getOrNull(i),
                    outcome = round.outcome?.getOrNull(i),
                    result = sealed?.result?.getOrNull(i),
                    crowdUp = round.crowd?.upShare?.getOrNull(i),
                )
            }
            item {
                round.crowd?.let { c ->
                    Text(
                        if (c.players == 1) "1 player sealed this round" else "${c.players} players sealed this round",
                        style = MaterialTheme.typography.bodySmall,
                        color = Hue.Muted,
                    )
                }
                Attribution()
            }
        }
        SealBar(host, vm, s, round, editable)
        if (round.state == "resolved" && sealed != null) {
            Row(Modifier.fillMaxWidth().padding(16.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                OutlinedButton(onClick = { openUrl(context, Fmt.explorerTx(sealed.signature, sealed.network)) }, modifier = Modifier.weight(1f)) {
                    Text("Seal on explorer", color = Hue.Text)
                }
                Button(onClick = { Share.round(context, round, sealed) }, modifier = Modifier.weight(1f)) { Text("Share result") }
            }
        }
    }
}

@Composable
private fun StatusChip(round: Round, now: Long) {
    when {
        round.state == "resolved" -> Pill("FINAL", Hue.Accent, filled = true)
        round.state == "upcoming" || now < round.opensAt -> Pill("OPENS IN ${Fmt.countdown(round.opensAt - now)}", Hue.Muted)
        now < round.closesAt -> Pill("OPEN · ${Fmt.countdown(round.closesAt - now)} LEFT", Hue.Amber, filled = true)
        now < round.resolveAt -> Pill("RESOLVES IN ${Fmt.countdown(round.resolveAt - now)}", Hue.Accent)
        else -> Pill("SCORING…", Hue.Accent)
    }
}

@Composable
private fun MarketCard(
    card: Card,
    call: Call?,
    editable: Boolean,
    onCall: (Call?) -> Unit,
    live: LivePrice?,
    outcome: Outcome?,
    result: CardResult?,
    crowdUp: Double?,
) {
    val border = when {
        result == null || result.void -> Hue.Outline
        result.hit -> Hue.Up
        else -> Hue.Down
    }
    Panel(borderColor = border) {
        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                TokenImage(card.image, card.symbol)
                Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f)) {
                    Text(card.symbol, style = MaterialTheme.typography.titleLarge)
                    Text(card.name ?: "", style = MaterialTheme.typography.bodySmall, color = Hue.Muted, maxLines = 1)
                }
                Label(Fmt.slotLabel(card.slot))
            }
            Row(verticalAlignment = Alignment.Bottom) {
                Column(Modifier.weight(1f)) {
                    Text("LINE", style = MaterialTheme.typography.labelSmall, color = Hue.Muted)
                    Text(Fmt.price(card.line), style = MaterialTheme.typography.headlineMedium, fontFamily = Numbers)
                }
                if (live?.price != null) {
                    Column(horizontalAlignment = Alignment.End) {
                        Text("NOW", style = MaterialTheme.typography.labelSmall, color = Hue.Muted)
                        val c = if ((live.vsLinePct ?: 0.0) >= 0) Hue.Up else Hue.Down
                        Text("${Fmt.price(live.price)}  ${Fmt.pct(live.vsLinePct, 2)}", color = c, fontFamily = Numbers, style = MaterialTheme.typography.titleMedium)
                    }
                }
            }
            Sparkline(card.spark, card.line, livePrice = live?.price)
            Text(
                "Line = last 5-minute close at ${Fmt.localClock(card.lineAt)} · ${card.poolName ?: ""} on ${card.dex ?: "-"}",
                style = MaterialTheme.typography.bodySmall,
                color = Hue.Muted,
            )
            Facts(card)
            if (editable) {
                CallPicker(call, onCall)
            } else if (call != null) {
                CallSummary(call, crowdUp, outcome, result)
            }
        }
    }
}

@Composable
private fun Facts(card: Card) {
    val f = card.facts
    when (card.slot) {
        "longtail" -> {
            FactRow(listOf("holders" to Fmt.count(f.holders), "top 10 hold" to (f.top10Pct?.let { "${it.roundToInt()}%" } ?: "-"), "GT score" to (f.gtScore?.let { "${it.roundToInt()}" } ?: "-")))
            FactRow(listOf("liquidity" to Fmt.usd(f.liquidityUsd), "pool age" to (f.poolAgeDays?.let { "${it}d" } ?: "-"), "1h" to Fmt.pct(f.change1hPct)))
            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                f.mintAuthority?.let { Pill(if (it == "no") "mint renounced" else "mint authority on", if (it == "no") Hue.Up else Hue.Amber) }
                f.freezeAuthority?.let { Pill(if (it == "no") "no freeze" else "freeze authority on", if (it == "no") Hue.Up else Hue.Amber) }
                if (f.buys24h != null && f.sells24h != null) Pill("${Fmt.count(f.buys24h)} buys / ${Fmt.count(f.sells24h)} sells")
            }
            Text(
                if (card.source == "megafilter") "Picked by Coingecko's pool megafilter: liquid, at least 3 days old, busy, listed on Coingecko." else "Picked from Coingecko's trending Solana pools, after liquidity and age checks.",
                style = MaterialTheme.typography.bodySmall,
                color = Hue.Muted,
            )
        }
        "stock" -> {
            FactRow(listOf("liquidity" to Fmt.usd(f.liquidityUsd), "24h volume" to Fmt.usd(f.volume24hUsd), "24h" to Fmt.pct(f.change24hPct)))
            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Pill(Fmt.session(f.session), if (f.session == "open") Hue.Up else Hue.Muted)
                card.issuer?.let { Pill(it) }
            }
            card.weekend?.takeIf { it.scored > 0 }?.let {
                Text(
                    "Weekend Gap record: Friday's on-chain close called Monday's direction ${it.hits} of ${it.scored} weekends.",
                    style = MaterialTheme.typography.bodySmall,
                    color = Hue.Muted,
                )
            }
        }
        else -> {
            FactRow(listOf("liquidity" to Fmt.usd(f.liquidityUsd), "24h volume" to Fmt.usd(f.volume24hUsd), "24h" to Fmt.pct(f.change24hPct)))
            card.sentimentUp?.let {
                Text("Coingecko community today: ${it.roundToInt()}% bullish", style = MaterialTheme.typography.bodySmall, color = Hue.Muted)
            }
        }
    }
}

@Composable
private fun CallPicker(call: Call?, onCall: (Call?) -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            DirButton("▲  Higher", Hue.Up, call?.dir == 'U', Modifier.weight(1f)) { onCall(Call('U', call?.conf ?: 65)) }
            DirButton("▼  Lower", Hue.Down, call?.dir == 'D', Modifier.weight(1f)) { onCall(Call('D', call?.conf ?: 65)) }
        }
        if (call != null) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("How sure?", style = MaterialTheme.typography.bodyMedium, color = Hue.Muted)
                Spacer(Modifier.weight(1f))
                Text("${call.conf}%", style = MaterialTheme.typography.titleLarge, fontFamily = Numbers)
            }
            Slider(
                value = call.conf.toFloat(),
                onValueChange = { onCall(call.copy(conf = ((it / 5).roundToInt() * 5).coerceIn(50, 95))) },
                valueRange = 50f..95f,
                steps = 8,
                colors = SliderDefaults.colors(thumbColor = Hue.Accent, activeTrackColor = Hue.Accent),
            )
            Text(
                "Right: ${Fmt.signed(Points.ifRight(call.conf))}   ·   Wrong: ${Fmt.signed(Points.ifWrong(call.conf))}",
                style = MaterialTheme.typography.bodySmall,
                color = Hue.Muted,
                fontFamily = Numbers,
            )
        }
    }
}

@Composable
private fun DirButton(text: String, color: Color, selected: Boolean, modifier: Modifier, onClick: () -> Unit) {
    if (selected) {
        Button(
            onClick = onClick,
            modifier = modifier.height(52.dp),
            shape = RoundedCornerShape(14.dp),
            colors = ButtonDefaults.buttonColors(containerColor = color, contentColor = Hue.Bg),
        ) { Text(text, fontWeight = FontWeight.Bold) }
    } else {
        OutlinedButton(onClick = onClick, modifier = modifier.height(52.dp), shape = RoundedCornerShape(14.dp)) {
            Text(text, color = color, fontWeight = FontWeight.Bold)
        }
    }
}

@Composable
private fun CallSummary(call: Call, crowdUp: Double?, outcome: Outcome?, result: CardResult?) {
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            val up = call.dir == 'U'
            Text(
                "You: ${if (up) "▲ higher" else "▼ lower"}, ${call.conf}% sure",
                color = if (up) Hue.Up else Hue.Down,
                style = MaterialTheme.typography.titleMedium,
                modifier = Modifier.weight(1f),
            )
            if (result != null) {
                when {
                    result.void -> Pill("VOID", Hue.Flat)
                    result.hit -> Pill("✓ ${Fmt.signed(result.points)}", Hue.Up, filled = true)
                    else -> Pill("✗ ${Fmt.signed(result.points)}", Hue.Down, filled = true)
                }
            }
        }
        if (outcome != null) {
            val text = when (outcome.dir) {
                'U' -> "Closed ${Fmt.price(outcome.close)}: above the line"
                'D' -> "Closed ${Fmt.price(outcome.close)}: below the line"
                else -> "No move or no trade at the resolve minute, so this card does not count."
            }
            Text(text, style = MaterialTheme.typography.bodySmall, color = Hue.Muted)
        }
        crowdUp?.let {
            Text("Crowd: ${Fmt.share(it)} said higher", style = MaterialTheme.typography.bodySmall, color = Hue.Muted)
        }
    }
}

@Composable
private fun SealBar(host: ComponentActivity, vm: HunchViewModel, s: UiState, round: Round, editable: Boolean) {
    val context = LocalContext.current
    val step = s.seal
    val ready = s.draft.all { it != null }
    if (!editable && step !is SealStep.Confirming && step !is SealStep.Done && step !is SealStep.Failed) return
    if (step is SealStep.Done && round.state == "resolved") return
    Column(
        Modifier.fillMaxWidth().background(Hue.Surface).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        when (step) {
            SealStep.Idle -> {
                Button(
                    onClick = { vm.seal(host) },
                    enabled = ready,
                    modifier = Modifier.fillMaxWidth().height(56.dp),
                    shape = RoundedCornerShape(16.dp),
                ) { Text(if (ready) "Seal my 3 calls on Solana" else "Call all 3 cards to seal", fontWeight = FontWeight.Bold) }
                Text(
                    if (s.network == Wallet.MAINNET) "Mainnet: your wallet pays the network fee (about 0.000005 SOL)."
                    else "Free: sealed on Solana devnet, Hunch pays the fee. Your wallet only signs.",
                    style = MaterialTheme.typography.bodySmall,
                    color = Hue.Muted,
                )
            }
            SealStep.Building -> Progress("Preparing the seal transaction…")
            SealStep.InWallet -> Progress("Approve the seal in your wallet now: the transaction expires in under a minute")
            SealStep.InWalletAgain -> Progress("That one expired in the wallet. Approve the fresh one now")
            is SealStep.Confirming -> Progress("Confirming on Solana ${s.network}…")
            is SealStep.Done -> {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("✓ Sealed on Solana ${step.seal.network}", color = Hue.Up, style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
                    TextButton(onClick = { openUrl(context, Fmt.explorerTx(step.seal.signature, step.seal.network)) }) { Text("Explorer") }
                }
                Text(
                    "Your calls are in a memo signed by your wallet. The result arrives at ${Fmt.localClock(round.resolveAt)}; we will notify you.",
                    style = MaterialTheme.typography.bodySmall,
                    color = Hue.Muted,
                )
            }
            is SealStep.Failed -> {
                Text(step.message, color = Hue.Down, style = MaterialTheme.typography.bodyMedium)
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    if (editable) OutlinedButton(onClick = vm::resetSealError) { Text("Try again", color = Hue.Text) }
                    if (step.suggestMainnet && editable) {
                        Button(onClick = { vm.setNetwork(Wallet.MAINNET); vm.resetSealError() }) { Text("Use mainnet") }
                    }
                }
            }
        }
    }
}

@Composable
private fun Progress(text: String) {
    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth().height(56.dp)) {
        CircularProgressIndicator(Modifier.padding(end = 12.dp).width(24.dp).height(24.dp), strokeWidth = 2.5.dp, color = Hue.Accent)
        Text(text, style = MaterialTheme.typography.titleMedium)
    }
}
