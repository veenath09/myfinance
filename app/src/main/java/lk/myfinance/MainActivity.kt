package lk.myfinance

import android.content.Intent
import android.os.Bundle
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.AccountBalanceWallet
import androidx.compose.material.icons.outlined.Home
import androidx.compose.material.icons.outlined.Insights
import androidx.compose.material.icons.outlined.MoreHoriz
import androidx.compose.material.icons.outlined.PieChart
import androidx.compose.material3.Badge
import androidx.compose.material3.BadgedBox
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.biometric.BiometricManager
import androidx.biometric.BiometricManager.Authenticators.BIOMETRIC_WEAK
import androidx.biometric.BiometricManager.Authenticators.DEVICE_CREDENTIAL
import androidx.biometric.BiometricPrompt
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.ui.Alignment
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import androidx.fragment.app.FragmentActivity
import androidx.lifecycle.lifecycleScope
import lk.myfinance.security.secureWindow
import lk.myfinance.ui.PrimaryButton
import androidx.navigation.NavHostController
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import kotlinx.coroutines.launch
import lk.myfinance.data.ThemeMode
import lk.myfinance.sms.SmsImporter
import lk.myfinance.ui.AccountsScreen
import lk.myfinance.ui.AnalyticsScreen
import lk.myfinance.ui.AppTheme
import lk.myfinance.ui.BudgetScreen
import lk.myfinance.ui.HomeScreen
import lk.myfinance.ui.LimitsScreen
import lk.myfinance.ui.MoreScreen
import lk.myfinance.ui.OnboardingScreen
import lk.myfinance.ui.PlansScreen
import lk.myfinance.ui.ReviewScreen
import lk.myfinance.ui.SavingsScreen
import lk.myfinance.ui.SettingsScreen
import lk.myfinance.ui.SpendingScreen
import lk.myfinance.ui.TransactionsScreen
import lk.myfinance.ui.ext

class MainActivity : FragmentActivity() {
    private val routeRequest = mutableStateOf<String?>(null)

