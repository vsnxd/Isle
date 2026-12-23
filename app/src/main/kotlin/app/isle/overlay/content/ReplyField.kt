package app.isle.overlay.content

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.input.TextFieldLineLimits
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.unit.dp
import app.isle.R
import app.isle.design.IslandType

/**
 * Starts as a button and becomes a text field on tap.
 *
 * The overlay normally refuses focus so that the app below keeps the keyboard. Only once the person
 * asks to type does the window become focusable, and the field waits for that before asking for the
 * keyboard. Asking any earlier is silently ignored by the system.
 */
@Composable
fun ReplyField(recipient: String, draft: TextFieldState, failed: Boolean, onSend: (String) -> Unit) {
    val environment = LocalIslandEnvironment.current
    var typing by remember { mutableStateOf(false) }
    val hint = stringResource(R.string.reply_hint, recipient)
    val shape = RoundedCornerShape(24.dp)

    DisposableEffect(Unit) { onDispose { environment.onTyping(false) } }

    fun send() {
        val message = draft.text.trim().toString()
        if (message.isEmpty()) return
        environment.onTyping(false)
        onSend(message)
    }

    Row(
        Modifier.fillMaxWidth().padding(horizontal = 16.dp).padding(top = 10.dp),
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (!typing) {
            Box(
                Modifier
                    .weight(1f)
                    .heightIn(min = environment.minTouch)
                    .clip(shape)
                    .background(IslandColors.Tile)
                    .clickable(role = Role.Button) {
                        typing = true
                        environment.onTyping(true)
                    }
                    .padding(horizontal = 18.dp),
                contentAlignment = Alignment.CenterStart,
            ) {
                Text(
                    if (failed) stringResource(R.string.reply_failed) else hint,
                    color = if (failed) IslandColors.Red else IslandColors.Muted,
                    style = IslandType.Body,
                    maxLines = 1,
                )
            }
        } else {
            val focus = remember { FocusRequester() }
            val keyboard = LocalSoftwareKeyboardController.current
            val windowFocused = LocalWindowInfo.current.isWindowFocused
            LaunchedEffect(windowFocused) {
                if (windowFocused) {
                    focus.requestFocus()
                    keyboard?.show()
                }
            }
            BasicTextField(
                state = draft,
                modifier = Modifier
                    .weight(1f)
                    .heightIn(min = environment.minTouch)
                    .clip(shape)
                    .background(IslandColors.Tile)
                    .focusRequester(focus)
                    .semantics { contentDescription = hint },
                textStyle = IslandType.Body.copy(color = IslandColors.Text),
                cursorBrush = SolidColor(IslandColors.Text),
                keyboardOptions = KeyboardOptions(
                    capitalization = KeyboardCapitalization.Sentences,
                    imeAction = ImeAction.Send,
                ),
                onKeyboardAction = { send() },
                lineLimits = TextFieldLineLimits.MultiLine(maxHeightInLines = 4),
                decorator = { field ->
                    Box(Modifier.padding(horizontal = 18.dp, vertical = 14.dp), Alignment.CenterStart) {
                        if (draft.text.isEmpty()) {
                            Text(hint, color = IslandColors.Muted, style = IslandType.Body, maxLines = 1)
                        }
                        field()
                    }
                },
            )
            IslandIconButton(
                R.drawable.ic_send, stringResource(R.string.reply_send), ::send,
                container = IslandColors.Text, tint = Color.Black, enabled = draft.text.isNotBlank(),
            )
        }
    }
}

@Composable
internal fun DeliveryNote(text: String, done: Boolean) {
    Row(
        Modifier.fillMaxWidth().heightIn(min = 58.dp).padding(horizontal = 20.dp),
        Arrangement.spacedBy(8.dp),
        Alignment.CenterVertically,
    ) {
        if (done) {
            Icon(painterResource(R.drawable.ic_check_circle), null, Modifier.size(20.dp), IslandColors.Green)
        }
        Text(text, color = if (done) IslandColors.Green else IslandColors.Muted, style = IslandType.Body)
    }
}

/** For labels that repeat what the control above them already announces. */
internal fun Modifier.clearTextSemantics(): Modifier = clearAndSetSemantics { }
