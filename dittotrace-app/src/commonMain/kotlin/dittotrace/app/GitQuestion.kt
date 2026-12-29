package dittotrace.app

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import com.isycat.compose.ditto.AnswerRow
import com.isycat.compose.ditto.DialogFrame
import com.isycat.compose.ditto.DialogWidth
import com.isycat.compose.ditto.Ditto
import com.isycat.compose.ditto.Text
import com.isycat.compose.ditto.pressable
import toolkit.ui.OverWindow

/** Asks once whether new designs are project directories or single files. Without an answer it asks again the next time. */
@Composable
internal fun GitQuestion(wish: SaveWish) {
    if (wish.answer != null || wish.isPutAway) return
    var isExplained by remember { mutableStateOf(false) }
    OverWindow {
        if (isExplained) {
            WhatGitIs { isExplained = false }
        } else {
            GitEnjoyer({ isExplained = true }, { wish.isPutAway = true }, wish::choose)
        }
    }
}

/** Escape answers nothing. */
@Composable
private fun GitEnjoyer(onExplain: () -> Unit, onPutAway: () -> Unit, onAnswer: (SaveKind) -> Unit) = DialogFrame(
    "Are you a git enjoyer?",
    onPutAway,
    Modifier.width(DialogWidth.Question),
    onEnter = { onAnswer(SaveKind.PROJECT) },
    foot = {
        AnswerRow(
            "Yes",
            { onAnswer(SaveKind.PROJECT) },
            onCancel = { onAnswer(SaveKind.FILE) },
            cancel = "No",
            gap = 8.dp,
            aside = { Link("What are git and GitHub?", onExplain) },
        )
    },
) {
    Column(Modifier.fillMaxWidth().padding(start = 24.dp, end = 24.dp, top = 2.dp, bottom = 4.dp), Arrangement.spacedBy(8.dp)) {
        Text("Yes saves designs as project directories, No as single files.", color = Ditto.colors.onSurfaceVariant, lines = MANY)
        Text(
            "Don’t worry, this is just a default. You can change it any time, or when you save.",
            color = Ditto.colors.onSurfaceVariant,
            lines = MANY,
        )
    }
}

@Composable
private fun Link(words: String, onPress: () -> Unit) = Text(
    buildAnnotatedString { withStyle(SpanStyle(textDecoration = TextDecoration.Underline)) { append(words) } },
    Modifier.pressable(RoundedCornerShape(4.dp), onClick = onPress).padding(2.dp),
    color = Ditto.colors.primary,
)

@Composable
private fun WhatGitIs(onBack: () -> Unit) = DialogFrame(
    "What are git and GitHub?",
    onBack,
    Modifier.width(EXPLAINED),
    onEnter = onBack,
    foot = { AnswerRow("Back", onBack) },
) {
    Column(Modifier.fillMaxWidth().padding(start = 24.dp, end = 24.dp, top = 12.dp, bottom = 4.dp), Arrangement.spacedBy(18.dp)) {
        for ((title, words) in EXPLANATION) {
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(title, style = Ditto.type.title, color = Ditto.colors.onSurface)
                Text(words, color = Ditto.colors.onSurfaceVariant, lines = MANY)
            }
        }
    }
}

private val EXPLAINED = 520.dp
private const val MANY = 8

private val EXPLANATION = listOf(
    "Git" to "Git remembers every version of your work that you ask it to keep. You can see what changed, go back to an earlier version, " +
        "and join your changes with someone else’s. It’s free and runs on your own computer.",
    "GitHub" to "GitHub is a website that keeps git projects online. You can share a design there, work on it with others, " +
        "and get it back if your computer breaks. Git works without it.",
    "New to both?" to "Pick No. You can change it later in Preferences, or each time you save.",
)
