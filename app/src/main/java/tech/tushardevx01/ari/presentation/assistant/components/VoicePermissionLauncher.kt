package tech.tushardevx01.ari.presentation.assistant.components

import android.Manifest
import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import androidx.compose.ui.platform.LocalContext
import androidx.core.app.ActivityCompat
import androidx.core.content.ContextCompat
import tech.tushardevx01.ari.domain.model.AssistantState

/**
 * Shared explicit-permission voice action launcher reused across Home and Assistant screens.
 * Never requests microphone access automatically on launch; triggers only upon explicit user tap.
 */
@Composable
fun rememberVoiceActionHandler(
    assistantState: AssistantState,
    isMicrophoneActive: Boolean,
    onStartListening: () -> Unit,
    onStopListening: () -> Unit,
    onStopSpeaking: () -> Unit,
    onPermissionDenied: (permanentlyDenied: Boolean) -> Unit,
): () -> Unit {
    val context = LocalContext.current
    val activity = context.findActivity()

    val permissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission(),
    ) { granted ->
        if (granted) {
            onStartListening()
        } else {
            val shouldShowRationale = activity != null &&
                ActivityCompat.shouldShowRequestPermissionRationale(
                    activity,
                    Manifest.permission.RECORD_AUDIO,
                )
            onPermissionDenied(!shouldShowRationale)
        }
    }

    return {
        when {
            isMicrophoneActive -> onStopListening()
            assistantState == AssistantState.SPEAKING -> onStopSpeaking()
            ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.RECORD_AUDIO,
            ) == PackageManager.PERMISSION_GRANTED -> {
                onStartListening()
            }
            else -> {
                permissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
            }
        }
    }
}

fun openAppSettingsScreen(context: Context) {
    val intent = Intent(
        Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
        Uri.fromParts("package", context.packageName, null),
    ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    runCatching { context.startActivity(intent) }
}

private tailrec fun Context.findActivity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.findActivity()
    else -> null
}
