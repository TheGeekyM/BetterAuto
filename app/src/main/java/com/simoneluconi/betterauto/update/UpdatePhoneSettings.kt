package com.simoneluconi.betterauto.update

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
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
import com.simoneluconi.betterauto.BuildConfig
import com.simoneluconi.betterauto.PhoneSwitchLine
import com.simoneluconi.betterauto.PillButton
import com.simoneluconi.betterauto.R
import com.simoneluconi.betterauto.ui.CarLabel
import com.simoneluconi.betterauto.ui.smarthome.PhoneTextField
import com.simoneluconi.betterauto.ui.theme.LocalCarColors

/**
 * Phone-only (typing): where updates come from (a GitHub repository, a token for a private one), the daily check,
 * "Check now" and, when there is a newer build, its download and install.
 */
@Composable
internal fun UpdatePhoneSettings() {
    val context = LocalContext.current
    val colors = LocalCarColors.current
    val state by Updater.state.collectAsStateWithLifecycle()
    var repo by rememberSaveable { mutableStateOf(Updater.repo(context)) }
    var repoInvalid by remember { mutableStateOf(false) }
    // The token is never shown back: only whether one is kept
    var token by remember { mutableStateOf("") }
    var hasToken by remember { mutableStateOf(Updater.hasToken(context)) }
    var auto by remember { mutableStateOf(Updater.autoCheck(context)) }
    var tokenInvalid by remember { mutableStateOf(false) }

    CarLabel(stringResource(R.string.update_installed, BuildConfig.VERSION_NAME, BuildConfig.VERSION_CODE), 15.sp, colors.text, weight = FontWeight.Bold)
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        CarLabel(stringResource(R.string.update_repo_label), 15.sp, colors.text2, weight = FontWeight.Bold)
        PhoneTextField(repo, { repo = it; repoInvalid = false }, UpdateRules.DEFAULT_REPO)
        if (repoInvalid) CarLabel(stringResource(R.string.update_repo_invalid), 14.sp, colors.text, maxLines = 2)
        CarLabel(stringResource(R.string.update_token_label), 15.sp, colors.text2, weight = FontWeight.Bold)
        PhoneTextField(token, { token = it; tokenInvalid = false }, stringResource(if (hasToken) R.string.update_token_saved else R.string.update_token_hint), secret = true, keyboard = KeyboardType.Password)
        if (tokenInvalid) CarLabel(stringResource(R.string.update_token_invalid), 14.sp, colors.text, maxLines = 2)
        CarLabel(stringResource(R.string.update_token_note), 14.sp, colors.text2, maxLines = 4)
    }
    if (token.isNotBlank()) {
        PillButton(stringResource(R.string.update_token_save), primary = false) {
            if (Updater.setToken(context, token)) {
                token = ""
                hasToken = true
            } else {
                tokenInvalid = true
            }
        }
    } else if (hasToken) {
        PillButton(stringResource(R.string.update_token_remove), primary = false) {
            Updater.setToken(context, "")
            hasToken = false
        }
    }
    PhoneSwitchLine(stringResource(R.string.update_auto), stringResource(R.string.update_auto_desc), auto) {
        auto = !auto
        Updater.setAutoCheck(context, auto)
    }
    CarLabel(statusText(state), 15.sp, if (state is UpdateState.Failed) colors.text else colors.text2, maxLines = 4)
    when (val s = state) {
        is UpdateState.Available -> PillButton(stringResource(R.string.update_download, s.update.versionName), primary = true) {
            Updater.download(context)
        }
        is UpdateState.Ready -> PillButton(stringResource(R.string.update_install, s.update.versionName), primary = true) {
            Updater.startInstall(context)
        }
        UpdateState.Checking, is UpdateState.Downloading -> Unit
        else -> PillButton(stringResource(R.string.update_check_now), primary = true) {
            val typed = repo.ifBlank { UpdateRules.DEFAULT_REPO }
            if (typed != Updater.repo(context) && !Updater.setRepo(context, typed)) {
                repoInvalid = true
                return@PillButton
            }
            repo = Updater.repo(context)
            Updater.checkNow(context)
        }
    }
    // No dead end: back to the default repository
    if (Updater.repo(context) != UpdateRules.DEFAULT_REPO) {
        PillButton(stringResource(R.string.update_repo_default), primary = false) {
            Updater.setRepo(context, UpdateRules.DEFAULT_REPO)
            repo = UpdateRules.DEFAULT_REPO
        }
    }
}

@Composable
private fun statusText(state: UpdateState): String = when (state) {
    UpdateState.Idle -> stringResource(R.string.update_status_idle)
    UpdateState.Checking -> stringResource(R.string.update_status_checking)
    is UpdateState.UpToDate -> stringResource(R.string.update_status_up_to_date)
    is UpdateState.Available -> stringResource(R.string.update_status_available, state.update.versionName, state.update.versionCode)
    is UpdateState.Downloading -> stringResource(R.string.update_status_downloading, state.percent)
    is UpdateState.Ready -> stringResource(R.string.update_status_ready, state.update.versionName)
    is UpdateState.Failed -> stringResource(
        when (state.problem) {
            UpdateProblem.BAD_REPO -> R.string.update_repo_invalid
            UpdateProblem.NO_RELEASE -> R.string.update_problem_no_release
            UpdateProblem.NO_APK -> R.string.update_problem_no_apk
            UpdateProblem.UNAUTHORIZED -> R.string.update_problem_unauthorized
            UpdateProblem.RATE_LIMITED -> R.string.update_problem_rate_limited
            UpdateProblem.NETWORK -> R.string.update_problem_network
            UpdateProblem.DOWNLOAD -> R.string.update_problem_download
            UpdateProblem.OTHER_APP -> R.string.update_problem_other_app
            UpdateProblem.NOT_NEWER -> R.string.update_problem_not_newer
            UpdateProblem.SIGNATURE -> R.string.update_problem_signature
        },
    )
}

/** For the settings home: what the updater found, else the version installed. */
@Composable
internal fun updateSummary(): String {
    val state by Updater.state.collectAsStateWithLifecycle()
    return when (val s = state) {
        is UpdateState.Available -> stringResource(R.string.update_summary_available, s.update.versionName)
        is UpdateState.Ready -> stringResource(R.string.update_summary_available, s.update.versionName)
        else -> BuildConfig.VERSION_NAME
    }
}
