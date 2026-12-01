package com.krakenv4.lighting.ui

import android.content.Context
import android.content.Intent
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.krakenv4.lighting.R

/**
 * Settings screen: auto-connect and device details.
 *
 * The settings reset and the lab are gone from the UI: the headset state is the
 * source of truth, while experimental frames stay at the transport level.
 */
@Composable
fun SettingsScreen(
    state: UiState,
    onBack: () -> Unit,
    onAutoConnectChange: (Boolean) -> Unit
) {
    val palette = LocalPalette.current

    ScreenScaffold {
        ScreenHeader(
            title = stringResource(R.string.settings_title),
            subtitle = null,
            backLabel = stringResource(R.string.cd_back),
            onBack = onBack
        )

        GlassCard {
            SectionLabel(stringResource(R.string.section_connection))
            SwitchRow(
                title = stringResource(R.string.auto_connect_title),
                checked = state.autoConnect,
                onCheckedChange = onAutoConnectChange
            )
            ValueRow(
                stringResource(R.string.device_model),
                state.model ?: stringResource(R.string.value_none)
            )
            ValueRow(
                stringResource(R.string.device_firmware),
                state.firmware ?: stringResource(R.string.value_none)
            )
            ValueRow(
                stringResource(R.string.battery_title),
                state.batteryPercent?.let {
                    stringResource(R.string.battery_percent, it)
                } ?: stringResource(R.string.value_none)
            )
        }

        GlassCard {
            SectionLabel(stringResource(R.string.section_about))
            ValueRow(stringResource(R.string.about_version), rememberAppVersion())
            RepoRow()
        }
    }
}

/** Link to the project page: protocol notes, sources and releases live there. */
private const val REPO_URL = "https://github.com/intech/razer-race-protocol"

@Composable
private fun RepoRow() {
    val context = LocalContext.current
    Row(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .clickable { openUrl(context, REPO_URL) }
            .padding(vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Text(
            stringResource(R.string.about_source_code),
            color = LocalPalette.current.textSecondary,
            fontSize = 14.sp
        )
        Text(
            stringResource(R.string.about_source_code_value),
            color = LocalPalette.current.accent,
            fontSize = 14.sp,
            fontWeight = FontWeight.Bold
        )
    }
}

private fun openUrl(context: Context, url: String) {
    runCatching {
        context.startActivity(
            Intent(Intent.ACTION_VIEW, android.net.Uri.parse(url))
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        )
    }
}

@Composable
private fun rememberAppVersion(): String {
    val context = LocalContext.current
    return remember(context) { readVersionName(context) }
}

@Suppress("DEPRECATION")
private fun readVersionName(context: Context): String =
    runCatching {
        context.packageManager.getPackageInfo(context.packageName, 0).versionName
    }.getOrNull() ?: "—"
