package com.joshlong.mogul.client.ui

import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.joshlong.mogul.client.i18n.t
import com.joshlong.mogul.client.theme.palette
import kotlinx.coroutines.CompletableDeferred

/**
 * yes-or-no questions, for the apps, where nothing can block to wait for an answer the way
 * the browser's confirm() does: [ask] suspends until [ConfirmationDialog] is answered
 */
object Confirmations {

    internal class Pending(val message: String, val answer: CompletableDeferred<Boolean>)

    internal var pending by mutableStateOf<Pending?>(null)
        private set

    suspend fun ask(message: String): Boolean {
        val answer = CompletableDeferred<Boolean>()
        this.pending = Pending(message, answer)
        return try {
            answer.await()
        } finally {
            this.pending = null
        }
    }
}

/** the question [Confirmations.ask] is waiting on, if any, with OK and cancel */
@Composable
fun ConfirmationDialog() {
    val pending = Confirmations.pending ?: return
    MogulDialog(
        onDismissRequest = { pending.answer.complete(false) },
        buttons = {
            MogulButton(t("buttons.cancel"), onClick = { pending.answer.complete(false) })
            MogulButton(t("buttons.ok"), onClick = { pending.answer.complete(true) }, danger = true)
        },
    ) {
        Text(pending.message, color = palette.ink)
    }
}
