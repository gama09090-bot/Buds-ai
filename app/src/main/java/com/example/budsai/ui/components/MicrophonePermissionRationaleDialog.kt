package com.example.budsai.ui.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material.icons.rounded.NotificationsActive
import androidx.compose.material.icons.rounded.VerifiedUser
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.budsai.core.permissions.MicrophonePermissionAction
import com.example.ui.theme.AmberNotice
import com.example.ui.theme.EmeraldPulse

/**
 * Transparent pre-permission rationale shown BEFORE launching Android's runtime RECORD_AUDIO
 * prompt and BEFORE promoting the Android 14+ microphone Foreground Service.
 */
@Composable
fun MicrophonePermissionRationaleDialog(
    action: MicrophonePermissionAction,
    permanentlyDenied: Boolean,
    onConfirmAllow: () -> Unit,
    onOpenAppSettings: () -> Unit,
    onDismiss: () -> Unit
) {
    val cs = MaterialTheme.colorScheme
    val introText = when {
        permanentlyDenied -> stringResource(R.string.mic_rationale_permanently_denied)
        action == MicrophonePermissionAction.ENABLE_HEY_GAMMA_WAKE_WORD ->
            stringResource(R.string.mic_rationale_intro_wake)
        else -> stringResource(R.string.mic_rationale_intro_voice)
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        modifier = Modifier.testTag("mic_permission_rationale_dialog"),
        icon = {
            Icon(
                imageVector = Icons.Rounded.Mic,
                contentDescription = stringResource(R.string.mic_rationale_title),
                tint = if (permanentlyDenied) AmberNotice else cs.primary,
                modifier = Modifier.size(30.dp)
            )
        },
        title = {
            Text(
                text = stringResource(R.string.mic_rationale_title),
                style = MaterialTheme.typography.titleLarge
            )
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(
                    text = introText,
                    style = MaterialTheme.typography.bodyMedium,
                    color = cs.onSurface
                )
                Spacer(modifier = Modifier.height(2.dp))
                RationalePoint(
                    icon = Icons.Rounded.Lock,
                    tint = EmeraldPulse,
                    text = stringResource(R.string.mic_rationale_bullet_local)
                )
                RationalePoint(
                    icon = Icons.Rounded.NotificationsActive,
                    tint = cs.primary,
                    text = stringResource(R.string.mic_rationale_bullet_fgs)
                )
                RationalePoint(
                    icon = Icons.Rounded.VerifiedUser,
                    tint = cs.secondary,
                    text = stringResource(R.string.mic_rationale_bullet_control)
                )
            }
        },
        confirmButton = {
            if (permanentlyDenied) {
                Button(
                    onClick = onOpenAppSettings,
                    modifier = Modifier.testTag("mic_rationale_settings_button")
                ) {
                    Text(stringResource(R.string.mic_rationale_settings_button))
                }
            } else {
                Button(
                    onClick = onConfirmAllow,
                    modifier = Modifier.testTag("mic_rationale_allow_button")
                ) {
                    Text(stringResource(R.string.mic_rationale_allow_button))
                }
            }
        },
        dismissButton = {
            TextButton(
                onClick = onDismiss,
                modifier = Modifier.testTag("mic_rationale_cancel_button")
            ) {
                Text(stringResource(R.string.mic_rationale_not_now_button))
            }
        }
    )
}

@Composable
private fun RationalePoint(
    icon: ImageVector,
    tint: androidx.compose.ui.graphics.Color,
    text: String
) {
    Row(verticalAlignment = Alignment.Top) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = tint,
            modifier = Modifier.size(18.dp)
        )
        Spacer(modifier = Modifier.width(8.dp))
        Text(
            text = text,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}