    // App lock: locked on every cold start and after 60 seconds in the background.
    private val unlocked = mutableStateOf(false)
    private val lockProblem = mutableStateOf<String?>(null)
    private var backgroundedAt = 0L
    private var prompting = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        secureWindow()
        routeRequest.value = safeRoute(intent)
        setContent {
            val ledger = app.ledger
            val settings by ledger.settingsState.collectAsStateWithLifecycle()
            AppTheme(settings.theme) {
                val bg = MaterialTheme.colorScheme.background
                val dark = settings.theme != ThemeMode.LIGHT && (settings.theme == ThemeMode.DARK || bg.toArgb() == 0xFF000000.toInt())
                LaunchedEffect(dark) {
                    enableEdgeToEdge(
                        statusBarStyle = if (dark) SystemBarStyle.dark(android.graphics.Color.BLACK) else SystemBarStyle.light(android.graphics.Color.WHITE, android.graphics.Color.BLACK),
                        navigationBarStyle = if (dark) SystemBarStyle.dark(android.graphics.Color.BLACK) else SystemBarStyle.light(android.graphics.Color.WHITE, android.graphics.Color.BLACK),
                    )
                }
                Box(Modifier.fillMaxSize().background(bg).systemBarsPadding()) {
                    when {
                        !unlocked.value -> LockGate(lockProblem.value) { authenticate() }
                        !settings.onboarded -> OnboardingScreen(onDone = {})
                        else -> AppNav(routeRequest.value) { routeRequest.value = null }
                    }
                }
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        routeRequest.value = safeRoute(intent)
    }

    override fun onStart() {
        super.onStart()
        if (backgroundedAt > 0 && System.currentTimeMillis() - backgroundedAt > LOCK_AFTER_MS) unlocked.value = false
        if (!unlocked.value) authenticate()
    }

    override fun onStop() {
        super.onStop()
        backgroundedAt = System.currentTimeMillis()
    }

    private fun authenticate() {
        if (prompting || unlocked.value) return
        val allowed = BIOMETRIC_WEAK or DEVICE_CREDENTIAL
        if (BiometricManager.from(this).canAuthenticate(allowed) != BiometricManager.BIOMETRIC_SUCCESS) {
            // No fingerprint, face, PIN, pattern or password on the phone: refuse to open.
            lockProblem.value = "Set a screen lock (PIN, pattern, password or fingerprint) on your phone to use MyFinance. Your money data stays locked until then."
            return
        }
        lockProblem.value = null
        prompting = true
        val prompt = BiometricPrompt(this, ContextCompat.getMainExecutor(this), object : BiometricPrompt.AuthenticationCallback() {
            override fun onAuthenticationSucceeded(result: BiometricPrompt.AuthenticationResult) {
                prompting = false
                unlocked.value = true
                backgroundedAt = 0
                catchUp()
            }
            override fun onAuthenticationError(errorCode: Int, errString: CharSequence) {
                prompting = false
            }
        })
        prompt.authenticate(
            BiometricPrompt.PromptInfo.Builder()
                .setTitle("Unlock MyFinance")
                .setSubtitle("Use your fingerprint, face or phone PIN")
                .setAllowedAuthenticators(allowed)
                .build(),
        )
    }

    override fun onResume() {
        super.onResume()
        if (unlocked.value) catchUp()
    }

    /**
     * Catch up on anything the SMS receiver missed (phone killed the app, permission was off) and apply
     * due changes. Runs on resume when already unlocked, and right after unlocking: onResume comes
     * before the fingerprint prompt finishes, so without the second call a cold start never caught up.
     */
    private fun catchUp() {
        lifecycleScope.launch {
            app.ledger.housekeeping()
            SmsImporter.catchUp(this@MainActivity)
        }
    }

    companion object {
        const val EXTRA_ROUTE = "route"
        private const val LOCK_AFTER_MS = 60_000L
        /** Screens other apps or notifications may open. Anything else is ignored. */
        private val ROUTES = setOf("home", "budget", "accounts", "plans", "more", "review", "transactions", "limits", "savings", "settings", "spending", "analytics")
        private fun safeRoute(intent: Intent?): String? = intent?.getStringExtra(EXTRA_ROUTE)?.takeIf { it in ROUTES }
    }
}

@Composable
private fun LockGate(problem: String?, onUnlock: () -> Unit) {
    Column(
        Modifier.fillMaxSize().padding(32.dp),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Icon(Icons.Outlined.Lock, null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.height(48.dp))
        Spacer(Modifier.height(16.dp))
        Text("MyFinance is locked", style = MaterialTheme.typography.headlineSmall)
        Spacer(Modifier.height(8.dp))
        Text(problem ?: "Unlock with your fingerprint, face or phone PIN.", color = MaterialTheme.ext.muted, textAlign = TextAlign.Center, fontSize = 14.sp)
        Spacer(Modifier.height(24.dp))
        PrimaryButton(if (problem == null) "Unlock" else "Try again", onUnlock)
    }
}

private data class Tab(val route: String, val label: String, val icon: ImageVector)

private val tabs = listOf(
    Tab("home", "Home", Icons.Outlined.Home),
    Tab("budget", "Budget", Icons.Outlined.PieChart),
    Tab("analytics", "Analytics", Icons.Outlined.Insights),
    Tab("accounts", "Accounts", Icons.Outlined.AccountBalanceWallet),
    Tab("more", "More", Icons.Outlined.MoreHoriz),
)

@Composable
private fun AppNav(request: String?, onHandled: () -> Unit) {
    val nav = rememberNavController()
    val ledger = lk.myfinance.ui.ledger()
    val pending by ledger.pendingTxns.collectAsStateWithLifecycle()
    LaunchedEffect(request) {
        if (request != null) {
            nav.navigate(request) { launchSingleTop = true }
            onHandled()
        }
    }
    val go: (String) -> Unit = { nav.navigate(it) { launchSingleTop = true } }
    val back: () -> Unit = { nav.popBackStack() }
    Column(Modifier.fillMaxSize()) {
        NavHost(nav, startDestination = "home", modifier = Modifier.weight(1f)) {
            composable("home") { HomeScreen(go) }
            composable("budget") { BudgetScreen(go) }
            composable("accounts") { AccountsScreen() }
            composable("plans") { PlansScreen(back) }
            composable("more") { MoreScreen(go) }
            composable("review") { ReviewScreen(back) }
            composable("transactions") { TransactionsScreen(back) }
            composable("limits") { LimitsScreen(back) }
            composable("savings") { SavingsScreen(back) }
            composable("settings") { SettingsScreen(back) }
            composable("spending") { SpendingScreen(back) }
            composable("analytics") { AnalyticsScreen(go) }
        }
        BottomBar(nav, pending.size)
    }
}

@Composable
private fun BottomBar(nav: NavHostController, pendingCount: Int) {
    val entry by nav.currentBackStackEntryAsState()
    val current = entry?.destination?.route
    HorizontalDivider(color = MaterialTheme.colorScheme.outline)
    NavigationBar(containerColor = MaterialTheme.colorScheme.surfaceContainer, tonalElevation = androidx.compose.ui.unit.Dp(0f)) {
        tabs.forEach { t ->
            val selected = current == t.route ||
                (t.route == "more" && current in setOf("review", "transactions", "limits", "savings", "settings")) ||
                (t.route == "budget" && current == "plans") ||
                (t.route == "analytics" && current == "spending")
            NavigationBarItem(
                selected = selected,
                onClick = {
                    nav.navigate(t.route) {
                        popUpTo("home") { saveState = true }
                        launchSingleTop = true
                        restoreState = true
                    }
                },
                icon = {
                    if (t.route == "more" && pendingCount > 0) BadgedBox(badge = { Badge { Text("$pendingCount") } }) { Icon(t.icon, t.label) }
                    else Icon(t.icon, t.label)
                },
                label = { Text(t.label) },
                colors = NavigationBarItemDefaults.colors(
                    selectedIconColor = MaterialTheme.colorScheme.primary,
                    selectedTextColor = MaterialTheme.colorScheme.onBackground,
                    indicatorColor = MaterialTheme.colorScheme.primaryContainer,
                    unselectedIconColor = MaterialTheme.ext.muted,
                    unselectedTextColor = MaterialTheme.ext.muted,
                ),
            )
        }
    }
}
