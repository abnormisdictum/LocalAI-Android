package app.localchat.phone

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.SharedPreferences
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.view.View
import android.widget.RemoteViews
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Bolt
import androidx.core.content.edit
import app.localchat.MainActivity
import app.localchat.R
import app.localchat.automations.Automations
import app.localchat.chat.Chats
import app.localchat.chat.finish
import app.localchat.core.Http
import app.localchat.core.Page
import app.localchat.core.Place
import app.localchat.core.models
import app.localchat.core.text
import app.localchat.core.texts
import app.localchat.core.tr
import app.localchat.create.Craft
import app.localchat.create.Order
import app.localchat.create.making
import app.localchat.inbox.AlertReceiver
import app.localchat.inbox.Mail
import app.localchat.inbox.News
import app.localchat.inbox.answer
import app.localchat.inbox.asks
import app.localchat.inbox.mail
import app.localchat.inbox.news
import app.localchat.settings.AppLock
import app.localchat.settings.Locked
import app.localchat.settings.Settings
import app.localchat.talk.Spoken
import app.localchat.talk.TalkActivity
import app.localchat.ui.AppTheme
import app.localchat.ui.Item
import app.localchat.ui.ListPadding
import app.localchat.ui.Section
import app.localchat.ui.rememberRemote
import java.io.IOException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.filterNot
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeout
import org.json.JSONException

/**
 * The app's home-screen widgets. Android has one drawn when it is placed and every half hour; what the
 * app hears from the server meanwhile shows at once ([refresh]). With the app lock on, they say how
 * much there is, never what.
 */
abstract class Widget : AppWidgetProvider() {
    override fun onUpdate(context: Context, manager: AppWidgetManager, ids: IntArray) {
        val pending = goAsync()
        CoroutineScope(Dispatchers.IO).launch {
            try {
                withTimeout(LONGEST_MS) { ids.forEach { manager.updateAppWidget(it, draw(context, Http(Settings(context).load()), it)) } }
            } catch (_: TimeoutCancellationException) {
                // It stays as it was, and is drawn again later.
            } finally {
                pending.finish()
            }
        }
    }

    /** Widget [id] as it should look now. */
    abstract suspend fun draw(context: Context, http: Http, id: Int): RemoteViews

    /** What [read] gives; null when the server can't be asked now. */
    protected suspend fun <T> now(http: Http, read: suspend () -> T): T? = if (http.config.baseUrl.isBlank()) null else try { read() } catch (_: IOException) { null } catch (_: JSONException) { null }

    companion object {
        /** Android gives a receiver about ten seconds. */
        private const val LONGEST_MS = 9_000L

        /** Has every placed widget drawn again. */
        fun refresh(context: Context) {
            val manager = AppWidgetManager.getInstance(context) ?: return
            listOf(AskWidget::class.java, AutomationWidget::class.java, ServerWidget::class.java).forEach { kind ->
                val ids = manager.getAppWidgetIds(ComponentName(context, kind))
                if (ids.isNotEmpty()) context.sendBroadcast(Intent(context, kind).setAction(AppWidgetManager.ACTION_APPWIDGET_UPDATE).putExtra(AppWidgetManager.EXTRA_APPWIDGET_IDS, ids))
            }
        }

        /** Opens the app, at [page] or [chat] when given. */
        internal fun open(context: Context, page: Page? = null, chat: String? = null, action: String = MainActivity.OPEN): PendingIntent {
            val intent = Intent(context, MainActivity::class.java).setAction(action).setData(Uri.fromParts("widget", page?.write() ?: chat ?: action, null))
            return PendingIntent.getActivity(context, 0, intent.putExtra(MainActivity.PAGE, page?.write()).putExtra(MainActivity.CHAT, chat), PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        }

        internal fun closed(context: Context) = AppLock.of(context).on
    }
}

/** Ways to ask, and the two things that matter most in the inbox: one to approve comes first. */
class AskWidget : Widget() {
    /** A row: [title], [line], and either a button that answers or the word "New". */
    private class Row(val title: String, val line: String, val open: PendingIntent, val approve: PendingIntent? = null)

    override suspend fun draw(context: Context, http: Http, id: Int) = RemoteViews(context.packageName, R.layout.widget_ask).apply {
        setOnClickPendingIntent(R.id.ask, open(context, action = MainActivity.NEW_CHAT))
        setOnClickPendingIntent(R.id.picture, open(context, making(Order(Craft.PICTURE))))
        setOnClickPendingIntent(R.id.talk, PendingIntent.getActivity(context, 0, TalkActivity.intent(context), PendingIntent.FLAG_IMMUTABLE))
        val rows = now(http) { http.mail(limit = 20) }?.let { rows(context, it) }.orEmpty()
        listOf(Triple(R.id.row1, R.id.title1, R.id.line1) to (R.id.approve1 to R.id.new1), Triple(R.id.row2, R.id.title2, R.id.line2) to (R.id.approve2 to R.id.new2)).forEachIndexed { index, (texts, ends) ->
            val row = rows.getOrNull(index)
            setViewVisibility(texts.first, if (row == null) View.GONE else View.VISIBLE)
            if (row != null) {
                setOnClickPendingIntent(texts.first, row.open)
                setTextViewText(texts.second, row.title)
                setTextViewText(texts.third, row.line)
                setViewVisibility(ends.first, if (row.approve == null) View.GONE else View.VISIBLE)
                setViewVisibility(ends.second, if (row.approve == null) View.VISIBLE else View.GONE)
                row.approve?.let { setOnClickPendingIntent(ends.first, it) }
            }
        }
    }

