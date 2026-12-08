package app.hunch.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import app.hunch.Fmt
import app.hunch.HunchViewModel
import app.hunch.LeagueRow
import app.hunch.UiState
import java.util.Locale

@Composable
fun LeagueScreen(vm: HunchViewModel, s: UiState, padding: PaddingValues) {
    val league = s.league
    LazyColumn(
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = padding.calculateTopPadding() + 8.dp, bottom = padding.calculateBottomPadding() + 16.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        item {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("League", style = MaterialTheme.typography.headlineLarge)
                Text(
                    "Daily rounds only, ranked by points. A Seeker Genesis Token counts once, so one Seeker is one seat with the ◆ mark.",
                    style = MaterialTheme.typography.bodySmall,
                    color = Hue.Muted,
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf("day" to "Last round", "week" to "This week", "all" to "All time").forEach { (k, label) ->
                        FilterChip(
                            selected = s.leaguePeriod == k,
                            onClick = { vm.loadLeague(k) },
                            label = { Text(label) },
                            colors = FilterChipDefaults.filterChipColors(selectedContainerColor = Hue.Accent.copy(alpha = 0.25f), selectedLabelColor = Hue.Text),
                        )
                    }
                }
            }
        }
        if (league == null) {
            item { Centered("Loading…") }
        } else if (league.rows.isEmpty()) {
            item { Centered("No scored daily rounds in this period yet. The first sealed call takes the top spot.") }
        } else {
            item {
                Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp)) {
                    Text("#", Modifier.width(32.dp), color = Hue.Muted, style = MaterialTheme.typography.labelSmall)
                    Text("PLAYER", Modifier.weight(1f), color = Hue.Muted, style = MaterialTheme.typography.labelSmall)
                    Text("HIT", Modifier.width(52.dp), color = Hue.Muted, style = MaterialTheme.typography.labelSmall)
                    Text("SKILL", Modifier.width(56.dp), color = Hue.Muted, style = MaterialTheme.typography.labelSmall)
                    Text("PTS", Modifier.width(56.dp), color = Hue.Muted, style = MaterialTheme.typography.labelSmall)
                }
            }
            items(league.rows, key = { it.wallet }) { row -> LeagueLine(row, row.wallet == s.wallet) }
        }
        item { Text("Skill = 1 − Brier ÷ 0.25: 0 is a coin flip, above 0 beats it.", style = MaterialTheme.typography.bodySmall, color = Hue.Muted) }
    }
}

@Composable
private fun LeagueLine(row: LeagueRow, me: Boolean) {
    Row(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .background(if (me) Hue.Accent.copy(alpha = 0.16f) else Hue.Surface)
            .padding(horizontal = 12.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text("${row.rank}", Modifier.width(32.dp), fontFamily = Numbers, fontWeight = FontWeight.Bold)
        Row(Modifier.weight(1f), verticalAlignment = Alignment.CenterVertically) {
            Text(if (me) "You" else Fmt.shortAddress(row.wallet), fontFamily = Numbers)
            if (row.seeker) {
                Spacer(Modifier.width(6.dp))
                Text("◆", color = Hue.Accent)
            }
            Spacer(Modifier.width(6.dp))
            Text("${row.rounds}r", color = Hue.Muted, style = MaterialTheme.typography.bodySmall)
        }
        Text(Fmt.share(row.hitRate), Modifier.width(52.dp), fontFamily = Numbers, color = Hue.Muted)
        Text(row.skill?.let { String.format(Locale.US, "%.2f", it) } ?: "-", Modifier.width(56.dp), fontFamily = Numbers, color = Hue.Muted)
        Text(Fmt.signed(row.points), Modifier.width(56.dp), fontFamily = Numbers, fontWeight = FontWeight.Bold, color = if (row.points >= 0) Hue.Up else Hue.Down)
    }
}
