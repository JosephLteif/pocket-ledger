package com.josephlteif.pocketledger

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsScreen(
    appearanceMode: AppearanceMode,
    appLockEnabled: Boolean,
    onSetAppearance: (AppearanceMode) -> Unit,
    onOpenAppLock: () -> Unit,
) {
    val colors = LocalLedgerColors.current
    val context = LocalContext.current
    val versionName = remember(context) {
        runCatching {
            context.packageManager.getPackageInfo(context.packageName, 0).versionName ?: "1.0"
        }.getOrDefault("1.0")
    }

    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(14.dp)) {
        LedgerCard {
            Text("Appearance", color = colors.textPrimary, fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
            Spacer(Modifier.height(8.dp))
            SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
                AppearanceMode.entries.forEachIndexed { index, mode ->
                    SegmentedButton(
                        selected = appearanceMode == mode,
                        onClick = { onSetAppearance(mode) },
                        shape = SegmentedButtonDefaults.itemShape(index, AppearanceMode.entries.size),
                        colors = SegmentedButtonDefaults.colors(
                            activeContainerColor = colors.accent.copy(alpha = 0.16f),
                            activeContentColor = colors.accent,
                            activeBorderColor = colors.accent,
                        ),
                        label = { Text(mode.label, fontSize = 13.sp, fontWeight = FontWeight.Medium) },
                    )
                }
            }
        }

        LedgerCard {
            Text("Security & privacy", color = colors.textPrimary, fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
            Spacer(Modifier.height(8.dp))
            Row(
                Modifier
                    .fillMaxWidth()
                    .clickable(onClick = onOpenAppLock)
                    .padding(vertical = 6.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(Modifier.weight(1f)) {
                    Text("App lock (PIN & biometrics)", color = colors.textPrimary, fontSize = 14.sp, fontWeight = FontWeight.Medium)
                    Text(
                        if (appLockEnabled) "Balances auto-hide when you leave the app" else "Protect this ledger with a 4–6 digit PIN",
                        color = colors.textSecondary,
                        fontSize = 12.sp,
                    )
                }
                Text(
                    if (appLockEnabled) "Enabled" else "Off",
                    color = colors.accent,
                    fontSize = 13.sp,
                    fontWeight = FontWeight.SemiBold,
                )
            }
        }

        ReminderSettings()

        LedgerCard {
            Text("Privacy policy", color = colors.textPrimary, fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
            Spacer(Modifier.height(6.dp))
            Text(
                "Pocket Ledger stores your financial records locally on this device in an offline SQLite database. No analytics, tracking, or cloud sync is used. Optional automatic metal price updates only request public spot quotes from api.gold-api.com without sending any personal or ledger data.",
                color = colors.textSecondary,
                fontSize = 13.sp,
            )
        }

        LedgerCard {
            Text("About", color = colors.textPrimary, fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
            Spacer(Modifier.height(8.dp))
            Row(Modifier.fillMaxWidth().padding(vertical = 4.dp), horizontalArrangement = Arrangement.SpaceBetween) {
                Text("Version", color = colors.textPrimary, fontSize = 14.sp)
                Text(versionName, color = colors.textSecondary, fontSize = 14.sp)
            }
            HorizontalDivider(color = colors.divider, modifier = Modifier.padding(vertical = 4.dp))
            Row(Modifier.fillMaxWidth().padding(vertical = 4.dp), horizontalArrangement = Arrangement.SpaceBetween) {
                Text("Storage", color = colors.textPrimary, fontSize = 14.sp)
                Text("Local Room v8 (offline)", color = colors.textSecondary, fontSize = 14.sp)
            }
        }
    }
}
