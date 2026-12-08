package com.simoneluconi.betterauto.voice.cloud

import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.simoneluconi.betterauto.PhoneLine
import com.simoneluconi.betterauto.PillButton
import com.simoneluconi.betterauto.R
import com.simoneluconi.betterauto.ui.CarLabel
import com.simoneluconi.betterauto.ui.smarthome.PhoneTextField
import com.simoneluconi.betterauto.ui.theme.LocalCarColors
import com.simoneluconi.betterauto.ui.vehicle.WarningAmber
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** How the last "Test" went. */
private sealed interface KeyCheck {
    data object Testing : KeyCheck
    data object Valid : KeyCheck
    data class Invalid(val message: String) : KeyCheck
    /** Typed text that can't be a key: nothing sent. */
    data object Malformed : KeyCheck
    data object NoKey : KeyCheck
}

/**
 * Phone-only (typing): the online assistant's Gemini and Anthropic keys, one card part each. A key typed is never
 * shown back once saved (only which key is in use), and the typed text lives in memory only (no saved state).
 */
@Composable
internal fun AiKeysPhoneSettings() {
    KeyPart(
        AiProvider.GEMINI, R.string.ai_key_gemini, R.string.ai_key_get_gemini, GEMINI_KEYS_PAGE,
        note = R.string.ai_key_gemini_free,
    )
    PhoneLine()
    KeyPart(AiProvider.ANTHROPIC, R.string.ai_key_anthropic, R.string.ai_key_get_anthropic, ANTHROPIC_KEYS_PAGE)
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun KeyPart(provider: AiProvider, title: Int, getKey: Int, page: String, note: Int? = null) {
    val context = LocalContext.current
    val colors = LocalCarColors.current
    val scope = rememberCoroutineScope()
    // Plain remember on purpose: a saved instance state would keep the key in a bundle
    var typed by remember { mutableStateOf("") }
    var shown by remember { mutableStateOf(false) }
    var source by remember { mutableStateOf(AiKeys.resolved(context, provider).source) }
    var check by remember { mutableStateOf<KeyCheck?>(null) }
    var pasteEmpty by remember { mutableStateOf(false) }
    // The key in use (not typed) looked like a login token when tested
    var testedLoginToken by remember { mutableStateOf(false) }
    val warning = typed.takeIf { it.isNotBlank() }?.let { AiKeys.formatWarning(provider, it) }

    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        CarLabel(stringResource(title), 15.sp, colors.text, weight = FontWeight.Bold)
        CarLabel(
            stringResource(
                when (source) {
                    AiKeys.Source.SAVED -> R.string.ai_key_status_saved
                    AiKeys.Source.BUILD -> R.string.ai_key_status_build
                    AiKeys.Source.NONE -> R.string.ai_key_status_none
                },
            ),
            14.sp, if (source == AiKeys.Source.NONE) colors.text2 else colors.accent, weight = FontWeight.Bold, maxLines = 2,
        )
        PhoneTextField(
            typed, { typed = it; check = null; pasteEmpty = false; testedLoginToken = false },
            stringResource(if (source == AiKeys.Source.SAVED) R.string.ai_key_hint_saved else R.string.ai_key_hint),
            secret = !shown, keyboard = KeyboardType.Password,
        )
        when (warning) {
            AiKeys.Warning.LOGIN_TOKEN -> CarLabel(stringResource(R.string.ai_key_login_token), 14.sp, WarningAmber, maxLines = 4)
            AiKeys.Warning.MALFORMED -> CarLabel(stringResource(R.string.ai_key_malformed), 14.sp, WarningAmber, maxLines = 3)
            null -> if (testedLoginToken) CarLabel(stringResource(R.string.ai_key_login_token), 14.sp, WarningAmber, maxLines = 4)
        }
        if (pasteEmpty) CarLabel(stringResource(R.string.ai_key_paste_empty), 14.sp, colors.text2)
        when (val c = check) {
            KeyCheck.Testing -> CarLabel(stringResource(R.string.ai_key_testing), 14.sp, colors.text2)
            KeyCheck.Valid -> CarLabel(stringResource(R.string.ai_key_valid), 14.sp, colors.accent, weight = FontWeight.Bold)
            is KeyCheck.Invalid -> CarLabel(
                if (c.message.isBlank()) stringResource(R.string.ai_key_invalid_plain) else stringResource(R.string.ai_key_invalid, c.message),
                14.sp, WarningAmber, weight = FontWeight.Bold, maxLines = 4,
            )
            // Said once: the line above already says it for what is typed
            KeyCheck.Malformed -> if (warning != AiKeys.Warning.MALFORMED) CarLabel(stringResource(R.string.ai_key_malformed), 14.sp, WarningAmber, maxLines = 3)
            KeyCheck.NoKey -> CarLabel(stringResource(R.string.ai_key_nothing_to_test), 14.sp, colors.text2)
            null -> Unit
        }
    }
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        PillButton(stringResource(if (shown) R.string.ai_key_hide else R.string.ai_key_show), primary = false) { shown = !shown }
        PillButton(stringResource(R.string.ai_key_paste), primary = false) {
            val text = clipboardText(context)
            pasteEmpty = text.isNullOrBlank()
            if (!pasteEmpty) {
                typed = text.orEmpty().trim()
                check = null
            }
        }
        if (typed.isNotBlank()) {
            PillButton(stringResource(R.string.ai_key_save), primary = true) {
                if (AiKeys.save(context, provider, typed)) {
                    typed = ""
                    shown = false
                    check = null
                    source = AiKeys.resolved(context, provider).source
                } else {
                    check = KeyCheck.Malformed
                }
            }
        }
        if (source == AiKeys.Source.SAVED) {
            PillButton(stringResource(R.string.ai_key_clear), primary = false) {
                AiKeys.clear(context, provider)
                check = null
                source = AiKeys.resolved(context, provider).source
            }
        }
        PillButton(stringResource(R.string.ai_key_test), primary = false) {
            if (check == KeyCheck.Testing) return@PillButton
            // What is typed, else the key in use
            val key = typed.trim().ifBlank { AiKeys.resolved(context, provider).key }
            testedLoginToken = typed.isBlank() && AiKeys.formatWarning(provider, key) == AiKeys.Warning.LOGIN_TOKEN
            check = when {
                key.isBlank() -> KeyCheck.NoKey
                AiKeys.formatWarning(provider, key) == AiKeys.Warning.MALFORMED -> KeyCheck.Malformed
                else -> KeyCheck.Testing
            }
            if (check != KeyCheck.Testing) return@PillButton
            scope.launch {
                val result = withContext(Dispatchers.IO) { AiKeys.test(provider, key) }
                check = if (result.valid) KeyCheck.Valid else KeyCheck.Invalid(result.message)
            }
        }
    }
    note?.let { CarLabel(stringResource(it), 14.sp, colors.text2, maxLines = 4) }
    PillButton(stringResource(getKey), primary = false) {
        runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(page)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
    }
}

private fun clipboardText(context: Context): String? = runCatching {
    val clip = context.getSystemService(ClipboardManager::class.java)?.primaryClip ?: return null
    if (clip.itemCount == 0) null else clip.getItemAt(0).coerceToText(context)?.toString()
}.getOrNull()

private const val GEMINI_KEYS_PAGE = "https://aistudio.google.com/apikey"
private const val ANTHROPIC_KEYS_PAGE = "https://console.anthropic.com/settings/keys"