    private fun rows(context: Context, mail: Mail): List<Row> {
        val inbox = open(context, Page(Place.INBOX))
        if (closed(context)) return if (mail.count == 0) emptyList() else listOf(Row(tr("{} new", mail.count), tr("Open the app to see it"), inbox))
        // Before Android 12 a widget's button also works on a locked phone that shows it, so approving is left to the app there.
        val answers = Build.VERSION.SDK_INT >= Build.VERSION_CODES.S
        return mail.asks.map { ask -> Row(ask.title, tr("Waits for your approval"), inbox, ask.yes?.takeIf { answers && !ask.web }?.let { AlertReceiver.answer(context, "ask:" + ask.id, it) }) } +
            mail.news.filterNot(News::read).map { Row(it.title, it.body, open(context, it.page ?: Page(Place.INBOX), it.chat)) }
    }
}

/** What an automation the person chose said last. */
class AutomationWidget : Widget() {
    override suspend fun draw(context: Context, http: Http, id: Int) = RemoteViews(context.packageName, R.layout.widget_text).apply {
        val key = chosen(context).getString("$id", null).orEmpty()
        val automation = now(http) { Automations.list(http).find { it.key == key } }
        setTextViewText(R.id.head, automation?.name ?: tr("Automation"))
        val run = automation?.last
        val said = when {
            automation == null -> tr("It can't be read now, or it is gone.")
            closed(context) -> tr("Open the app to see it")
            run == null -> tr("It hasn't run yet.")
            run.chat.isEmpty() || run.going || run.failed -> run.label
            else -> now(http) { Chats.lines(http, run.chat) }?.lastOrNull { it.role == "assistant" }?.let { Spoken.text(it.text) } ?: run.label
        }
        setTextViewText(R.id.text, said.take(LONGEST))
        setViewVisibility(R.id.bar, View.GONE)
        setOnClickPendingIntent(R.id.widget, open(context, automation?.let { Page(if (it.id.isEmpty()) Place.WORKFLOW else Place.AUTOMATION, it.key) } ?: Page(Place.AUTOMATIONS)))
    }

    override fun onDeleted(context: Context, ids: IntArray) = chosen(context).edit { ids.forEach { remove("$it") } }

    companion object {
        private const val LONGEST = 500

        /** Which automation each widget shows. */
        internal fun chosen(context: Context): SharedPreferences = context.getSharedPreferences("widgets", Context.MODE_PRIVATE)
    }
}

/** Whether the server runs, and how full its memory is (for administrators). */
class ServerWidget : Widget() {
    override suspend fun draw(context: Context, http: Http, id: Int) = RemoteViews(context.packageName, R.layout.widget_text).apply {
        val up = now(http) { http.models() } != null
        val used = if (up) now(http) { http.get("/api/resources") }?.let { it.text("type") to it.optJSONObject("aggregate")?.optDouble("usage_percent", -1.0) } else null
        val percent = used?.second?.takeIf { it in 0.0..100.0 }?.toInt()
        setTextViewText(R.id.head, http.config.name.ifEmpty { tr("Your server") })
        setTextViewText(R.id.text, (if (up) tr("All running") else tr("Can't be reached")) + percent?.let { "\n${if (used.first == "gpu") "GPU" else tr("Memory")} $it%" }.orEmpty())
        setViewVisibility(R.id.bar, if (percent == null) View.GONE else View.VISIBLE)
        setProgressBar(R.id.bar, 100, percent ?: 0, false)
        setOnClickPendingIntent(R.id.widget, open(context, Page(Place.MORE)))
    }
}

/** Asks which automation a new widget should show. */
class AutomationWidgetActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        val id = intent.getIntExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, AppWidgetManager.INVALID_APPWIDGET_ID)
        setResult(RESULT_CANCELED, Intent().putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, id)) // leaving without a choice places nothing
        if (id == AppWidgetManager.INVALID_APPWIDGET_ID) return finish()
        val http = Http(Settings(this).load())
        setContent {
            AppTheme {
                Locked {
                    val automations = rememberRemote { Automations.list(http) }
                    Section(tr("Which automation?"), ::finish, automations) {
                        LazyColumn(contentPadding = ListPadding) {
                            items(automations.data.orEmpty()) { automation ->
                                Item(automation.name, Icons.Outlined.Bolt, automation.summary, onClick = {
                                    AutomationWidget.chosen(this@AutomationWidgetActivity).edit { putString("$id", automation.key) }
                                    Widget.refresh(this@AutomationWidgetActivity)
                                    setResult(RESULT_OK, Intent().putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, id))
                                    finish()
                                })
                            }
                        }
                    }
                }
            }
        }
    }
}
