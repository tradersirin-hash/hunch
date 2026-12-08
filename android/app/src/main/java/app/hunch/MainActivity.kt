package app.hunch

import android.Manifest
import android.content.Intent
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import app.hunch.ui.Hue
import app.hunch.ui.HunchTheme
import app.hunch.ui.LeagueScreen
import app.hunch.ui.NavGlyph
import app.hunch.ui.RoundScreen
import app.hunch.ui.TodayScreen
import app.hunch.ui.YouScreen
import com.solanamobile.seekerconnect.compose.SeekerConnectDialogs

class MainActivity : ComponentActivity() {
    private val vm: HunchViewModel by viewModels()
    private val askNotifications = registerForActivityResult(ActivityResultContracts.RequestPermission()) { }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        Reminders.channels(this)
        if (Build.VERSION.SDK_INT >= 33) askNotifications.launch(Manifest.permission.POST_NOTIFICATIONS)
        handle(intent)
        setContent { HunchTheme { Root(this, vm) } }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        handle(intent)
    }

    override fun onResume() {
        super.onResume()
        if (vm.ui.value.round == null) vm.refresh()
    }

    private fun handle(intent: Intent?) {
        val id = intent?.getStringExtra(Reminders.EXTRA_ROUND) ?: return
        intent.removeExtra(Reminders.EXTRA_ROUND)
        vm.openRoundById(id)
    }
}

@Composable
private fun Root(host: ComponentActivity, vm: HunchViewModel) {
    val s by vm.ui.collectAsState()
    val round = s.round
    Surface(Modifier.fillMaxSize(), color = Hue.Bg, contentColor = Hue.Text) { Screens(host, vm, s, round) }
    SeekerConnectDialogs(vm.dialogs, darkTheme = true)
}

@Composable
private fun Screens(host: ComponentActivity, vm: HunchViewModel, s: UiState, round: Round?) {
    if (round != null) {
        BackHandler { vm.closeRound() }
        RoundScreen(host, vm, s, round)
    } else {
        Scaffold(
            modifier = Modifier.fillMaxSize().background(Hue.Bg),
            containerColor = Hue.Bg,
            bottomBar = {
                NavigationBar(containerColor = Hue.Surface) {
                    listOf(Tab.TODAY to "today", Tab.LEAGUE to "league", Tab.YOU to "you").forEach { (tab, glyph) ->
                        val selected = s.tab == tab
                        NavigationBarItem(
                            selected = selected,
                            onClick = { vm.selectTab(tab) },
                            icon = { NavGlyph(glyph, if (selected) Hue.Text else Hue.Muted) },
                            label = { Text(tab.name.lowercase().replaceFirstChar { it.uppercase() }) },
                            colors = NavigationBarItemDefaults.colors(indicatorColor = Hue.Accent.copy(alpha = 0.25f)),
                        )
                    }
                }
            },
        ) { padding ->
            when (s.tab) {
                Tab.TODAY -> TodayScreen(host, vm, s, padding)
                Tab.LEAGUE -> LeagueScreen(vm, s, padding)
                Tab.YOU -> YouScreen(vm, s, padding)
            }
        }
    }
}
