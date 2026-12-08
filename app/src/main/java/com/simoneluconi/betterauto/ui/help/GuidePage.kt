package com.simoneluconi.betterauto.ui.help

import com.simoneluconi.betterauto.ui.theme.glassKey
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.os.Build
import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextDirection
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.core.content.edit
import com.simoneluconi.betterauto.PhoneCard
import com.simoneluconi.betterauto.PhonePage
import com.simoneluconi.betterauto.PhoneSettingsSections
import com.simoneluconi.betterauto.PillButton
import com.simoneluconi.betterauto.R
import com.simoneluconi.betterauto.help.Guide
import com.simoneluconi.betterauto.help.GuideCard
import com.simoneluconi.betterauto.help.GuideGroup
import com.simoneluconi.betterauto.help.Heard
import com.simoneluconi.betterauto.help.Phrase
import com.simoneluconi.betterauto.help.Where
import com.simoneluconi.betterauto.settings.SettingsCatalog
import com.simoneluconi.betterauto.ui.CarIcon
import com.simoneluconi.betterauto.ui.CarIcons
import com.simoneluconi.betterauto.ui.CarLabel
import com.simoneluconi.betterauto.ui.smarthome.PhoneTextField
import com.simoneluconi.betterauto.ui.theme.LocalCarColors
import com.simoneluconi.betterauto.ui.theme.glass
import com.simoneluconi.betterauto.ui.verticalScrollWithBar

/** The guide's entry, first on the phone app's home page. */
@Composable
internal fun GuideEntryCard(onClick: () -> Unit) {
    val colors = LocalCarColors.current
    Row(
        Modifier
            .fillMaxWidth()
            .glass(RoundedCornerShape(24.dp))
            .clip(RoundedCornerShape(24.dp))
            .clickable(onClick = onClick)
            .padding(18.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        Box(Modifier.size(44.dp).glassKey(CircleShape), contentAlignment = Alignment.Center) {
            CarIcon(CarIcons.Help, colors.accent, Modifier.size(22.dp))
        }
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            CarLabel(stringResource(R.string.guide_card_title), 18.sp, colors.text, weight = FontWeight.Bold)
            CarLabel(stringResource(R.string.guide_card_text), 15.sp, colors.text2, maxLines = 2)
        }
        CarIcon(CarIcons.Chevron, colors.text2, Modifier.size(22.dp))
    }
}

/**
 * The guide on the phone: every feature as a card (what it does, where it is turned on, what to say), grouped,
 * with a search over all of it. Each phrase is a chip that copies it.
 */
@Composable
internal fun GuidePage(onBack: () -> Unit) {
    val context = LocalContext.current
    val colors = LocalCarColors.current
    var query by rememberSaveable { mutableStateOf("") }
    val configuration = LocalConfiguration.current
    // Resolved once per language: the search looks in the texts as shown
    val texts = remember(configuration) { Guide.cards.associateWith { cardText(context, it) } }
    val found = remember(query, texts) { Guide.search(query) { texts.getValue(it).all } }
    PhonePage(stringResource(R.string.guide_title), onBack) {
        PhoneTextField(query, { query = it }, stringResource(R.string.guide_search_hint), keyboard = KeyboardType.Text)
        CarLabel(stringResource(R.string.guide_online_note), 14.sp, colors.text2, Modifier.padding(horizontal = 4.dp), maxLines = 4, lineHeight = 19.sp)
        if (found.isEmpty()) {
            CarLabel(stringResource(R.string.guide_no_results, query.trim()), 16.sp, colors.text2, Modifier.padding(4.dp), maxLines = 2)
        }
        for (group in GuideGroup.entries) {
            val cards = found.filter { it.group == group }
            if (cards.isEmpty()) continue
            CarLabel(stringResource(group.title), 21.sp, colors.text, Modifier.padding(start = 4.dp, top = 8.dp), weight = FontWeight.Bold)
            for (card in cards) GuideCardView(card, texts.getValue(card).wheres)
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun GuideCardView(card: GuideCard, wheres: List<String>) {
    val colors = LocalCarColors.current
    PhoneCard {
        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
            CarLabel(stringResource(card.title), 17.sp, colors.text, weight = FontWeight.Bold, maxLines = 2)
            CarLabel(stringResource(card.what), 14.sp, colors.text2, maxLines = 6, lineHeight = 19.sp)
        }
        if (wheres.isNotEmpty()) {
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                CarLabel(stringResource(R.string.guide_where_label), 13.sp, colors.text2, weight = FontWeight.Bold)
                for (w in wheres) CarLabel(w, 14.sp, colors.text, maxLines = 3, lineHeight = 19.sp)
            }
        }
        if (card.phrases.isNotEmpty()) {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                CarLabel(stringResource(R.string.guide_say_label), 13.sp, colors.text2, weight = FontWeight.Bold)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    for (p in card.phrases) PhraseChip(p)
                }
            }
        }
    }
}

