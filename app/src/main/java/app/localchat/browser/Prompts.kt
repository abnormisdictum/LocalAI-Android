package app.localchat.browser

import android.content.Context
import android.net.Uri
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import org.mozilla.geckoview.AllowOrDeny
import org.mozilla.geckoview.GeckoResult
import org.mozilla.geckoview.GeckoSession
import org.mozilla.geckoview.GeckoSession.PromptDelegate
import org.mozilla.geckoview.GeckoSession.PromptDelegate.BasePrompt
import org.mozilla.geckoview.GeckoSession.PromptDelegate.PromptResponse

/** One thing a page asks, such as what to choose from a list, until it is answered. */
class PagePrompt(val prompt: BasePrompt, private val answer: GeckoResult<PromptResponse>, private val onDone: () -> Unit) {
    /** Answers with what [response] makes; a question that was answered or withdrawn meanwhile stays as it is. */
    fun give(response: () -> PromptResponse) {
        if (!prompt.isComplete) answer.complete(response())
        onDone()
    }

    fun dismiss() = give(prompt::dismiss)

    /** Gives the page the [files] the person picked, as copies; one that can't be read is left out. */
    suspend fun files(context: Context, files: List<Uri>) {
        val copies = files.mapNotNull { runCatching { Handed.copy(context, it) }.getOrNull()?.let(Uri::fromFile) }
        val ask = prompt as PromptDelegate.FilePrompt
        if (copies.isEmpty()) dismiss() else give { if (ask.type == PromptDelegate.FilePrompt.Type.MULTIPLE) ask.confirm(context, copies.toTypedArray()) else ask.confirm(context, copies.first()) }
    }
}

/**
 * What a page asks: its messages, lists to choose from, dates, files and sign-ins. The person answers
 * while they look at the page ([watched]). When nobody does, the page gets a no, and the model is told
 * what it asked ([unanswered]).
 */
class Prompts(private val watched: () -> Boolean) : PromptDelegate {
    var open by mutableStateOf<PagePrompt?>(null)
        private set

    private val missed = mutableListOf<String>()

    /** What pages asked while nobody looked, since this was last called. */
    fun unanswered(): List<String> = missed.toList().also { missed.clear() }

    fun dismiss() = open?.dismiss()

    private fun ask(prompt: BasePrompt, words: String): GeckoResult<PromptResponse> {
        if (!watched()) {
            missed += words
            return GeckoResult.fromValue(prompt.dismiss())
        }
        dismiss() // a page shows one at a time; an older one is no longer waited for
        return GeckoResult<PromptResponse>().also { answer ->
            lateinit var asked: PagePrompt
            asked = PagePrompt(prompt, answer) { if (open === asked) open = null }
            prompt.delegate = object : PromptDelegate.PromptInstanceDelegate {
                override fun onPromptDismiss(prompt: BasePrompt) = asked.dismiss() // the page went on without an answer
            }
            open = asked
        }
    }

    override fun onAlertPrompt(session: GeckoSession, prompt: PromptDelegate.AlertPrompt) = ask(prompt, "The page showed the message “${prompt.message}”.")

    override fun onButtonPrompt(session: GeckoSession, prompt: PromptDelegate.ButtonPrompt) =
        ask(prompt, "The page asked “${prompt.message}” and got the answer no. Only the user can say yes, with the browser open.")

    override fun onTextPrompt(session: GeckoSession, prompt: PromptDelegate.TextPrompt) = ask(prompt, "The page asked for text, “${prompt.message}”, and got none. Only the user can give it, with the browser open.")

    override fun onAuthPrompt(session: GeckoSession, prompt: PromptDelegate.AuthPrompt) = ask(prompt, "The page wants a user name and password. Only the user can give them, with the browser open.")

    override fun onChoicePrompt(session: GeckoSession, prompt: PromptDelegate.ChoicePrompt) = ask(prompt, "The page opened a list to choose from. Use browser_type on that field instead.")

    override fun onDateTimePrompt(session: GeckoSession, prompt: PromptDelegate.DateTimePrompt) = ask(prompt, "The page opened a calendar or clock. Use browser_type on that field instead, such as 2026-12-24 or 18:30.")

    override fun onColorPrompt(session: GeckoSession, prompt: PromptDelegate.ColorPrompt) = ask(prompt, "The page opened a colour picker. Use browser_type on that field instead, such as #3d6b5e.")

    override fun onFilePrompt(session: GeckoSession, prompt: PromptDelegate.FilePrompt) = ask(prompt, "The page wants a file. Only the user can choose one, with the browser open.")

    // Leaving a page with things filled in: the person is asked, the model just goes.
    override fun onBeforeUnloadPrompt(session: GeckoSession, prompt: PromptDelegate.BeforeUnloadPrompt): GeckoResult<PromptResponse> =
        if (watched()) ask(prompt, "") else GeckoResult.fromValue(prompt.confirm(AllowOrDeny.ALLOW))

    // Loading a page again that came from a form sends the form again.
    override fun onRepostConfirmPrompt(session: GeckoSession, prompt: PromptDelegate.RepostConfirmPrompt) = ask(prompt, "Going there would send a form again, which only the user may do, with the browser open.")
}
