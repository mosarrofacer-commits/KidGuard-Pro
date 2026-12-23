package com.example.services.restriction

import android.content.Intent
import android.net.Uri
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AccessTime
import androidx.compose.material.icons.rounded.BarChart
import androidx.compose.material.icons.rounded.Call
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Home
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.Schedule
import androidx.compose.material.icons.rounded.Shield
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.example.KidGuardApplication
import com.example.MainActivity
import com.example.core.common.TimeFormatting
import com.example.ui.theme.KidGuardProTheme
import com.example.ui.theme.KidGuardThemeExtras
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

/**
 * Transparent, clearly branded KidGuard Pro restriction screen.
 * Never mimics Android system security dialogs or crash screens, and always keeps
 * emergency calling and home navigation accessible.
 */
class RestrictionActivity : ComponentActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        renderFromIntent(intent)
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        renderFromIntent(intent)
    }

    private fun renderFromIntent(intent: Intent?) {
        val pkg = intent?.getStringExtra(EXTRA_PACKAGE_NAME).orEmpty()
        val appName = intent?.getStringExtra(EXTRA_APP_NAME).orEmpty().ifBlank { "Restricted App" }
        val reasonTitle = intent?.getStringExtra(EXTRA_REASON_TITLE).orEmpty().ifBlank { "App Currently Restricted" }
        val reasonDetail = intent?.getStringExtra(EXTRA_REASON_DETAIL).orEmpty()
            .ifBlank { "This app is paused under your family's KidGuard Pro plan." }
        val usageMillis = intent?.getLongExtra(EXTRA_USAGE_MILLIS, 0L) ?: 0L
        val limitMillis = intent?.getLongExtra(EXTRA_LIMIT_MILLIS, 0L) ?: 0L
        val nextAvailable = intent?.getStringExtra(EXTRA_NEXT_AVAILABLE).orEmpty()
            .ifBlank { "Ask your parent for access" }

        setContent {
            KidGuardProTheme {
                RestrictionScreenContent(
                    packageName = pkg,
                    appName = appName,
                    reasonTitle = reasonTitle,
                    reasonDetail = reasonDetail,
                    usageMillis = usageMillis,
                    limitMillis = limitMillis,
                    nextAvailable = nextAvailable,
                    onRequestBonusTime = { minutes, reason ->
                        val app = applicationContext as KidGuardApplication
                        val prefs = app.preferencesStore.preferencesFlow.first()
                        if (prefs.localDeviceId.isBlank() || prefs.enrolledParentUid.isBlank()) {
                            Result.failure(IllegalStateException("Device not linked to a parent account."))
                        } else {
                            app.firestoreRepository.submitTimeRequest(
                                deviceId = prefs.localDeviceId,
                                parentUid = prefs.enrolledParentUid,
                                packageName = pkg,
                                appName = appName,
                                requestedMinutes = minutes,
                                currentUsageMillis = usageMillis,
                                reason = reason,
                            )
                        }
                    },
                    onViewUsage = {
                        startActivity(
                            Intent(this, MainActivity::class.java)
                                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
                        )
                        finish()
                    },
                    onContactParentOrEmergency = {
                        val dialIntent = Intent(Intent.ACTION_DIAL, Uri.parse("tel:"))
                        startActivity(dialIntent)
                    },
                    onGoHome = {
                        val homeIntent = Intent(Intent.ACTION_MAIN).apply {
                            addCategory(Intent.CATEGORY_HOME)
                            flags = Intent.FLAG_ACTIVITY_NEW_TASK
                        }
                        startActivity(homeIntent)
                        finish()
                    },
                )
            }
        }
    }

    companion object {
        const val EXTRA_PACKAGE_NAME = "extra_package_name"
        const val EXTRA_APP_NAME = "extra_app_name"
        const val EXTRA_REASON_TITLE = "extra_reason_title"
        const val EXTRA_REASON_DETAIL = "extra_reason_detail"
        const val EXTRA_USAGE_MILLIS = "extra_usage_millis"
        const val EXTRA_LIMIT_MILLIS = "extra_limit_millis"
        const val EXTRA_NEXT_AVAILABLE = "extra_next_available"
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun RestrictionScreenContent(
    packageName: String,
    appName: String,
    reasonTitle: String,
    reasonDetail: String,
    usageMillis: Long,
    limitMillis: Long,
    nextAvailable: String,
    onRequestBonusTime: suspend (Int, String) -> Result<String>,
    onViewUsage: () -> Unit,
    onContactParentOrEmergency: () -> Unit,
    onGoHome: () -> Unit,
) {
    val statusColors = KidGuardThemeExtras.statusColors
    val scope = rememberCoroutineScope()
    var showRequestForm by remember { mutableStateOf(false) }
    var selectedMinutes by remember { mutableIntStateOf(15) }
    var customReason by remember { mutableStateOf("") }
    var isSubmitting by remember { mutableStateOf(false) }
    var requestSentMessage by remember { mutableStateOf<String?>(null) }
    var requestError by remember { mutableStateOf<String?>(null) }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(
                Brush.verticalGradient(
                    listOf(
                        statusColors.heroGradientStart,
                        MaterialTheme.colorScheme.background,
                        MaterialTheme.colorScheme.background
                    )
                )
            )
            .safeDrawingPadding()
            .padding(horizontal = 20.dp, vertical = 24.dp),
        contentAlignment = Alignment.Center
    ) {
        Column(
            modifier = Modifier
                .widthIn(max = 520.dp)
                .fillMaxWidth()
                .verticalScroll(rememberScrollState()),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            // Transparent KidGuard Pro Branding Badge
            Surface(
                shape = RoundedCornerShape(50),
                color = MaterialTheme.colorScheme.surface.copy(alpha = 0.16f)
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Shield,
                        contentDescription = "KidGuard Pro Parental Control",
                        tint = MaterialTheme.colorScheme.onPrimary,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(Modifier.width(8.dp))
                    Text(
                        text = "KIDGUARD PRO • PARENTAL CONTROL",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onPrimary,
                        fontWeight = FontWeight.Bold
                    )
                }
            }

            Spacer(Modifier.height(24.dp))

            Card(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(24.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                elevation = CardDefaults.cardElevation(defaultElevation = 4.dp)
            ) {
                Column(
                    modifier = Modifier.padding(24.dp),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Box(
                        modifier = Modifier
                            .size(64.dp)
                            .clip(CircleShape)
                            .background(statusColors.restrictedContainer),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Lock,
                            contentDescription = "Restricted App",
                            tint = statusColors.restricted,
                            modifier = Modifier.size(30.dp)
                        )
                    }

                    Spacer(Modifier.height(16.dp))

                    Text(
                        text = appName,
                        style = MaterialTheme.typography.headlineMedium,
                        color = MaterialTheme.colorScheme.onSurface,
                        textAlign = TextAlign.Center
                    )
                    Spacer(Modifier.height(6.dp))
                    Text(
                        text = reasonTitle,
                        style = MaterialTheme.typography.titleMedium,
                        color = statusColors.restricted,
                        textAlign = TextAlign.Center
                    )
                    Spacer(Modifier.height(8.dp))
                    Text(
                        text = reasonDetail,
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        textAlign = TextAlign.Center
                    )

                    Spacer(Modifier.height(20.dp))

                    // Usage & Next Available Summary
                    Surface(
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(16.dp),
                        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f)
                    ) {
                        Column(
                            modifier = Modifier.padding(16.dp),
                            verticalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            if (usageMillis > 0L || limitMillis > 0L) {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Icon(
                                        Icons.Rounded.AccessTime,
                                        contentDescription = "Today's usage",
                                        tint = MaterialTheme.colorScheme.primary,
                                        modifier = Modifier.size(18.dp)
                                    )
                                    Spacer(Modifier.width(10.dp))
                                    val limitStr = if (limitMillis > 0L) " / ${TimeFormatting.formatDurationMillis(limitMillis)}" else ""
                                    Text(
                                        text = "Today's usage: ${TimeFormatting.formatDurationMillis(usageMillis)}$limitStr",
                                        style = MaterialTheme.typography.bodyMedium,
                                        fontWeight = FontWeight.Medium
                                    )
                                }
                            }
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Icon(
                                    Icons.Rounded.Schedule,
                                    contentDescription = "Next available time",
                                    tint = MaterialTheme.colorScheme.secondary,
                                    modifier = Modifier.size(18.dp)
                                )
                                Spacer(Modifier.width(10.dp))
                                Text(
                                    text = nextAvailable,
                                    style = MaterialTheme.typography.bodyMedium,
                                    fontWeight = FontWeight.Medium
                                )
                            }
                        }
                    }

                    Spacer(Modifier.height(20.dp))

                    if (requestSentMessage != null) {
                        Surface(
                            modifier = Modifier.fillMaxWidth(),
                            shape = RoundedCornerShape(14.dp),
                            color = statusColors.successContainer
                        ) {
                            Row(
                                modifier = Modifier.padding(14.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Icon(Icons.Rounded.CheckCircle, contentDescription = null, tint = statusColors.success)
                                Spacer(Modifier.width(10.dp))
                                Text(
                                    text = requestSentMessage!!,
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = statusColors.success
                                )
                            }
                        }
                        Spacer(Modifier.height(16.dp))
                    } else if (showRequestForm) {
                        Text(
                            text = "How much extra time do you need?",
                            style = MaterialTheme.typography.titleSmall,
                            modifier = Modifier.fillMaxWidth()
                        )
                        Spacer(Modifier.height(8.dp))
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            listOf(5, 10, 15, 30, 60).forEach { mins ->
                                FilterChip(
                                    selected = selectedMinutes == mins,
                                    onClick = { selectedMinutes = mins },
                                    label = { Text("+${mins}m") }
                                )
                            }
                        }
                        Spacer(Modifier.height(10.dp))
                        OutlinedTextField(
                            value = customReason,
                            onValueChange = { if (it.length <= 200) customReason = it },
                            label = { Text("Reason for parent (optional)") },
                            placeholder = { Text("e.g. Finishing homework video") },
                            modifier = Modifier.fillMaxWidth().testTag("restriction_reason_input"),
                            singleLine = true
                        )
                        if (requestError != null) {
                            Spacer(Modifier.height(6.dp))
                            Text(
                                text = requestError!!,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.error
                            )
                        }
                        Spacer(Modifier.height(12.dp))
                        Button(
                            onClick = {
                                isSubmitting = true
                                requestError = null
                                scope.launch {
                                    val res = onRequestBonusTime(selectedMinutes, customReason)
                                    isSubmitting = false
                                    if (res.isSuccess) {
                                        requestSentMessage = "Request for +${selectedMinutes}m sent to your parent!"
                                        showRequestForm = false
                                    } else {
                                        requestError = res.exceptionOrNull()?.localizedMessage ?: "Unable to send request."
                                    }
                                }
                            },
                            enabled = !isSubmitting,
                            modifier = Modifier.fillMaxWidth().height(50.dp).testTag("send_time_request_button")
                        ) {
                            if (isSubmitting) {
                                CircularProgressIndicator(modifier = Modifier.size(20.dp), strokeWidth = 2.dp, color = MaterialTheme.colorScheme.onPrimary)
                            } else {
                                Text("Send Request (+${selectedMinutes}m)")
                            }
                        }
                        Spacer(Modifier.height(10.dp))
                    } else {
                        Button(
                            onClick = { showRequestForm = true },
                            modifier = Modifier.fillMaxWidth().height(52.dp).testTag("request_more_time_button")
                        ) {
                            Icon(Icons.Rounded.AccessTime, contentDescription = null)
                            Spacer(Modifier.width(8.dp))
                            Text("Request More Time")
                        }
                        Spacer(Modifier.height(10.dp))
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        OutlinedButton(
                            onClick = onViewUsage,
                            modifier = Modifier.weight(1f).height(48.dp).testTag("restriction_view_usage_button")
                        ) {
                            Icon(Icons.Rounded.BarChart, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("My Usage")
                        }
                        OutlinedButton(
                            onClick = onContactParentOrEmergency,
                            modifier = Modifier.weight(1f).height(48.dp).testTag("restriction_contact_parent_button"),
                            colors = ButtonDefaults.outlinedButtonColors(contentColor = statusColors.success)
                        ) {
                            Icon(Icons.Rounded.Call, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("Call / SOS")
                        }
                    }

                    Spacer(Modifier.height(8.dp))
                    TextButton(
                        onClick = onGoHome,
                        modifier = Modifier.testTag("restriction_go_home_button")
                    ) {
                        Icon(Icons.Rounded.Home, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("Return to Home Screen")
                    }
                }
            }
        }
    }
}