/** A phrase to say, with its copy button; Arabic laid out right to left, the button on its left. */
@Composable
private fun PhraseChip(phrase: Phrase) {
    val context = LocalContext.current
    val colors = LocalCarColors.current
    val tag = when (phrase.heard) {
        Heard.ONLINE -> stringResource(R.string.guide_online)
        Heard.PENDING -> stringResource(R.string.guide_soon)
        else -> null
    }
    CompositionLocalProvider(LocalLayoutDirection provides if (phrase.arabic) LayoutDirection.Rtl else LayoutDirection.Ltr) {
        Row(
            Modifier
                .clip(RoundedCornerShape(50))
                .background(colors.surface2)
                .clickable { copy(context, phrase.text) }
                .padding(start = 14.dp, end = 6.dp, top = 6.dp, bottom = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            CarLabel(
                phrase.text, 16.sp, colors.text, weight = FontWeight.Bold, maxLines = 3,
                textDirection = if (phrase.arabic) TextDirection.Rtl else TextDirection.Ltr,
            )
            tag?.let {
                CarLabel(
                    it, 12.sp, if (phrase.heard == Heard.ONLINE) colors.accent else colors.text2,
                    Modifier.clip(RoundedCornerShape(50)).background(colors.surface).padding(horizontal = 8.dp, vertical = 2.dp),
                    weight = FontWeight.Bold,
                )
            }
            Box(Modifier.size(32.dp).clip(CircleShape).background(colors.surface), contentAlignment = Alignment.Center) {
                CarIcon(CarIcons.Copy, colors.text2, Modifier.size(17.dp))
            }
        }
    }
}

/**
 * Once after an install or an update that brought cards the driver has not seen ([Guide.whatsNew]): their titles
 * and lines, "Open the guide" and "Got it". Either one, or a tap outside, marks this revision seen.
 */
@Composable
internal fun WhatsNewSheet(onOpenGuide: () -> Unit) {
    val context = LocalContext.current
    val colors = LocalCarColors.current
    val prefs = remember { context.getSharedPreferences(PREFS, Context.MODE_PRIVATE) }
    var cards by remember { mutableStateOf<List<GuideCard>>(emptyList()) }
    LaunchedEffect(Unit) {
        val seen = if (prefs.contains(KEY_SEEN)) prefs.getInt(KEY_SEEN, 0) else null
        cards = Guide.whatsNew(seen)
    }
    if (cards.isEmpty()) return
    val dismiss = {
        prefs.edit { putInt(KEY_SEEN, Guide.REVISION) }
        cards = emptyList()
    }
    Dialog(onDismissRequest = dismiss) {
        Column(
            Modifier
                .fillMaxWidth()
                .glass(RoundedCornerShape(28.dp))
                .clip(RoundedCornerShape(28.dp))
                .padding(22.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                Box(Modifier.size(44.dp).background(colors.surface2, CircleShape), contentAlignment = Alignment.Center) {
                    CarIcon(CarIcons.Sparkle, colors.accent, Modifier.size(22.dp))
                }
                CarLabel(stringResource(R.string.guide_whats_new_title), 20.sp, colors.text, Modifier.weight(1f), weight = FontWeight.Bold, maxLines = 2)
            }
            CarLabel(stringResource(R.string.guide_whats_new_text), 15.sp, colors.text2, maxLines = 4, lineHeight = 21.sp)
            Column(
                Modifier.fillMaxWidth().heightIn(max = 380.dp).verticalScrollWithBar(),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                for (card in cards) {
                    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        CarLabel(stringResource(card.title), 16.sp, colors.text, weight = FontWeight.Bold, maxLines = 2)
                        CarLabel(stringResource(card.what), 14.sp, colors.text2, maxLines = 4, lineHeight = 19.sp)
                    }
                }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                PillButton(stringResource(R.string.action_understood), primary = false, modifier = Modifier.weight(1f), onClick = dismiss)
                PillButton(stringResource(R.string.guide_whats_new_open), primary = true, modifier = Modifier.weight(1f)) {
                    dismiss()
                    onOpenGuide()
                }
            }
        }
    }
}

/** A card's texts as shown (title, line, where), for the search; [wheres] alone for the card itself. */
private class CardText(val all: String, val wheres: List<String>)

private fun cardText(context: Context, card: GuideCard): CardText {
    val wheres = card.where.mapNotNull { whereText(context, it) }
    return CardText(listOf(context.getString(card.title), context.getString(card.what), wheres.joinToString(" ")).joinToString(" "), wheres)
}

/** "Settings › Voice › Wake phrase", "Phone app › Settings › Map › Offline map", or the place in words. */
private fun whereText(context: Context, where: Where): String? = when (where) {
    is Where.Place -> context.getString(where.text)
    is Where.Setting -> {
        val item = SettingsCatalog.all.firstOrNull { it.key == where.key }
        val section = PhoneSettingsSections.all.firstOrNull { it.key == where.key }
        when {
            item != null -> listOfNotNull(
                context.getString(R.string.guide_path_settings), context.getString(item.category.title),
                context.getString(R.string.settings_more).takeIf { item.more }, context.getString(item.title),
            ).joinToString(" › ")
            section != null -> listOfNotNull(
                context.getString(R.string.guide_path_phone), context.getString(section.category.title),
                context.getString(R.string.settings_more).takeIf { section.more }, context.getString(section.title),
            ).joinToString(" › ")
            else -> null
        }
    }
}

private fun copy(context: Context, text: String) {
    context.getSystemService(ClipboardManager::class.java).setPrimaryClip(ClipData.newPlainText("phrase", text))
    // Android 13+ confirms copies itself
    if (Build.VERSION.SDK_INT < 33) Toast.makeText(context, R.string.copied, Toast.LENGTH_SHORT).show()
}

private const val PREFS = "phone_notices"
private const val KEY_SEEN = "guide_seen_revision"
