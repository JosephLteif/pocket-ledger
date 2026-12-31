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
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Switch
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
    onOpenImportBackup: () -> Unit = {},
    pro: ProEntitlementManager? = null,
) {
    val colors = LocalLedgerColors.current

    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(18.dp)) {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("Appearance", color = colors.textPrimary, fontSize = 15.sp, fontWeight = FontWeight.Bold, modifier = Modifier.padding(horizontal = 4.dp))
            LedgerCard {
                SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
                    AppearanceMode.entries.forEachIndexed { index, mode ->
                        SegmentedButton(
                            selected = appearanceMode == mode,
                            onClick = { onSetAppearance(mode) },
                            shape = SegmentedButtonDefaults.itemShape(index, AppearanceMode.entries.size),
                            colors = SegmentedButtonDefaults.colors(
                                activeContainerColor = colors.surfaceElevated,
                                activeContentColor = colors.textPrimary,
                                activeBorderColor = colors.divider,
                                inactiveContainerColor = colors.surface,
                                inactiveContentColor = colors.textSecondary,
                                inactiveBorderColor = colors.divider,
                            ),
                            label = { Text(mode.label, fontSize = 13.sp, fontWeight = FontWeight.Medium) },
                        )
                    }
                }
                Spacer(Modifier.height(10.dp))
                Text(
                    "Choose whether Pocket Ledger follows your device appearance or stays light or dark.",
                    color = colors.textSecondary,
                    fontSize = 12.sp,
                )
            }
        }

        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("Reminders", color = colors.textPrimary, fontSize = 15.sp, fontWeight = FontWeight.Bold, modifier = Modifier.padding(horizontal = 4.dp))
            ReminderSettings()
        }

        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("App lock", color = colors.textPrimary, fontSize = 15.sp, fontWeight = FontWeight.Bold, modifier = Modifier.padding(horizontal = 4.dp))
            LedgerCard {
                Row(
                    Modifier
                        .fillMaxWidth()
                        .clickable(onClick = onOpenAppLock)
                        .padding(vertical = 6.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text(
                            if (appLockEnabled) "Passcode enabled" else "Set up passcode & biometrics",
                            color = if (appLockEnabled) colors.positive else colors.textPrimary,
                            fontSize = 15.sp,
                            fontWeight = FontWeight.SemiBold,
                        )
                        Text(
                            if (appLockEnabled) "Tap to change or remove your passcode."
                            else "Protect this ledger with a 4–6 digit PIN and biometric unlock.",
                            color = colors.textSecondary,
                            fontSize = 12.sp,
                        )
                    }
                    Text(
                        if (appLockEnabled) "Manage" else "Set up",
                        color = colors.accent,
                        fontSize = 13.sp,
                        fontWeight = FontWeight.SemiBold,
                    )
                }
                Spacer(Modifier.height(8.dp))
                HorizontalDivider(color = colors.divider)
                Spacer(Modifier.height(8.dp))
                Text(
                    "After five incorrect attempts, you'll need to wait before trying again.",
                    color = colors.textSecondary,
                    fontSize = 12.sp,
                )
            }
        }

        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("Privacy", color = colors.textPrimary, fontSize = 15.sp, fontWeight = FontWeight.Bold, modifier = Modifier.padding(horizontal = 4.dp))
            LedgerCard {
                Text("Privacy Policy", color = colors.textPrimary, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
                Spacer(Modifier.height(6.dp))
                Text(
                    "Pocket Ledger stores your financial records locally on this device in an offline SQLite database. No analytics, tracking, or cloud sync is used. Optional automatic metal price updates only request public spot quotes from api.gold-api.com without sending any personal or ledger data.",
                    color = colors.textSecondary,
                    fontSize = 12.sp,
                )
            }
        }

        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("Data", color = colors.textPrimary, fontSize = 15.sp, fontWeight = FontWeight.Bold, modifier = Modifier.padding(horizontal = 4.dp))
            LedgerCard {
                Row(
                    Modifier.fillMaxWidth().clickable(onClick = onOpenImportBackup).padding(vertical = 6.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text("Import & Backup", color = colors.textPrimary, fontSize = 15.sp, fontWeight = FontWeight.Medium)
                    Text("Open", color = colors.accent, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                }
            }
        }
    }
}
