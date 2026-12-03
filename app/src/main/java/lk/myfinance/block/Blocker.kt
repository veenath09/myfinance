package lk.myfinance.block

import android.accessibilityservice.AccessibilityService
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.provider.Settings
import android.text.TextUtils
import android.view.accessibility.AccessibilityEvent
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import lk.myfinance.app
import lk.myfinance.data.Block
import lk.myfinance.security.secureWindow
import lk.myfinance.ui.AppTheme
import lk.myfinance.ui.Grotesk
import lk.myfinance.ui.PrimaryButton
import lk.myfinance.ui.SecondaryButton
import lk.myfinance.ui.ext

/**
 * Watches which app comes to the front. If it is paused by a broken HARD limit, the pause
 * screen is shown on top. It never reads window content (canRetrieveWindowContent=false).
 */
class BlockerService : AccessibilityService() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private var lastShown = 0L

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        if (event?.eventType != AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED) return
        val pkg = event.packageName?.toString() ?: return
        if (pkg == packageName) return
        val now = System.currentTimeMillis()
        val block = app.ledger.settingsState.value.blocks.firstOrNull {
            it.pkg == pkg && it.until > now && (it.overrideUntil == null || it.overrideUntil < now)
        } ?: return
        if (now - lastShown < 1500) return
        lastShown = now
        scope.launch {
            app.ledger.settings.updateBlocks { list ->
                list.map { if (it.pkg == pkg && it.countdownStartedAt == null) it.copy(countdownStartedAt = now) else it }
            }
            startActivity(
                Intent(this@BlockerService, LockActivity::class.java)
                    .putExtra(LockActivity.EXTRA_PKG, block.pkg)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP),
            )
        }
    }

    override fun onInterrupt() = Unit

    override fun onDestroy() {
        scope.cancel()
        super.onDestroy()
    }

    companion object {
        fun isEnabled(context: Context): Boolean {
            val enabled = Settings.Secure.getString(context.contentResolver, Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES) ?: return false
            val me = "${context.packageName}/${BlockerService::class.java.name}"
            val splitter = TextUtils.SimpleStringSplitter(':').apply { setString(enabled) }
            return splitter.any { it.equals(me, ignoreCase = true) || it.endsWith(BlockerService::class.java.name) }
        }
    }
}

class LockActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        secureWindow()
        val pkg = intent.getStringExtra(EXTRA_PKG).orEmpty()
        setContent {
            val settings by app.ledger.settingsState.collectAsStateWithLifecycle()
            AppTheme(settings.theme) {
                val block = settings.blocks.firstOrNull { it.pkg == pkg }
                if (block == null) {
                    LaunchedEffect(Unit) { finish() }
                } else {
                    LockScreen(
                        block = block,
                        appLabel = appLabel(pkg),
                        countdownMin = settings.overrideCountdownMin,
                        partnerPhone = settings.partnerPhone,
                        onClose = ::goHome,
                        onOverride = { reason ->
                            app.appScope.launch {
                                app.ledger.logOverride(block, reason)
                                app.ledger.settings.updateBlocks { list ->
                                    list.map { if (it.pkg == pkg) it.copy(overrideUntil = System.currentTimeMillis() + OVERRIDE_MS) else it }
                                }
                            }
                            finish()
                        },
                        onAskPartner = {
                            val msg = "I hit my hard limit \"${block.limitName}\" in MyFinance and want to override it to use ${appLabel(pkg)}. OK?"
                            startActivity(Intent(Intent.ACTION_SENDTO, Uri.parse("smsto:${settings.partnerPhone}")).putExtra("sms_body", msg))
                        },
                    )
                }
            }
        }
    }

    private fun appLabel(pkg: String): String = runCatching {
        packageManager.getApplicationLabel(packageManager.getApplicationInfo(pkg, 0)).toString()
    }.getOrDefault(pkg)

    private fun goHome() {
        startActivity(Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        finish()
    }

    companion object {
        const val EXTRA_PKG = "pkg"
        const val OVERRIDE_MS = 30L * 60 * 1000
    }
}

@Composable
private fun LockScreen(
    block: Block,
    appLabel: String,
    countdownMin: Int,
    partnerPhone: String,
    onClose: () -> Unit,
    onOverride: (String) -> Unit,
    onAskPartner: () -> Unit,
) {
    val ext = MaterialTheme.ext
    BackHandler(onBack = onClose)
    var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(Unit) { while (true) { delay(1000); now = System.currentTimeMillis() } }
    val start = block.countdownStartedAt ?: now
    val total = countdownMin * 60_000L
    val left = (start + total - now).coerceAtLeast(0)
    var reason by remember { mutableStateOf("") }
    val canOverride = left == 0L && reason.trim().length >= 5

    Column(
        Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background).systemBarsPadding().padding(24.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(18.dp),
    ) {
        Spacer(Modifier.height(24.dp))
        Box(
            Modifier.size(72.dp).background(ext.lockedSoft, RoundedCornerShape(24.dp)).border(1.dp, ext.lockedBorder, RoundedCornerShape(24.dp)),
            contentAlignment = Alignment.Center,
        ) { Icon(Icons.Outlined.Lock, contentDescription = null, tint = ext.locked, modifier = Modifier.size(32.dp)) }
        Text("${appLabel.uppercase()} IS PAUSED", color = ext.muted, fontSize = 12.sp, letterSpacing = 1.sp)
        Text(
            "You've broken your hard limit\n\"${block.limitName}\"",
            fontFamily = Grotesk, fontSize = 26.sp, textAlign = TextAlign.Center, lineHeight = 32.sp,
        )
        Text("It lifts when the limit's period resets.", color = ext.muted, textAlign = TextAlign.Center)

        Row(
            Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.surface, RoundedCornerShape(20.dp))
                .border(1.dp, MaterialTheme.colorScheme.outline, RoundedCornerShape(20.dp)).padding(16.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            Box(contentAlignment = Alignment.Center) {
                CircularProgressIndicator(
                    progress = { if (total == 0L) 0f else left.toFloat() / total },
                    modifier = Modifier.size(60.dp), color = ext.locked, trackColor = ext.track, strokeWidth = 6.dp,
                )
                Text("%d:%02d".format(left / 60_000, (left / 1000) % 60), fontFamily = Grotesk, fontSize = 14.sp)
            }
            Column {
                Text("Cooling-off", fontSize = 15.sp)
                Text("You can override when the timer ends, if you still want to.", color = ext.muted, fontSize = 13.sp)
            }
        }
        OutlinedTextField(
            value = reason, onValueChange = { reason = it }, modifier = Modifier.fillMaxWidth(),
            label = { Text("Why do you need this? (required)") }, minLines = 2,
        )
        Spacer(Modifier.weight(1f))
        PrimaryButton("Close $appLabel", onClose, Modifier.fillMaxWidth(), color = ext.locked)
        if (partnerPhone.isNotBlank()) SecondaryButton("Ask my accountability partner", onAskPartner, Modifier.fillMaxWidth())
        SecondaryButton(
            if (left > 0) "Override available in %d:%02d".format(left / 60_000, (left / 1000) % 60) else "Override for 30 minutes",
            { onOverride(reason.trim()) }, Modifier.fillMaxWidth(), enabled = canOverride,
        )
    }
}
