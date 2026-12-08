package com.simoneluconi.betterauto

import android.Manifest
import android.content.pm.PackageManager
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.simoneluconi.betterauto.settings.AppLocales
import com.simoneluconi.betterauto.settings.LauncherSettings
import com.simoneluconi.betterauto.ui.CarLabel
import com.simoneluconi.betterauto.ui.smarthome.PhoneTextField
import com.simoneluconi.betterauto.ui.theme.LocalCarColors

/**
 * Phone-only (typing, a system dialog): the text the "I'm driving" auto-reply sends (empty: the standard one in the
 * voice language), and the permission to send SMS, which "send my ETA to…" needs for a contact with no chat open.
 */
@Composable
internal fun AutoReplySettings() {
    val context = LocalContext.current
    val colors = LocalCarColors.current
    val settings = remember { LauncherSettings.get(context) }
    val text by settings.autoReplyText.collectAsStateWithLifecycle()
    var typed by rememberSaveable { mutableStateOf(text) }
    var saved by remember { mutableStateOf(false) }
    var asked by remember { mutableIntStateOf(0) }
    val ask = rememberPermissionRequest { asked++ }
    val standard = remember { AppLocales.voiceContext(context).getString(R.string.auto_reply_default) }
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        CarLabel(stringResource(R.string.auto_reply_text_label), 15.sp, colors.text2, weight = FontWeight.Bold)
        PhoneTextField(typed, { typed = it; saved = false }, standard, keyboard = KeyboardType.Text)
        if (saved) CarLabel(stringResource(R.string.auto_reply_text_saved), 14.sp, colors.text2)
    }
    PillButton(stringResource(R.string.auto_reply_text_save), primary = true) {
        settings.setAutoReplyText(typed)
        saved = true
        // Never the text itself
        EventLog.log("Messages: auto-reply text ${if (typed.isBlank()) "back to the standard one" else "set"}")
    }
    // Read again after the system's answer
    val smsAllowed = remember(asked) { context.checkSelfPermission(Manifest.permission.SEND_SMS) == PackageManager.PERMISSION_GRANTED }
    CarLabel(stringResource(if (smsAllowed) R.string.auto_reply_sms_allowed else R.string.auto_reply_sms_text), 14.sp, colors.text2)
    if (smsAllowed) {
        PillButton(stringResource(R.string.step_change_in_settings), primary = false) { openAppSettings(context) }
    } else {
        PillButton(stringResource(R.string.action_allow), primary = false) { ask(arrayOf(Manifest.permission.SEND_SMS)) }
    }
}

/** "Standard text" or "Your text", never the text (the settings home may be seen by others). */
@Composable
internal fun autoReplySummary(): String {
    val context = LocalContext.current
    val text by remember { LauncherSettings.get(context) }.autoReplyText.collectAsStateWithLifecycle()
    return stringResource(if (text.isBlank()) R.string.auto_reply_text_standard else R.string.auto_reply_text_custom)
}
