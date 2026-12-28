package ru.smsmax

import android.Manifest
import android.app.Activity
import android.app.AlertDialog
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.os.Bundle
import android.os.IBinder
import android.os.PowerManager
import android.provider.Telephony
import android.text.InputType
import android.text.method.ScrollingMovementMethod
import android.util.TypedValue
import android.util.Log
import android.view.ViewGroup
import android.view.View
import android.view.Gravity
import android.widget.FrameLayout
import android.view.WindowManager
import android.webkit.JavascriptInterface
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.Button
import android.widget.CheckBox
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import org.json.JSONArray
import org.json.JSONObject
import org.json.JSONTokener
import java.net.HttpURLConnection
import java.net.URL
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

object Prefs {
    const val NAME = "settings"
    const val KEY_CHAT = "chat_id"
    const val KEY_FROM = "filter_from"
    const val KEY_TEXT = "filter_text"
    const val KEY_SHOW_FROM = "show_from"
    const val KEY_SHOW_TIME = "show_time"
    const val KEY_PREFIX = "prefix"
    const val KEY_LAST_SENT = "last_sent"
    const val KEY_ENABLED = "enabled"
    const val KEY_KEEP_SCREEN = "keep_screen"
    const val KEY_LIGHT = "light_theme"
    const val KEY_TG_TOKEN = "tg_token"
    const val KEY_TG_CHAT = "tg_chat"
    const val KEY_ALERT_AT = "alert_at"
    const val KEY_UNREAD_SEEN = "unread_seen"
    const val KEY_LAST_SMS_DATE = "last_sms_date"
    const val KEY_TG_ON_SEND = "tg_on_send"
    const val KEY_TG_ON_SESSION = "tg_on_session"
    const val KEY_TG_ON_UNREAD = "tg_on_unread"
    const val KEY_RELAY = "relay_url"
    const val KEY_WATCH_MODE = "watch_mode"      // all | list
    const val KEY_WATCH_NAMES = "watch_names"    // JSON-массив названий чатов
    const val KEY_WATCH_MUTED = "watch_muted"    // считать заглушённые чаты
    const val KEY_UNREAD_MAP = "unread_map"      // JSON: название -> последний счётчик
    const val KEY_CHAT_IDS = "chat_ids"          // JSON: название -> id, подтягивается при открытии

    private fun sp(ctx: Context) = ctx.getSharedPreferences(NAME, Context.MODE_PRIVATE)

    fun chat(ctx: Context): String = sp(ctx).getString(KEY_CHAT, "") ?: ""
    fun filterFrom(ctx: Context): String = sp(ctx).getString(KEY_FROM, "") ?: ""
    fun filterText(ctx: Context): String = sp(ctx).getString(KEY_TEXT, "") ?: ""
    fun showFrom(ctx: Context): Boolean = sp(ctx).getBoolean(KEY_SHOW_FROM, true)
    fun showTime(ctx: Context): Boolean = sp(ctx).getBoolean(KEY_SHOW_TIME, false)
    fun prefix(ctx: Context): String = sp(ctx).getString(KEY_PREFIX, "") ?: ""
    fun enabled(ctx: Context): Boolean = sp(ctx).getBoolean(KEY_ENABLED, true)
    fun keepScreen(ctx: Context): Boolean = sp(ctx).getBoolean(KEY_KEEP_SCREEN, true)
    fun light(ctx: Context): Boolean = sp(ctx).getBoolean(KEY_LIGHT, false)
    fun tgToken(ctx: Context): String = sp(ctx).getString(KEY_TG_TOKEN, "") ?: ""
    fun tgChat(ctx: Context): String = sp(ctx).getString(KEY_TG_CHAT, "") ?: ""
    fun tgOnSend(ctx: Context): Boolean = sp(ctx).getBoolean(KEY_TG_ON_SEND, true)
    fun tgOnSession(ctx: Context): Boolean = sp(ctx).getBoolean(KEY_TG_ON_SESSION, true)
    fun tgOnUnread(ctx: Context): Boolean = sp(ctx).getBoolean(KEY_TG_ON_UNREAD, true)
    fun relay(ctx: Context): String = sp(ctx).getString(KEY_RELAY, "") ?: ""
    // По умолчанию тихие чаты не считаем: "заглушил" значит "не беспокоить".
    fun watchMuted(ctx: Context): Boolean = sp(ctx).getBoolean(KEY_WATCH_MUTED, false)

    /** "all" - все чаты, "list" - только выбранные. */
    fun watchMode(ctx: Context): String = sp(ctx).getString(KEY_WATCH_MODE, "all") ?: "all"

    fun watchNames(ctx: Context): MutableSet<String> {
        val out = mutableSetOf<String>()
        val raw = sp(ctx).getString(KEY_WATCH_NAMES, null) ?: return out
        try {
            val arr = JSONArray(raw)
            for (i in 0 until arr.length()) out.add(arr.getString(i))
        } catch (e: Exception) {
        }
        return out
    }

    fun saveWatchNames(ctx: Context, names: Set<String>) {
        val arr = JSONArray()
        names.forEach { arr.put(it) }
        sp(ctx).edit().putString(KEY_WATCH_NAMES, arr.toString()).apply()
    }

    /** Счётчики непрочитанных по чатам: чтобы знать, где стало больше. */
    fun unreadMap(ctx: Context): JSONObject {
        val raw = sp(ctx).getString(KEY_UNREAD_MAP, null) ?: return JSONObject()
        return try {
            JSONObject(raw)
        } catch (e: Exception) {
            JSONObject()
        }
    }

    fun chatIds(ctx: Context): JSONObject {
        val raw = sp(ctx).getString(KEY_CHAT_IDS, null) ?: return JSONObject()
        return try {
            JSONObject(raw)
        } catch (e: Exception) {
            JSONObject()
        }
    }

    /**
     * MAX не отдаёт id чата в разметке списка, зато пишет его в адрес при
     * открытии. Поэтому запоминаем пару название -> id по мере работы и потом
     * показываем её в настройках.
     */
    fun rememberChatId(ctx: Context, name: String, id: String) {
        if (name.isEmpty() || id.isEmpty() || id == "0") return
        val o = chatIds(ctx)
        if (o.optString(name, "") == id) return
        try {
            o.put(name, id)
            sp(ctx).edit().putString(KEY_CHAT_IDS, o.toString()).apply()
        } catch (e: Exception) {
        }
    }

    /** Обратный поиск: название чата по его id. "0" - это "Избранное". */
    fun chatNameById(ctx: Context, id: String): String {
        if (id == "0") return "Избранное"
        val o = chatIds(ctx)
        val keys = o.keys()
        while (keys.hasNext()) {
            val name = keys.next()
            if (o.optString(name, "") == id) return name
        }
        return ""
    }

    fun digits(s: String): String = s.filter { it.isDigit() }

    fun passes(ctx: Context, from: String, body: String): Boolean {
        val wantFrom = digits(filterFrom(ctx))
        if (wantFrom.isNotEmpty() && !digits(from).contains(wantFrom)) return false

        val wantText = filterText(ctx)
        if (wantText.isNotEmpty() && !body.contains(wantText, ignoreCase = true)) return false

        return true
    }
}

data class Rule(
    val name: String,
    val from: String,
    val text: String,
    val chat: String,
    val chatName: String = "",
    val tg: Boolean = false
) {
    fun toJson(): JSONObject = JSONObject().apply {
        put("name", name)
        put("from", from)
        put("text", text)
        put("chat", chat)
        put("chatName", chatName)
        put("tg", tg)
    }

    companion object {
        fun fromJson(o: JSONObject) = Rule(
            name = o.optString("name", "Правило"),
            from = o.optString("from", ""),
            text = o.optString("text", ""),
            chat = o.optString("chat", ""),
            chatName = o.optString("chatName", ""),
            tg = o.optBoolean("tg", false)
        )
    }
}

object Rules {
    private const val PREF = "rules"
    private const val KEY = "items"

    fun all(ctx: Context): List<Rule> {
        val raw = ctx.getSharedPreferences(PREF, Context.MODE_PRIVATE).getString(KEY, null)
            ?: return emptyList()
        return try {
            val arr = JSONArray(raw)
            List(arr.length()) { Rule.fromJson(arr.getJSONObject(it)) }
        } catch (e: Exception) {
            emptyList()
        }
    }

    fun save(ctx: Context, list: List<Rule>) {
        val arr = JSONArray()
        list.forEach { arr.put(it.toJson()) }
        ctx.getSharedPreferences(PREF, Context.MODE_PRIVATE).edit().putString(KEY, arr.toString()).apply()
    }

    fun matches(rule: Rule, from: String, body: String): Boolean {
        if (rule.chat.isEmpty()) return false
        val f = Prefs.digits(rule.from)
        if (f.isNotEmpty() && !Prefs.digits(from).contains(f)) return false
        if (rule.text.isNotEmpty() && !body.contains(rule.text, ignoreCase = true)) return false
        return true
    }

    fun match(ctx: Context, from: String, body: String): Rule? =
        all(ctx).firstOrNull { matches(it, from, body) }
}

object Journal {
    private const val PREF = "journal"
    private const val KEY = "items"
    private const val LIMIT = 300
    private val FMT = SimpleDateFormat("dd.MM HH:mm", Locale.getDefault())

    fun all(ctx: Context): List<String> {
        val raw = ctx.getSharedPreferences(PREF, Context.MODE_PRIVATE).getString(KEY, null)
            ?: return emptyList()
        return try {
            val arr = JSONArray(raw)
            List(arr.length()) { arr.getString(it) }
        } catch (e: Exception) {
            emptyList()
        }
    }

    fun add(ctx: Context, kind: String, from: String, text: String) {
        val list = all(ctx).toMutableList()
        val preview = text.replace("\n", " ").let { if (it.length > 60) it.take(60) + "..." else it }
        list.add(FMT.format(Date()) + "  " + kind + "  " + from + ": " + preview)
        while (list.size > LIMIT) list.removeAt(0)

        val arr = JSONArray()
        list.forEach { arr.put(it) }
        ctx.getSharedPreferences(PREF, Context.MODE_PRIVATE)
            .edit().putString(KEY, arr.toString()).apply()
    }
}

/** Оповещения владельцу в Telegram. Токен и chat id хранятся на телефоне. */
object Tg {
    // Одна очередь на все уведомления: иначе два запроса уходят одновременно
    // и приходят в Телеграм в произвольном порядке.
    private val worker = java.util.concurrent.Executors.newSingleThreadExecutor()

    fun send(ctx: Context, text: String, onDone: ((Boolean, String) -> Unit)? = null) {
        val app = ctx.applicationContext
        val relay = Prefs.relay(app)
        val token = Prefs.tgToken(app)
        val chat = Prefs.tgChat(app)
        if (relay.isEmpty() && (token.isEmpty() || chat.isEmpty())) {
            onDone?.invoke(false, "не настроено")
            return
        }
        worker.execute {
            var ok = false
            var err = ""
            val viaRelay = relay.isNotEmpty()
            try {
                val target = if (viaRelay) relay
                    else "https://api.telegram.org/bot" + token + "/sendMessage"
                val conn = URL(target).openConnection() as HttpURLConnection
                conn.requestMethod = "POST"
                conn.doOutput = true
                conn.connectTimeout = 10000
                conn.readTimeout = 10000
                conn.setRequestProperty("Content-Type", "application/json; charset=utf-8")
                val body = if (viaRelay) {
                    JSONObject().put("text", text).toString()
                } else {
                    JSONObject().apply {
                        put("chat_id", chat)
                        put("text", text)
                        put("disable_web_page_preview", true)
                    }.toString()
                }
                conn.outputStream.use { it.write(body.toByteArray(Charsets.UTF_8)) }
                val code = conn.responseCode
                ok = code in 200..299
                if (!ok) {
                    err = "HTTP " + code + if (viaRelay) " (релей)" else ""
                    Journal.add(app, "ОШИБКА", "tg", err + " " + tail(conn))
                }
                conn.disconnect()
            } catch (e: Exception) {
                // Без релея api.telegram.org в России просто не открывается,
                // поэтому вместо простыни с IP и портом показываем причину.
                err = if (viaRelay) "релей недоступен" else "нет связи с Telegram, нужен релей"
                Journal.add(app, "ОШИБКА", "tg", e.message ?: "ошибка сети")
            }
            onDone?.invoke(ok, err)
        }
    }

    /**
     * Копия SMS в Telegram по галочке правила: уходит сразу при получении,
     * не дожидаясь MAX и не завися от того, отправилось ли туда SMS.
     */
    fun sendRuleCopy(ctx: Context, rule: Rule, from: String, body: String, at: Long) {
        val chatName = rule.chatName.ifEmpty { Prefs.chatNameById(ctx, rule.chat) }
        val where = if (chatName.isNotEmpty()) chatName + " (" + rule.chat + ")" else rule.chat
        val fmt = SimpleDateFormat("HH:mm dd.MM", Locale.getDefault())
        send(
            ctx,
            "SMS от " + from + " - копия для ручной отправки\n" +
                "В MAX: " + where + "\n" +
                "Правило: " + rule.name + "\n" +
                fmt.format(Date(at)) + "\n\n" + body
        )
    }

    /** Тело ответа для журнала: Telegram объясняет отказ внятно. */
    private fun tail(conn: HttpURLConnection): String = try {
        (conn.errorStream ?: conn.inputStream)?.bufferedReader()?.use { it.readText() }?.take(300) ?: ""
    } catch (e: Exception) {
        ""
    }
}

data class PendingSms(
    val from: String,
    val text: String,
    val receivedAt: Long,
    val chat: String = "",
    val chatName: String = "",
    val attempts: Int = 0
) {
    fun toJson(): JSONObject = JSONObject().apply {
        put("from", from)
        put("text", text)
        put("at", receivedAt)
        put("chat", chat)
        put("chatName", chatName)
        put("attempts", attempts)
    }

    companion object {
        fun fromJson(o: JSONObject) = PendingSms(
            from = o.optString("from", "unknown"),
            text = o.optString("text", ""),
            receivedAt = o.optLong("at", 0L),
            chat = o.optString("chat", ""),
            chatName = o.optString("chatName", ""),
            attempts = o.optInt("attempts", 0)
        )
    }
}

object Queue {
    private const val PREF = "outbox"
    private const val KEY = "items"
    private const val MAX_ITEMS = 200

    private fun read(ctx: Context): MutableList<PendingSms> {
        val raw = ctx.getSharedPreferences(PREF, Context.MODE_PRIVATE).getString(KEY, null)
            ?: return mutableListOf()
        return try {
            val arr = JSONArray(raw)
            MutableList(arr.length()) { PendingSms.fromJson(arr.getJSONObject(it)) }
        } catch (e: Exception) {
            mutableListOf()
        }
    }

    private fun write(ctx: Context, list: List<PendingSms>) {
        val arr = JSONArray()
        list.takeLast(MAX_ITEMS).forEach { arr.put(it.toJson()) }
        ctx.getSharedPreferences(PREF, Context.MODE_PRIVATE)
            .edit().putString(KEY, arr.toString()).apply()
    }

    @Synchronized
    fun add(ctx: Context, sms: PendingSms) {
        val list = read(ctx)
        list.add(sms)
        write(ctx, list)
    }

    @Synchronized
    fun all(ctx: Context): List<PendingSms> = read(ctx)

    @Synchronized
    fun remove(ctx: Context, target: PendingSms) {
        val list = read(ctx)
        val idx = list.indexOfFirst { it.receivedAt == target.receivedAt && it.text == target.text }
        if (idx >= 0) {
            list.removeAt(idx)
            write(ctx, list)
        }
    }

    @Synchronized
    fun markAttempt(ctx: Context, target: PendingSms) {
        val list = read(ctx)
        val idx = list.indexOfFirst { it.receivedAt == target.receivedAt && it.text == target.text }
        if (idx >= 0) {
            list[idx] = list[idx].copy(attempts = list[idx].attempts + 1)
            write(ctx, list)
        }
    }
}

class SmsReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != Telephony.Sms.Intents.SMS_RECEIVED_ACTION) return

        val parts = Telephony.Sms.Intents.getMessagesFromIntent(intent) ?: return
        if (parts.isEmpty()) return

        val body = parts.joinToString("") { it.displayMessageBody ?: "" }
        val from = parts[0].displayOriginatingAddress ?: "неизвестный"
        val smsAt = parts.maxOf { it.timestampMillis }

        if (!Prefs.enabled(context)) {
            Journal.add(context, "ВЫКЛЮЧЕНО", from, body)
            return
        }

        // Маршрут задают только правила. Нет правила - ничего не отправляем.
        val rule = Rules.match(context, from, body)
        if (rule == null) {
            Journal.add(context, "ПРОПУЩЕНО (нет правила)", from, body)
            return
        }
        val targetChat = rule.chat
        Journal.add(context, "ПРИНЯТО [" + rule.name + "]", from, body)

        Queue.add(
            context,
            PendingSms(
                from = from,
                text = body,
                receivedAt = System.currentTimeMillis(),
                chat = targetChat,
                chatName = rule.chatName.ifEmpty { Prefs.chatNameById(context, targetChat) }
            )
        )
        // Галочка правила: копия в Telegram уходит сразу, MAX её не ждёт.
        if (rule.tg) Tg.sendRuleCopy(context, rule, from, body, System.currentTimeMillis())
        // Запоминаем, до какого времени разобрали: чтобы досыл с диска не повторил.
        // Дата SMS из базы может быть на десятки миллисекунд позже, чем
        // System.currentTimeMillis() в момент приёма: тогда досыл после
        // перезапуска считал SMS новой и отправлял повторно. Берём максимум.
        val sp = context.getSharedPreferences(Prefs.NAME, Context.MODE_PRIVATE)
        val mark = maxOf(sp.getLong(Prefs.KEY_LAST_SMS_DATE, 0L), System.currentTimeMillis(), smsAt)
        sp.edit().putLong(Prefs.KEY_LAST_SMS_DATE, mark).apply()
        notifyCaught(context, from, body)

        MainActivity.current?.onNewSms()

        try {
            context.startActivity(
                Intent(context, MainActivity::class.java)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
            )
        } catch (e: Exception) {
            // останется в очереди до следующего открытия
        }
    }

    private fun notifyCaught(context: Context, from: String, body: String) {
        val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            nm.createNotificationChannel(
                NotificationChannel(CHANNEL, "Перехват SMS", NotificationManager.IMPORTANCE_LOW)
            )
        }
        val builder = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            android.app.Notification.Builder(context, CHANNEL)
        } else {
            @Suppress("DEPRECATION")
            android.app.Notification.Builder(context)
        }
        val preview = if (body.length > 60) body.take(60) + "..." else body
        nm.notify(
            (System.currentTimeMillis() and 0xFFFFFF).toInt(),
            builder.setSmallIcon(android.R.drawable.ic_dialog_email)
                .setContentTitle("SMS от " + from)
                .setContentText(preview)
                .setAutoCancel(true)
                .build()
        )
    }

    companion object {
        const val CHANNEL = "sms_capture"
    }
}

class MainActivity : Activity() {

    private lateinit var web: WebView
    private lateinit var log: TextView
    private var nowView: TextView? = null
    private var rulesDialog: AlertDialog? = null
    private lateinit var panel: LinearLayout
    private lateinit var scrim: View
    private lateinit var toggleView: TextView
    private lateinit var footerView: TextView
    private lateinit var titleView: TextView
    private lateinit var clockView: TextView
    private lateinit var dotView: View
    private lateinit var statusDot: View
    private var hereId: String = ""
    private var hereTitle: String = ""
    private var sessionLost = false
    private var lastUnread = 0
    private var lastUnreadAt = 0L

    // Палитра зависит от темы: тёмная по умолчанию, светлая по переключателю.
    private fun bg() = Color.parseColor(if (Prefs.light(this)) "#f2f4f7" else "#0e1116")
    private fun bar() = Color.parseColor(if (Prefs.light(this)) "#ffffff" else "#14171c")
    private fun panel() = Color.parseColor(if (Prefs.light(this)) "#ffffff" else "#171b21")
    private fun text() = Color.parseColor(if (Prefs.light(this)) "#16191d" else "#e8edf3")
    private fun dim() = Color.parseColor(if (Prefs.light(this)) "#6b7480" else "#8b95a3")

    private var chatId: String = ""
    private var busy = false
    private var busySince: Long = 0L
    private var wake: PowerManager.WakeLock? = null
    private var currentUrl = ""
    private var pendingFromQueue: PendingSms? = null
    private var pendingBody: String? = null
    private var sendingChat = ""       // id чата, в который идёт текущая отправка
    private var sendingTitle = ""      // ожидаемое название этого чата в MAX
    private var retryAfter = 0L        // до какого времени не повторять после ошибки

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        current = this

        // Тема влияет на вид полей и чекбоксов в окнах, поэтому задаём её до вёрстки.
        setTheme(
            if (Prefs.light(this)) android.R.style.Theme_Material_Light_NoActionBar
            else android.R.style.Theme_Material_NoActionBar
        )

        // Показываемся поверх экрана блокировки: иначе после пробуждения окно
        // остаётся за ним, WebView считается невидимым и рендерер замерзает.
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O_MR1) {
            setShowWhenLocked(true)
            setTurnScreenOn(true)
        }

        chatId = Prefs.chat(this)

        val root = FrameLayout(this).apply { setBackgroundColor(bg()) }
        setContentView(root)

        val column = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }

        web = WebView(this).apply {
            settings.javaScriptEnabled = true
            settings.domStorageEnabled = true
            settings.databaseEnabled = true
            settings.userAgentString = DESKTOP_UA
            addJavascriptInterface(Bridge(), BRIDGE)
            webViewClient = object : WebViewClient() {
                override fun onPageFinished(view: WebView?, url: String?) {
                    currentUrl = url ?: ""
                    web.evaluateJavascript(HERE_JS) { raw ->
                        val s = try {
                            JSONTokener(raw).nextValue() as? String
                        } catch (e: Exception) {
                            null
                        } ?: return@evaluateJavascript
                        val p = s.split("|", limit = 2)
                        hereId = p.getOrNull(0)?.trim() ?: ""
                        hereTitle = (p.getOrNull(1) ?: "").trim().removePrefix("Окно чата с ")
                        runOnUiThread { refreshHealth() }
                    }
                    // MAX переключает чаты без перезагрузки страницы, поэтому
                    // следим за адресом из самой страницы.
                    web.evaluateJavascript(NAV_JS, null)
                    refreshHealth()
                    if (!currentUrl.contains("max.ru")) return
                    if (pendingBody != null) {
                        // Даём SPA время отрисовать чат: если вставить сразу после
                        // onPageFinished, скрипт гибнет при перерисовке и ответа нет.
                        web.postDelayed({ if (pendingBody != null) injectNow() }, 2500L)
                    } else {
                        drain()
                    }
                }
            }
        }
        // верхняя полоса
        val top = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = android.view.Gravity.CENTER_VERTICAL
            setBackgroundColor(bar())
            setPadding(dp(12), 0, dp(12), 0)
        }
        top.addView(TextView(this).apply {
            text = "\u2630"
            textSize = 20f
            setTextColor(dim())
            setPadding(0, dp(10), dp(14), dp(10))
            setOnClickListener { openPanel() }
        })
        titleView = TextView(this).apply {
            text = "SMS - MAX"
            textSize = 14f
            setTextColor(text())
        }
        top.addView(titleView)
        dotView = View(this).apply {
            background = circle(OK)
            layoutParams = LinearLayout.LayoutParams(dp(7), dp(7)).apply { marginStart = dp(8) }
        }
        top.addView(dotView)
        top.addView(View(this), LinearLayout.LayoutParams(0, 1, 1f))
        clockView = TextView(this).apply {
            textSize = 11f
            setTextColor(dim())
        }
        top.addView(clockView)
        column.addView(top, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(44)))

        column.addView(web, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))

        // нижняя строка статуса
        val status = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = android.view.Gravity.CENTER_VERTICAL
            setBackgroundColor(bar())
            setPadding(dp(12), 0, dp(12), 0)
            setOnClickListener { toggleEnabled() }
        }
        statusDot = View(this).apply {
            background = circle(OK)
            layoutParams = LinearLayout.LayoutParams(dp(7), dp(7)).apply { marginEnd = dp(8) }
        }
        status.addView(statusDot)
        nowView = TextView(this).apply {
            textSize = 11f
            setTextColor(dim())
            text = health()
        }
        status.addView(nowView)
        column.addView(status, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(34)))

        root.addView(column, FrameLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT
        ))

        // затемнение и панель
        scrim = View(this).apply {
            setBackgroundColor(0x8C000000.toInt())
            visibility = View.GONE
            setOnClickListener { closePanel() }
        }
        root.addView(scrim, FrameLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT
        ))

        panel = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(panel())
            translationX = -dp(PANEL_W).toFloat()
            visibility = View.GONE
            setPadding(0, dp(14), 0, dp(12))
        }
        panel.addView(TextView(this).apply {
            text = "SMS - MAX"
            textSize = 16f
            setTextColor(text())
            setPadding(dp(18), 0, dp(18), dp(10))
        })

        toggleView = TextView(this).apply {
            textSize = 13f
            setTextColor(OK)
            setPadding(dp(18), dp(11), dp(18), dp(11))
            setOnClickListener {
                toggleEnabled()
                closePanel()
            }
        }
        panel.addView(toggleView)
        panel.addView(divider())

        panel.addView(panelItem("\u2709", "Правила: куда пересылать") { showRules() })
        panel.addView(panelItem("\u270E", "Вид сообщения") { showSettings() })
        panel.addView(panelItem("#", "Взять ID чата") { grabId() })
        panel.addView(panelItem("\u2261", "Журнал") { showJournal() })
        panel.addView(divider())
        panel.addView(panelItem("\u21BB", "Очередь") { retryAfter = 0L; drain() })
        panel.addView(panelItem("\u2713", "Тест") { selfTest() })
        panel.addView(panelItem("\u2699", "Проба") { probe() })
        panel.addView(
            panelItem("\u25D1", if (Prefs.light(this)) "Тема: светлая" else "Тема: тёмная") {
                toggleTheme()
            }
        )
        panel.addView(panelItem("\u2709", "Оповещения в Telegram") { showAlerts() })
        panel.addView(panelItem("\u2691", "Разрешения MIUI") { showMiui() })

        footerView = TextView(this).apply {
            textSize = 11f
            setTextColor(dim())
            setPadding(dp(18), dp(14), dp(18), dp(6))
        }
        panel.addView(View(this), LinearLayout.LayoutParams(1, 0, 1f))
        panel.addView(footerView)

        log = TextView(this).apply {
            setTextColor(Color.parseColor("#7d8794"))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 9f)
            setPadding(dp(18), 0, dp(18), 0)
            movementMethod = ScrollingMovementMethod()
            text = ""
        }
        panel.addView(log, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(52)))

        root.addView(panel, FrameLayout.LayoutParams(dp(PANEL_W), ViewGroup.LayoutParams.MATCH_PARENT).apply {
            gravity = android.view.Gravity.START
        })

        askPermissions()
        askBattery()
        askOverlay()
        applyScreenMode()
        if (Prefs.enabled(this)) ForwardService.start(this)
        // Стартуем всегда на списке чатов: конкретный чат открывается сам
        // по правилам, когда приходит SMS.
        web.loadUrl(HOME)
        web.postDelayed({ scanMissedSms() }, 3000L)
        startTick()
        refreshHealth()
    }

    override fun onNewIntent(intent: Intent?) {
        super.onNewIntent(intent)
        // Только добираем очередь. Вызывать onNewSms() нельзя: он поднимает окно,
        // окно присылает onNewIntent, и получается бесконечный пинг-понг.
        if (::web.isInitialized) web.resumeTimers()
        drain()
    }

    override fun onDestroy() {
        if (current === this) current = null
        super.onDestroy()
    }

    fun onNewSms() {
        runOnUiThread {
            Log.i(TAG, "onNewSms: новое SMS, бужу экран")
            // Без права "поверх других приложений" окно остаётся за локскрином,
            // WebView считается невидимым и рендерер замерзает.
            try {
                if (!hasWindowFocus()) {
                    startActivity(
                        Intent(this, MainActivity::class.java)
                            .addFlags(Intent.FLAG_ACTIVITY_REORDER_TO_FRONT)
                    )
                }
            } catch (e: Exception) {
                Log.w(TAG, "не смог поднять окно: " + e.message)
            }
            if (::web.isInitialized) web.resumeTimers()
            wakeUp()
            drain()
        }
    }

    /**
     * MIUI замораживает приложение, когда гаснет экран: WebView перестаёт
     * исполнять JS, и отправка молча не происходит. Будим экран на время
     * отправки - потом он гаснет сам.
     */
    private fun wakeUp() {
        try {
            val pm = getSystemService(Context.POWER_SERVICE) as PowerManager
            if (wake == null) {
                wake = pm.newWakeLock(
                    PowerManager.SCREEN_BRIGHT_WAKE_LOCK or
                        PowerManager.ACQUIRE_CAUSES_WAKEUP or
                        PowerManager.ON_AFTER_RELEASE,
                    "smsmax:send"
                )
                wake?.setReferenceCounted(false)
            }
            wake?.acquire(60_000L)
        } catch (e: Exception) {
        }
    }

    private fun sleepAgain() {
        try {
            if (wake?.isHeld == true) wake?.release()
        } catch (e: Exception) {
        }
    }

    private fun startTick() {
        web.postDelayed(object : Runnable {
            override fun run() {
                drain()
                refreshHealth()
                web.evaluateJavascript(TICK_JS) { raw -> checkSession(raw) }
                if (Prefs.tgOnUnread(this@MainActivity)) {
                    web.evaluateJavascript(CHATS_JS) { raw -> processUnread(raw) }
                }
                web.postDelayed(this, 20_000L)
            }
        }, 20_000L)
    }

    /** Раз в 20 секунд проверяем, не выкинуло ли из аккаунта MAX. */
    private fun checkSession(raw: String?) {
        val s = try {
            JSONTokener(raw ?: "").nextValue() as? String
        } catch (e: Exception) {
            null
        } ?: return
        val o = try {
            JSONObject(s)
        } catch (e: Exception) {
            return
        }

        if (o.optBoolean("editor")) {
            sessionLost = false
        }

        if (o.optBoolean("editor")) return
        if (!o.optBoolean("login") || sessionLost) return

        sessionLost = true
        val prefs = getSharedPreferences(Prefs.NAME, Context.MODE_PRIVATE)
        val last = prefs.getLong(Prefs.KEY_ALERT_AT, 0L)
        if (System.currentTimeMillis() - last < 3_600_000L) return

        prefs.edit().putLong(Prefs.KEY_ALERT_AT, System.currentTimeMillis()).apply()
        Log.w(TAG, "сессия MAX истекла")
        log.text = "Сессия MAX истекла, нужен вход"
        refreshHealth()
        if (Prefs.tgOnSession(this)) Tg.send(this, "MAX: сессия истекла, нужен вход на телефоне")
    }

    private fun health(): String {
        val state = if (Prefs.enabled(this)) "ВКЛ" else "ВЫКЛ"
        val where = when {
            hereTitle.isNotEmpty() -> hereTitle + " (" + hereId + ")"
            hereId.isNotEmpty() -> "чат " + hereId
            else -> "чат не открыт"
        }
        val last = getSharedPreferences(Prefs.NAME, Context.MODE_PRIVATE)
            .getLong(Prefs.KEY_LAST_SENT, 0L)
        val ago = when {
            last == 0L -> "не было"
            else -> {
                val m = (System.currentTimeMillis() - last) / 60_000
                if (m < 1) "только что" else m.toString() + " мин назад"
            }
        }
        return state + "  ·  " + where + "  ·  отправлено " + ago
    }

    private fun refreshHealth() {
        if (!::dotView.isInitialized) return
        nowView?.text = health()
        val color = if (Prefs.enabled(this)) OK else ERR
        dotView.background = circle(color)
        statusDot.background = circle(color)
        clockView.text = TIME_FMT.format(Date()).take(5)
        toggleView.text = if (Prefs.enabled(this)) "Пересылка включена" else "Пересылка выключена"
        toggleView.setTextColor(if (Prefs.enabled(this)) OK else ERR)
        footerView.text = "Правил: " + Rules.all(this).size + "\n" +
            (if (hereTitle.isNotEmpty()) "Открыт: " + hereTitle else "Чат не открыт")
    }

    /**
     * Досыл пропущенного: если приложение лежало (перезагрузка, MIUI убила),
     * входящее SMS не дошло. Читаем системную базу и добавляем в очередь то,
     * что пришло после последней разобранной отметки.
     */
    private fun scanMissedSms() {
        if (checkSelfPermission(Manifest.permission.READ_SMS) != PackageManager.PERMISSION_GRANTED) {
            return
        }
        try {
            val prefs = getSharedPreferences(Prefs.NAME, Context.MODE_PRIVATE)
            val last = prefs.getLong(Prefs.KEY_LAST_SMS_DATE, 0L)
            if (last == 0L) {
                // первый запуск: историю не трогаем, только ставим отметку
                prefs.edit().putLong(Prefs.KEY_LAST_SMS_DATE, System.currentTimeMillis()).apply()
                return
            }

            val cursor = contentResolver.query(
                android.net.Uri.parse("content://sms/inbox"),
                arrayOf("address", "body", "date"),
                "date > ?", arrayOf(last.toString()), "date ASC"
            ) ?: return

            var newest = last
            var queued = 0
            cursor.use { c ->
                val iAddr = c.getColumnIndex("address")
                val iBody = c.getColumnIndex("body")
                val iDate = c.getColumnIndex("date")
                while (c.moveToNext() && queued < 20) {
                    val addr = c.getString(iAddr) ?: ""
                    val body = c.getString(iBody) ?: ""
                    val date = c.getLong(iDate)
                    if (date > newest) newest = date

                    val rule = Rules.match(this, addr, body) ?: continue
                    Queue.add(
                        this,
                        PendingSms(
                            from = addr,
                            text = body,
                            receivedAt = date,
                            chat = rule.chat,
                            chatName = rule.chatName.ifEmpty { Prefs.chatNameById(this, rule.chat) }
                        )
                    )
                    Journal.add(this, "ДОСЛАНО [" + rule.name + "]", addr, body)
                    if (rule.tg) Tg.sendRuleCopy(this, rule, addr, body, date)
                    queued++
                }
            }

            prefs.edit().putLong(Prefs.KEY_LAST_SMS_DATE, newest).apply()
            if (queued > 0) {
                Log.i(TAG, "scanMissedSms: досылаю " + queued)
                log.text = "Досылаю пропущенных: " + queued
                drain()
            }
        } catch (e: Exception) {
            Log.w(TAG, "scanMissedSms: " + e.message)
        }
    }

    private fun circle(color: Int): GradientDrawable = GradientDrawable().apply {
        shape = GradientDrawable.OVAL
        setColor(color)
    }

    private fun divider(): View = View(this).apply {
        setBackgroundColor(Color.parseColor("#232a33"))
        layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(1)).apply {
            topMargin = dp(10)
            bottomMargin = dp(10)
        }
    }

    private fun panelItem(icon: String, label: String, action: () -> Unit): TextView =
        TextView(this).apply {
            text = icon + "    " + label
            textSize = 13.5f
            setTextColor(text())
            setPadding(dp(18), dp(12), dp(18), dp(12))
            setOnClickListener {
                closePanel()
                action()
            }
        }

    private fun openPanel() {
        scrim.visibility = View.VISIBLE
        panel.visibility = View.VISIBLE
        panel.animate().translationX(0f).setDuration(180).start()
    }

    /** Приводим все окна к одному виду: тёмный фон, акцентные кнопки. */
    private fun showDark(d: AlertDialog): AlertDialog {
        d.setOnShowListener {
            d.window?.setBackgroundDrawable(GradientDrawable().apply {
                setColor(panel())
                cornerRadius = dp(18).toFloat()
            })
            d.getButton(AlertDialog.BUTTON_POSITIVE)?.setTextColor(ACCENT)
            d.getButton(AlertDialog.BUTTON_NEGATIVE)?.setTextColor(dim())
            d.getButton(AlertDialog.BUTTON_NEUTRAL)?.setTextColor(dim())
        }
        d.show()
        return d
    }

    private fun closePanel() {
        panel.animate().translationX(-dp(PANEL_W).toFloat()).setDuration(160)
            .withEndAction {
                panel.visibility = View.GONE
                scrim.visibility = View.GONE
            }
            .start()
    }

    /**
     * Для киоска экран выгоднее держать включённым: пока он горит, MIUI не
     * морозит WebView. Гасить экран имеет смысл только ночью.
     */
    private fun applyScreenMode() {
        if (Prefs.keepScreen(this)) {
            window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        } else {
            window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        }
    }

    private fun toggleEnabled() {
        val next = !Prefs.enabled(this)
        getSharedPreferences(Prefs.NAME, Context.MODE_PRIVATE)
            .edit().putBoolean(Prefs.KEY_ENABLED, next).apply()
        refreshHealth()
        toast(if (next) "Пересылка включена" else "Пересылка выключена")
        if (next) ForwardService.start(this) else ForwardService.refresh(this)
    }

    private fun toggleTheme() {
        val next = !Prefs.light(this)
        getSharedPreferences(Prefs.NAME, Context.MODE_PRIVATE)
            .edit().putBoolean(Prefs.KEY_LIGHT, next).apply()
        recreate()
    }

    private fun showAlerts() {
        val box = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(20), dp(6), dp(20), 0)
        }

        fun label(t: String) {
            box.addView(TextView(this).apply {
                text = t
                textSize = 11f
                setTextColor(dim())
                setPadding(0, dp(8), 0, 0)
            })
        }

        val tokenIn = EditText(this).apply {
            setText(Prefs.tgToken(this@MainActivity))
            hint = "токен от @BotFather"
            textSize = 12f
        }
        val chatIn = EditText(this).apply {
            setText(Prefs.tgChat(this@MainActivity))
            hint = "chat id, например 123456789"
            textSize = 12f
        }

        val relayIn = EditText(this).apply {
            setText(Prefs.relay(this@MainActivity))
            hint = "https://tg-relay.example.workers.dev/секрет"
            textSize = 12f
        }
        label("Релей: адрес воркера, если Телеграм блокируется")
        box.addView(relayIn)
        label("Токен бота")
        box.addView(tokenIn)
        label("Chat ID")
        box.addView(chatIn)

        val cbSend = CheckBox(this).apply {
            text = "Об отправке SMS в MAX"
            isChecked = Prefs.tgOnSend(this@MainActivity)
        }
        val cbSession = CheckBox(this).apply {
            text = "Об отвале сессии MAX"
            isChecked = Prefs.tgOnSession(this@MainActivity)
        }
        val cbUnread = CheckBox(this).apply {
            text = "О новых сообщениях в MAX"
            isChecked = Prefs.tgOnUnread(this@MainActivity)
        }
        val cbMuted = CheckBox(this).apply {
            text = "Считать заглушённые чаты"
            isChecked = Prefs.watchMuted(this@MainActivity)
            textSize = 12.5f
        }
        val scopeView = TextView(this).apply {
            textSize = 12.5f
            setTextColor(ACCENT)
            setPadding(0, dp(2), 0, dp(4))
        }
        fun refreshScope() {
            scopeView.text = if (Prefs.watchMode(this) == "all") "Чаты: все  >  выбрать"
            else "Чаты: выбрано " + Prefs.watchNames(this).size + "  >  изменить"
        }
        refreshScope()
        scopeView.setOnClickListener { showWatchChats { refreshScope() } }

        label("Что присылать")
        box.addView(cbSend)
        box.addView(cbSession)
        box.addView(cbUnread)
        box.addView(scopeView)
        box.addView(cbMuted)

        box.addView(TextView(this).apply {
            text = "Оповещения: каждая отправка в MAX, отвал сессии, тишина."
            textSize = 10f
            setTextColor(dim())
            setPadding(0, dp(10), 0, 0)
        })

        box.addView(TextView(this).apply {
            text = "Проверить отправку"
            textSize = 13f
            setTextColor(ACCENT)
            setPadding(0, dp(14), 0, dp(6))
            setOnClickListener {
                saveTg(tokenIn.text.toString().trim(), chatIn.text.toString().trim())
                getSharedPreferences(Prefs.NAME, Context.MODE_PRIVATE).edit()
                    .putString(Prefs.KEY_RELAY, relayIn.text.toString().trim())
                    .apply()
                val via = if (relayIn.text.toString().trim().isNotEmpty()) " через релей" else " напрямую"
                Tg.send(this@MainActivity, "Проверка связи: SMS - MAX") { ok, err ->
                    runOnUiThread {
                        toast(if (ok) "Отправлено" + via else "Ошибка: " + err)
                    }
                }
            }
        })

        AlertDialog.Builder(this)
            .setTitle("Оповещения")
            .setView(ScrollView(this).apply { addView(box) })
            .setPositiveButton("Сохранить") { _, _ ->
                saveTg(tokenIn.text.toString().trim(), chatIn.text.toString().trim())
                getSharedPreferences(Prefs.NAME, Context.MODE_PRIVATE).edit()
                    .putString(Prefs.KEY_RELAY, relayIn.text.toString().trim())
                    .apply()
                getSharedPreferences(Prefs.NAME, Context.MODE_PRIVATE).edit()
                    .putBoolean(Prefs.KEY_TG_ON_SEND, cbSend.isChecked)
                    .putBoolean(Prefs.KEY_TG_ON_SESSION, cbSession.isChecked)
                    .putBoolean(Prefs.KEY_TG_ON_UNREAD, cbUnread.isChecked)
                    .putBoolean(Prefs.KEY_WATCH_MUTED, cbMuted.isChecked)
                    .apply()
                toast("Сохранено")
            }
            .setNegativeButton("Отмена", null)
            .create().also { showDark(it) }
    }

    private fun saveTg(token: String, chat: String) {
        getSharedPreferences(Prefs.NAME, Context.MODE_PRIVATE).edit()
            .putString(Prefs.KEY_TG_TOKEN, token)
            .putString(Prefs.KEY_TG_CHAT, chat)
            .apply()
    }

    /**
     * Выбор чатов для уведомлений. Список берём прямо со страницы MAX:
     * названия и счётчики. id в разметке списка нет, он подтягивается, когда
     * чат открывают (см. Prefs.rememberChatId), и показывается, если известен.
     */
    private fun showWatchChats(onClose: () -> Unit) {
        web.evaluateJavascript(CHATS_JS) { raw ->
            val s = try {
                JSONTokener(raw ?: "").nextValue() as? String
            } catch (e: Exception) {
                null
            }
            val o = try {
                JSONObject(s ?: "")
            } catch (e: Exception) {
                JSONObject()
            }
            runOnUiThread { buildWatchDialog(o.optJSONArray("chats") ?: JSONArray(), onClose) }
        }
    }

    private fun buildWatchDialog(chats: JSONArray, onClose: () -> Unit) {
        val box = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16), dp(4), dp(16), dp(6))
        }
        val current = Prefs.watchNames(this)
        val ids = Prefs.chatIds(this)
        val modeAll = Prefs.watchMode(this) == "all"

        val all = CheckBox(this).apply {
            text = "Все чаты"
            isChecked = modeAll
        }
        box.addView(all)

        if (chats.length() == 0) {
            box.addView(TextView(this).apply {
                text = "Список не получен. Откройте в MAX список чатов (а не диалог) и повторите."
                textSize = 11.5f
                setTextColor(dim())
                setPadding(0, dp(8), 0, dp(8))
            })
        }

        val checks = mutableListOf<Pair<String, CheckBox>>()
        val seen = mutableSetOf<String>()
        for (i in 0 until chats.length()) {
            val c = chats.optJSONObject(i) ?: continue
            val name = c.optString("name", "").trim()
            if (name.isEmpty() || !seen.add(name)) continue
            val count = c.optInt("count", 0)
            val muted = c.optBoolean("muted", false)
            val id = ids.optString(name, "")
            val cb = CheckBox(this).apply {
                text = name +
                    (if (count > 0) "  (" + count + (if (muted) ", тихий" else "") + ")" else "") +
                    (if (id.isNotEmpty()) "  id " + id else "")
                textSize = 12f
                isChecked = !modeAll && current.contains(name)
                isEnabled = !modeAll
            }
            checks.add(name to cb)
            box.addView(cb)
        }
        all.setOnCheckedChangeListener { _, checked ->
            checks.forEach { (_, cb) -> cb.isEnabled = !checked }
        }

        AlertDialog.Builder(this)
            .setTitle("Какие чаты читать")
            .setView(ScrollView(this).apply { addView(box) })
            .setPositiveButton("Сохранить") { _, _ ->
                val prefs = getSharedPreferences(Prefs.NAME, Context.MODE_PRIVATE)
                if (all.isChecked) {
                    prefs.edit().putString(Prefs.KEY_WATCH_MODE, "all").apply()
                } else {
                    val chosen = checks.filter { it.second.isChecked }.map { it.first }.toSet()
                    prefs.edit().putString(Prefs.KEY_WATCH_MODE, "list").apply()
                    Prefs.saveWatchNames(this, chosen)
                }
                // Текущие счётчики запоминаем как есть: смена настроек не должна
                // вываливать пачку уведомлений про старые непрочитанные.
                val fresh = JSONObject()
                for (i in 0 until chats.length()) {
                    val c = chats.optJSONObject(i) ?: continue
                    val name = c.optString("name", "").trim()
                    val count = c.optInt("count", 0)
                    if (name.isNotEmpty() && count > 0) fresh.put(name, count)
                }
                prefs.edit().putString(Prefs.KEY_UNREAD_MAP, fresh.toString()).apply()
                onClose()
                toast("Сохранено")
            }
            .setNegativeButton("Отмена", null)
            .create().also { showDark(it) }
    }

    /** Открываем скрытые настройки MIUI: их нет в обычном меню. */
    private fun showMiui() {
        val box = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16), dp(4), dp(16), dp(6))
        }
        box.addView(TextView(this).apply {
            text = "Включите всё, что относится к пересылке: без этого MIUI будет глушить приложение."
            textSize = 11f
            setTextColor(dim())
            setPadding(dp(6), dp(4), dp(6), dp(10))
        })

        val items = listOf(
            "Автозапуск" to "autostart",
            "Экономия батареи" to "battery",
            "Разрешения приложения" to "permissions",
            "Детали приложения" to "app"
        )
        items.forEach { pair ->
            box.addView(TextView(this).apply {
                text = pair.first
                textSize = 14f
                setTextColor(text())
                setPadding(dp(6), dp(14), dp(6), dp(14))
                setOnClickListener {
                    closePanel()
                    openMiui(pair.second)
                }
            })
            box.addView(divider())
        }

        AlertDialog.Builder(this)
            .setTitle("Настройки MIUI")
            .setView(ScrollView(this).apply { addView(box) })
            .setPositiveButton("Закрыть", null)
            .create().also { showDark(it) }
    }

    private fun openMiui(which: String) {
        val candidates = when (which) {
            "autostart" -> listOf(
                "com.miui.securitycenter/com.miui.permcenter.autostart.AutoStartManagementActivity"
            )
            "battery" -> listOf(
                "com.miui.powerkeeper/.ui.HiddenAppsConfigActivity",
                "com.miui.securitycenter/com.miui.powercenter.PowerSettings"
            )
            "permissions" -> listOf(
                "com.miui.securitycenter/com.miui.permcenter.permissions.PermissionsEditorActivity"
            )
            else -> emptyList()
        }

        for (c in candidates) {
            try {
                val i = Intent().apply {
                    setClassName(c.substringBefore("/"), c.substringAfter("/").trimStart('.'))
                    if (which == "permissions") putExtra("extra_pkgname", packageName)
                }
                startActivity(i)
                return
            } catch (e: Exception) {
            }
        }

        // если прошивка не MIUI или экран переименован - открываем обычные детали
        try {
            startActivity(
                Intent(
                    android.provider.Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                    android.net.Uri.parse("package:" + packageName)
                )
            )
        } catch (e: Exception) {
            toast("Не удалось открыть настройки")
        }
    }

    /**
     * Тик принёс список чатов со счётчиками непрочитанных. Сравниваем с тем,
     * что видели в прошлый раз, и сообщаем только про рост.
     *
     * Настройки: все чаты или только выбранные, считать ли заглушённые.
     * Прочитанные чаты (счётчик 0) забываем, иначе следующее сообщение в них
     * не всплывёт.
     */
    private fun processUnread(raw: String?) {
        val s = try {
            JSONTokener(raw ?: "").nextValue() as? String
        } catch (e: Exception) {
            null
        } ?: return
        val o = try {
            JSONObject(s)
        } catch (e: Exception) {
            return
        }
        val arr = o.optJSONArray("chats") ?: return
        // Список не отрисован (например, открыт диалог) - ничего не трогаем,
        // иначе решим, что все чаты прочитаны, и потом пришлём всё заново.
        if (arr.length() == 0) return

        val seen = Prefs.unreadMap(this)
        val mode = Prefs.watchMode(this)
        val names = Prefs.watchNames(this)
        val withMuted = Prefs.watchMuted(this)
        val ids = Prefs.chatIds(this)

        val keep = JSONObject()
        val fresh = StringBuilder()
        var changed = 0
        // Первый снимок после установки - только запоминаем счётчики, иначе
        // прилетит пачка уведомлений про всё, что накопилось до этого.
        val prefs = getSharedPreferences(Prefs.NAME, Context.MODE_PRIVATE)
        val firstSnapshot = !prefs.contains(Prefs.KEY_UNREAD_MAP)

        for (i in 0 until arr.length()) {
            val c = arr.optJSONObject(i) ?: continue
            val name = c.optString("name", "").trim()
            val count = c.optInt("count", 0)
            if (name.isEmpty() || count <= 0) continue

            keep.put(name, count)
            if (c.optBoolean("muted", false) && !withMuted) continue
            if (mode == "list" && !names.contains(name)) continue
            if (count <= seen.optInt(name, 0)) continue

            changed++
            if (fresh.length < 600) {
                fresh.append("\n- ").append(name)
                val id = ids.optString(name, "")
                if (id.isNotEmpty()) fresh.append(" (").append(id).append(")")
                fresh.append(": ").append(count)
            }
        }

        prefs.edit().putString(Prefs.KEY_UNREAD_MAP, keep.toString()).apply()
        if (firstSnapshot) return
        if (changed > 0) Tg.send(this, "MAX: новые сообщения" + fresh)
    }

    /** Просим систему не оптимизировать батарею: иначе MIUI душит процесс. */
    private fun askBattery() {
        try {
            val pm = getSystemService(Context.POWER_SERVICE) as PowerManager
            if (pm.isIgnoringBatteryOptimizations(packageName)) return
            val prefs = getSharedPreferences(Prefs.NAME, Context.MODE_PRIVATE)
            if (prefs.getBoolean("asked_battery", false)) return
            prefs.edit().putBoolean("asked_battery", true).apply()
            startActivity(
                Intent(
                    android.provider.Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS,
                    android.net.Uri.parse("package:" + packageName)
                )
            )
        } catch (e: Exception) {
        }
    }

    /** Право "поверх других приложений" - единственный способ поднимать окно из фона. */
    private fun askOverlay() {
        try {
            if (android.provider.Settings.canDrawOverlays(this)) return
            val prefs = getSharedPreferences(Prefs.NAME, Context.MODE_PRIVATE)
            if (prefs.getBoolean("asked_overlay", false)) return
            prefs.edit().putBoolean("asked_overlay", true).apply()
            startActivity(
                Intent(
                    android.provider.Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                    android.net.Uri.parse("package:" + packageName)
                )
            )
        } catch (e: Exception) {
        }
    }

    private fun isHere(id: String): Boolean = id.isNotEmpty() && currentUrl.endsWith("/" + id)

    private fun grabId() {
        web.evaluateJavascript(GRAB_JS) { raw ->
            val s = try {
                JSONTokener(raw).nextValue() as? String
            } catch (e: Exception) {
                null
            } ?: raw

            val parts = s.split("|", limit = 2)
            val id = parts.getOrNull(0)?.trim() ?: ""
            val title = parts.getOrNull(1)?.trim() ?: ""

            runOnUiThread {
                if (id.isEmpty() || id == "-") {
                    log.text = "Откройте нужный чат в MAX и нажмите \"ID\" ещё раз"
                } else {
                    chatId = id
                    getSharedPreferences(Prefs.NAME, Context.MODE_PRIVATE)
                        .edit().putString(Prefs.KEY_CHAT, id).apply()
                    val cm = getSystemService(Context.CLIPBOARD_SERVICE) as android.content.ClipboardManager
                    cm.setPrimaryClip(android.content.ClipData.newPlainText("chat_id", id))
                    log.text = "ID чата: " + id + if (title.isNotEmpty()) " · " + title else ""
                    refreshHealth()
                }
            }
        }
    }

    private fun showRules() {
        val list = Rules.all(this)
        val box = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(12), dp(4), dp(12), dp(4))
            setBackgroundColor(panel())
        }

        box.addView(TextView(this).apply {
            text = "Сверху вниз. Первое совпадение выигрывает."
            textSize = 11f
            setTextColor(dim())
            setPadding(dp(6), dp(2), dp(6), dp(10))
        })

        if (list.isEmpty()) {
            box.addView(TextView(this).apply {
                text = "Правил нет. Пока их нет, SMS никуда не пересылаются."
                textSize = 12f
                setTextColor(dim())
                setPadding(dp(6), dp(6), dp(6), dp(16))
            })
        }

        list.forEach { r ->
            val col = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
            val nameForCheck = r.chatName.ifEmpty { Prefs.chatNameById(this, r.chat) }
            col.addView(TextView(this).apply {
                text = r.name
                textSize = 14f
                setTextColor(text())
            })
            col.addView(TextView(this).apply {
                text = "чат " + r.chat +
                    (if (nameForCheck.isNotEmpty()) "  ·  " + nameForCheck else "") +
                    (if (r.tg) "  ·  в TG" else "") +
                    (if (r.from.isNotEmpty()) "  ·  от " + r.from else "") +
                    (if (r.text.isNotEmpty()) "  ·  " + r.text else "")
                textSize = 11f
                setTextColor(dim())
                setPadding(0, dp(2), 0, 0)
            })

            val row = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setPadding(dp(6), dp(12), dp(6), dp(12))
                setOnClickListener { editRule(r) }
            }
            row.addView(col, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
            row.addView(TextView(this).apply {
                text = "\u2715"
                textSize = 16f
                setTextColor(dim())
                setPadding(dp(12), dp(4), dp(6), dp(4))
                setOnClickListener { removeRule(r) }
            })
            box.addView(row)
            box.addView(divider())
        }

        rulesDialog = AlertDialog.Builder(this)
            .setTitle("Куда пересылать")
            .setView(ScrollView(this).apply { addView(box) })
            .setPositiveButton("Добавить") { _, _ -> editRule(null) }
            .setNegativeButton("Закрыть", null)
            .create()
            .also { showDark(it) }
    }
    private fun editDefault() {
        rulesDialog?.dismiss()

        val box = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(20), dp(8), dp(20), 0)
        }

        fun label(t: String) {
            box.addView(TextView(this).apply {
                text = t
                textSize = 11f
                setTextColor(Color.DKGRAY)
                setPadding(0, dp(8), 0, 0)
            })
        }

        val chatIn = EditText(this).apply {
            setText(chatId)
            hint = "ID чата, 0 = Избранное"
            inputType = InputType.TYPE_CLASS_NUMBER
        }
        val fromIn = EditText(this).apply {
            setText(Prefs.filterFrom(this@MainActivity))
            hint = "часть номера или пусто (все)"
        }
        val textIn = EditText(this).apply {
            setText(Prefs.filterText(this@MainActivity))
            hint = "фрагмент текста или пусто (любой)"
        }

        label("Чат по умолчанию")
        box.addView(chatIn)
        label("Отправитель содержит")
        box.addView(fromIn)
        label("Текст содержит")
        box.addView(textIn)

        AlertDialog.Builder(this)
            .setTitle("По умолчанию")
            .setView(ScrollView(this).apply { addView(box) })
            .setPositiveButton("Сохранить") { _, _ ->
                val newId = chatIn.text.toString().trim()
                chatId = newId
                getSharedPreferences(Prefs.NAME, Context.MODE_PRIVATE).edit()
                    .putString(Prefs.KEY_CHAT, newId)
                    .putString(Prefs.KEY_FROM, fromIn.text.toString().trim())
                    .putString(Prefs.KEY_TEXT, textIn.text.toString().trim())
                    .apply()
                log.text = "Вид сохранён"
                refreshHealth()
                if (newId.isEmpty()) web.loadUrl(HOME) else if (!isHere(newId)) openChat(newId) else drain()
                showRules()
            }
            .setNegativeButton("Отмена") { _, _ -> showRules() }
            .create().also { showDark(it) }
    }

    private fun removeRule(r: Rule) {
        val list = Rules.all(this).toMutableList()
        list.removeAll { it.name == r.name && it.chat == r.chat && it.from == r.from && it.text == r.text }
        Rules.save(this, list)
        rulesDialog?.dismiss()
        showRules()
    }

    private fun editRule(existing: Rule?) {
        rulesDialog?.dismiss()

        val box = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(20), dp(8), dp(20), 0)
        }

        fun label(t: String) {
            box.addView(TextView(this).apply {
                text = t
                textSize = 11f
                setTextColor(Color.DKGRAY)
                setPadding(0, dp(8), 0, 0)
            })
        }

        val nameIn = EditText(this).apply {
            setText(existing?.name ?: "")
            hint = "например Госуслуги"
        }
        val chatIn = EditText(this).apply {
            setText(existing?.chat ?: "")
            hint = "ID чата"
            inputType = InputType.TYPE_CLASS_NUMBER
        }
        val chatNameIn = EditText(this).apply {
            val known = existing?.chatName?.ifEmpty {
                Prefs.chatNameById(this@MainActivity, existing?.chat ?: "")
            } ?: ""
            setText(known)
            hint = "например Планета Связи"
        }
        val fromIn = EditText(this).apply {
            setText(existing?.from ?: "")
            hint = "часть номера или пусто"
        }
        val textIn = EditText(this).apply {
            setText(existing?.text ?: "")
            hint = "фрагмент текста или пусто"
        }

        label("Название")
        box.addView(nameIn)
        label("ID чата - или нажмите \"ID\", чтобы взять из открытого чата")
        val chatRow = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        chatRow.addView(chatIn, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        chatRow.addView(btn("ID") {
            web.evaluateJavascript(GRAB_JS) { raw ->
                val s = try {
                    JSONTokener(raw).nextValue() as? String
                } catch (e: Exception) {
                    null
                } ?: raw
                val got = s.split("|", limit = 2).getOrNull(0)?.trim() ?: ""
                val gotTitle = (s.split("|", limit = 2).getOrNull(1) ?: "")
                    .trim().removePrefix("Окно чата с ").trim()
                runOnUiThread {
                    if (got.isEmpty() || got == "-") {
                        toast("Откройте нужный чат в MAX")
                    } else {
                        chatIn.setText(got)
                        chatNameIn.setText(gotTitle)
                        toast("Взял ID: " + got + if (gotTitle.isNotEmpty()) " · " + gotTitle else "")
                    }
                }
            }
        }, LinearLayout.LayoutParams(dp(72), ViewGroup.LayoutParams.WRAP_CONTENT))
        box.addView(chatRow)
        label("Название чата в MAX - сверяется с шапкой перед отправкой")
        box.addView(chatNameIn)
        label("Отправитель содержит")
        box.addView(fromIn)
        label("Текст содержит")
        box.addView(textIn)
        val tgCopy = CheckBox(this).apply {
            text = "Отправлять так же в Telegram"
            textSize = 13f
            isChecked = existing?.tg ?: false
        }
        box.addView(tgCopy)
        box.addView(TextView(this).apply {
            text = "Копия уйдёт в Telegram сразу при получении SMS, даже если MAX не отправит. Переслать в MAX можно вручную."
            textSize = 10f
            setTextColor(Color.GRAY)
            setPadding(0, 0, 0, dp(4))
        })

        AlertDialog.Builder(this)
            .setTitle(if (existing == null) "Новое правило" else "Правило")
            .setView(ScrollView(this).apply { addView(box) })
            .setPositiveButton("Сохранить") { _, _ ->
                val chat = chatIn.text.toString().trim()
                val chatName = chatNameIn.text.toString().trim()
                if (chat.isEmpty()) {
                    toast("Укажите ID чата")
                } else if (chatName.isEmpty()) {
                    toast("Укажите название чата - без него отправка не пойдёт")
                } else {
                    val list = Rules.all(this).toMutableList()
                    val rule = Rule(
                        name = nameIn.text.toString().trim().ifEmpty { "Правило" },
                        from = fromIn.text.toString().trim(),
                        text = textIn.text.toString().trim(),
                        chat = chat,
                        chatName = chatName,
                        tg = tgCopy.isChecked
                    )
                    if (existing == null) {
                        list.add(rule)
                    } else {
                        val i = list.indexOfFirst {
                            it.name == existing.name && it.chat == existing.chat &&
                                it.from == existing.from && it.text == existing.text
                        }
                        if (i >= 0) list[i] = rule else list.add(rule)
                    }
                    Rules.save(this, list)
                    log.text = "Правило сохранено: " + rule.name
                    refreshHealth()
                }
                showRules()
            }
            .setNegativeButton("Отмена") { _, _ -> showRules() }
            .create().also { showDark(it) }
    }

    private fun showJournal() {
        val items = Journal.all(this)
        val body = if (items.isEmpty()) "Пока пусто." else items.reversed().take(80).joinToString("\n")

        val tv = TextView(this).apply {
            text = body
            textSize = 10f
            setTextColor(Color.parseColor("#222222"))
            setPadding(dp(12), dp(8), dp(12), dp(8))
            setTextIsSelectable(true)
        }

        AlertDialog.Builder(this)
            .setTitle("Журнал (новые сверху)")
            .setView(ScrollView(this).apply { addView(tv) })
            .setPositiveButton("Закрыть", null)
            .setNeutralButton("Очистить") { _, _ ->
                getSharedPreferences("journal", Context.MODE_PRIVATE).edit().clear().apply()
                log.text = "Журнал очищен"
            }
            .create().also { showDark(it) }
    }

    private fun showSettings() {
        val box = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(20), dp(8), dp(20), 0)
        }

        fun label(t: String) {
            box.addView(TextView(this).apply {
                text = t
                textSize = 11f
                setTextColor(Color.DKGRAY)
                setPadding(0, dp(8), 0, 0)
            })
        }

        val cbFrom = CheckBox(this).apply {
            text = "Добавлять строку \"SMS от ...\""
            isChecked = Prefs.showFrom(this@MainActivity)
        }
        val cbTime = CheckBox(this).apply {
            text = "Добавлять время"
            isChecked = Prefs.showTime(this@MainActivity)
        }
        val prefixIn = EditText(this).apply {
            setText(Prefs.prefix(this@MainActivity))
            hint = "первая строка, необязательно"
        }
        val cbScreen = CheckBox(this).apply {
            text = "Не гасить экран (надёжнее для киоска)"
            isChecked = Prefs.keepScreen(this@MainActivity)
        }

        box.addView(TextView(this).apply {
            text = "Куда пересылать - в \"Правилах\". Здесь только внешний вид сообщения."
            textSize = 10f
            setTextColor(Color.GRAY)
            setPadding(0, dp(4), 0, dp(8))
        })
        box.addView(cbFrom)
        box.addView(cbTime)
        box.addView(prefixIn)
        box.addView(cbScreen)

        box.addView(TextView(this).apply {
            text = "Снимите обе галки - уйдёт только текст SMS."
            textSize = 10f
            setTextColor(Color.GRAY)
            setPadding(0, dp(6), 0, 0)
        })

        AlertDialog.Builder(this)
            .setTitle("Как выглядит сообщение")
            .setView(ScrollView(this).apply { addView(box) })
            .setPositiveButton("Сохранить") { _, _ ->
                getSharedPreferences(Prefs.NAME, Context.MODE_PRIVATE).edit()
                    .putBoolean(Prefs.KEY_SHOW_FROM, cbFrom.isChecked)
                    .putBoolean(Prefs.KEY_SHOW_TIME, cbTime.isChecked)
                    .putString(Prefs.KEY_PREFIX, prefixIn.text.toString())
                    .putBoolean(Prefs.KEY_KEEP_SCREEN, cbScreen.isChecked)
                    .apply()
                applyScreenMode()
                log.text = "Вид сохранён"
            }
            .setNegativeButton("Отмена", null)
            .create().also { showDark(it) }
    }

    /** Открыть список чатов: дальше SEND_JS сам находит нужный чат по названию. */
    private fun openChatHome() {
        web.loadUrl(HOME)
    }

    /**
     * Прямой адрес web.max.ru/<id> MAX сейчас сбрасывает на список чатов,
     * поэтому для отправки он не используется (оставлен для старого меню).
     */
    private fun openChat(id: String) {
        web.loadUrl("https://web.max.ru/" + id)
    }

    private fun sameTitle(a: String, b: String): Boolean {
        val na = a.replace(Regex("\\s+"), " ").trim()
        val nb = b.replace(Regex("\\s+"), " ").trim()
        return na.equals(nb, ignoreCase = true)
    }

    private fun drain() {
        if (busy) {
            // Сторож: если ответ из браузера не пришёл, не висим вечно.
            if (System.currentTimeMillis() - busySince > 90_000L) {
                Log.w(TAG, "watchdog: отправка зависла, повторяю")
                // Гасим старую попытку в странице, иначе она допишет текст поверх новой.
                web.evaluateJavascript("window.__seq = (window.__seq || 0) + 1;", null)
                busy = false
                pendingFromQueue = null
                pendingBody = null
                retryAfter = System.currentTimeMillis() + 5_000L
            }
            return
        }
        if (System.currentTimeMillis() < retryAfter) return
        val items = Queue.all(this)
        if (items.isEmpty()) {
            Log.i(TAG, "drain: очередь пуста")
            sleepAgain()
            return
        }

        val first = items.first()
        val target = first.chat.ifEmpty { chatId }

        if (target.isEmpty()) {
            log.text = "Чат не задан: откройте чат в MAX и нажмите \"ID\""
            return
        }

        val wantTitle = first.chatName.ifEmpty { Prefs.chatNameById(this, target) }
        if (wantTitle.isEmpty()) {
            // Без названия нельзя проверить, тот ли чат открыт - не отправляем.
            retryAfter = System.currentTimeMillis() + 300_000L
            log.text = "Не знаю название чата " + target + ": откройте его и нажмите \"ID\""
            Log.w(TAG, "drain: нет названия чата " + target + ", не отправляю")
            Journal.add(this, "ОШИБКА чат", first.from, "неизвестно название чата " + target)
            return
        }

        busy = true
        busySince = System.currentTimeMillis()
        pendingFromQueue = first
        pendingBody = format(first)
        sendingChat = target
        sendingTitle = wantTitle
        Log.i(TAG, "drain: беру SMS от " + first.from + " -> чат " + target + " (" + wantTitle + ")")

        // Уже открыт именно этот чат (id и название в шапке совпадают) - шлём сразу.
        // Иначе идём в список: SEND_JS найдёт строку с названием, кликнет её
        // и ещё раз проверит заголовок и адрес перед вставкой.
        if (hereId == target && hereTitle.isNotEmpty() && sameTitle(hereTitle, wantTitle)) {
            log.text = "Отправляю в " + hereTitle + "..."
            injectNow()
        } else {
            log.text = "Открываю чат " + wantTitle + "..."
            openChatHome()
        }
    }

    private fun selfTest() {
        if (busy) {
            toast("Занято")
            return
        }
        busy = true
        busySince = System.currentTimeMillis()
        pendingFromQueue = null
        pendingBody = "ТЕСТ SMS→MAX " + System.currentTimeMillis()
        sendingChat = SAVED_ID
        sendingTitle = "Избранное"
        retryAfter = 0L
        log.text = "Тест..."
        if (hereId == SAVED_ID && sameTitle(hereTitle, sendingTitle)) injectNow() else openChatHome()
    }

    private fun injectNow() {
        val body = pendingBody ?: return
        pendingBody = null
        Log.i(TAG, "injectNow: вставляю " + body.length + " символов")
        val js = SEND_JS
            .replace("__BRIDGE__", BRIDGE)
            .replace("__TITLE__", escape(sendingTitle))
            .replace("__ID__", escape(sendingChat))
            .replace("__TEXT__", escape(body))
        web.evaluateJavascript(js, null)
    }

    private fun format(s: PendingSms): String {
        val sb = StringBuilder()
        val prefix = Prefs.prefix(this)
        if (prefix.isNotEmpty()) sb.append(prefix).append("\n")
        if (Prefs.showFrom(this)) sb.append("SMS от ").append(s.from).append("\n")
        if (Prefs.showTime(this)) sb.append(TIME_FMT.format(Date(s.receivedAt))).append("\n")
        sb.append(s.text)
        return sb.toString()
    }

    private fun onBridgeResult(payload: String) {
        val o = try {
            JSONObject(payload)
        } catch (e: Exception) {
            busy = false
            return
        }

        val ok = o.optBoolean("ok", false)
        val stage = o.optString("stage")
        val reason = o.optString("reason")
        val item = pendingFromQueue
        Log.i(TAG, "bridge: ok=" + ok + " stage=" + stage + " reason=" + reason)

        if (ok) {
            retryAfter = 0L
            if (item != null) {
                Queue.remove(this, item)
                Journal.add(this, "ОТПРАВЛЕНО", item.from, item.text)
                val chatName = if (hereId == item.chat && hereTitle.isNotEmpty()) hereTitle else item.chat
                Tg.send(
                    this,
                    "SMS отправлено в MAX\n" + TIME_FMT.format(Date(item.receivedAt)) +
                        "\nОт: " + item.from + "\nЧат: " + chatName + "\n\n" + item.text
                )
            }
            getSharedPreferences(Prefs.NAME, Context.MODE_PRIVATE)
                .edit().putLong(Prefs.KEY_LAST_SENT, System.currentTimeMillis()).apply()
            log.text = if (item != null) "Доставлено (от " + item.from + ")" else "Доставлено (тест)"
        } else {
            if (item != null) {
                Queue.markAttempt(this, item)
                Journal.add(this, "ОШИБКА " + stage, item.from, reason)
            }
            log.text = "Сбой [" + stage + "]: " + reason
            if (item != null && item.attempts + 1 >= MAX_ATTEMPTS) {
                toast("SMS от " + item.from + " не ушло - проверьте телефон")
            }
            // Не долбим MAX каждые 30 секунд: после ошибки даём паузу.
            // При несовпадении названия чата пауза длиннее - само не исправится.
            val next = (item?.attempts ?: 0) + 1
            retryAfter = System.currentTimeMillis() + when {
                stage == "chat" -> 300_000L
                next >= 3 -> 300_000L
                else -> 15_000L * next
            }
        }

        pendingFromQueue = null
        busy = false
        refreshHealth()

        web.postDelayed({
            drain()
            if (Queue.all(this).isEmpty()) {
                sleepAgain()
                // После успешной отправки возвращаемся на список чатов:
                // так киоск стоит в нейтральном состоянии и не "залипает" в диалоге.
                if (ok) web.loadUrl(HOME)
            }
        }, if (ok) 500L else 0L)
    }

    private fun probe() {
        web.evaluateJavascript(PROBE_JS) { raw ->
            runOnUiThread {
                log.text = (raw ?: "(пусто)")
            }
        }
    }

    inner class Bridge {
        @JavascriptInterface
        fun onResult(payload: String) {
            runOnUiThread { onBridgeResult(payload) }
        }

        /** Прилетает из страницы: "путь|название чата". */
        @JavascriptInterface
        fun onHere(data: String) {
            val p = data.split("|", limit = 2)
            val id = (p.getOrNull(0) ?: "").trim().trim('/')
            val title = (p.getOrNull(1) ?: "").trim().removePrefix("Окно чата с ")
            if (id == hereId && title == hereTitle) return
            hereId = id
            hereTitle = title
            Prefs.rememberChatId(this@MainActivity, title, id)
            runOnUiThread { refreshHealth() }
        }
    }

    private fun btn(title: String, onClick: () -> Unit) =
        Button(this).apply {
            text = title
            textSize = 9f
            minWidth = 0
            minimumWidth = 0
            setPadding(2, 0, 2, 0)
            setOnClickListener { onClick() }
        }

    private fun askPermissions() {
        val need = mutableListOf<String>()
        if (checkSelfPermission(Manifest.permission.RECEIVE_SMS) != PackageManager.PERMISSION_GRANTED) {
            need.add(Manifest.permission.RECEIVE_SMS)
        }
        if (checkSelfPermission(Manifest.permission.READ_SMS) != PackageManager.PERMISSION_GRANTED) {
            need.add(Manifest.permission.READ_SMS)
        }
        if (Build.VERSION.SDK_INT >= 33 &&
            checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) {
            need.add(Manifest.permission.POST_NOTIFICATIONS)
        }
        if (need.isNotEmpty()) requestPermissions(need.toTypedArray(), 1)
    }

    private fun escape(s: String): String = s
        .replace("\\", "\\\\")
        .replace("'", "\\'")
        .replace("\n", "\\n")
        .replace("\r", "")

    private fun dp(v: Int): Int = (v * resources.displayMetrics.density).toInt()

    private fun toast(m: String) = Toast.makeText(this, m, Toast.LENGTH_SHORT).show()

    companion object {
        @Volatile
        var current: MainActivity? = null

        private const val HOME = "https://web.max.ru/"
        private const val SAVED_ID = "0"
        private const val MAX_ATTEMPTS = 3

        private val TIME_FMT = SimpleDateFormat("HH:mm dd.MM", Locale.getDefault())

        private const val BRIDGE = "AndroidBridge"
        private const val TAG = "smsmax"
        private const val PANEL_W = 258

        private val OK = Color.parseColor("#2ecc71")
        private val ERR = Color.parseColor("#e74c3c")
        private val ACCENT = Color.parseColor("#00a7ff")
        private const val DESKTOP_UA =
            "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 " +
                "(KHTML, like Gecko) Chrome/124.0.0.0 Safari/537.36"

        private val GRAB_JS = """
            (function(){
              var p = location.pathname.replace(/^\/+/, '');
              var h2 = document.querySelector('h2');
              var t = h2 ? (h2.textContent||'').trim() : '';
              return (p || '-') + '|' + t;
            })()
        """.trimIndent()

        /** Возвращает "id|название" текущего открытого чата. */
        private val HERE_JS = """
            (function(){
              var p = location.pathname.replace(/^\/+/, '');
              var h2 = document.querySelector('h2');
              var t = h2 ? (h2.textContent||'').trim() : '';
              return p + '|' + t;
            })()
        """.trimIndent()

        /** Сообщает в приложение, что пользователь переключил чат. */
        private val NAV_JS = """
            (function(){
              if (window.__navHooked) return;
              window.__navHooked = true;
              function send(){
                try {
                  var h2 = document.querySelector('h2');
                  var t = h2 ? (h2.textContent||'').trim() : '';
                  window.AndroidBridge.onHere(location.pathname + '|' + t);
                } catch(e) {}
              }
              var ps = history.pushState;
              history.pushState = function(){ ps.apply(this, arguments); setTimeout(send, 400); };
              var rs = history.replaceState;
              history.replaceState = function(){ rs.apply(this, arguments); setTimeout(send, 400); };
              window.addEventListener('popstate', function(){ setTimeout(send, 400); });
              setInterval(send, 2000);
            })();
        """.trimIndent()

        /** Состояние страницы: есть ли редактор и не экран ли это входа. */
        private val TICK_JS = """
            (function(){
              var ed = document.querySelector('[data-lexical-editor="true"]');
              var b = document.body ? document.body.innerText : '';
              var login = location.pathname.indexOf('login') >= 0 ||
                          b.indexOf('Войдите в MAX') >= 0 ||
                          b.indexOf('Войти по номеру телефона') >= 0;
              var title = document.title || '';
              var m = title.match(/(\d+)\s*непрочитан/);
              var unread = m ? parseInt(m[1], 10) : (title.indexOf('непрочитан') >= 0 ? 1 : 0);
              return JSON.stringify({ editor: !!ed, login: login, unread: unread });
            })()
        """.trimIndent()

        /**
         * Список чатов из боковой панели: название, счётчик непрочитанных,
         * заглушён ли чат. Разметка MAX проверена на живом сайте (декабрь 2026):
         * строка - button.cell, внутри h3 с названием и span.counter со счётчиком.
         * У тихих чатов класс counter--mute, у обычных - counter--themed.
         * Цвет оставлен запасным признаком: если классы переименуют, он спасёт.
         */
        private val CHATS_JS = """
            (function(){
              var out = [];
              var names = document.querySelectorAll('h3');
              for (var i = 0; i < names.length; i++) {
                var el = names[i];
                var row = el.closest('button') || el.closest('li') || el.parentElement;
                if (!row) continue;
                var name = (el.textContent || '').trim();
                if (!name) continue;
                var c = row.querySelector('.counter');
                var count = 0, muted = false;
                if (c) {
                  var t = (c.textContent || '').trim();
                  var m = t.match(/\d+/);
                  count = m ? parseInt(m[0], 10) : 1;
                  muted = (c.className || '').indexOf('counter--mute') >= 0;
                  if (!muted) {
                    var bg = getComputedStyle(c).backgroundColor || '';
                    var mm = bg.match(/rgba?\((\d+),\s*(\d+),\s*(\d+)/);
                    if (mm) {
                      var r = +mm[1], g = +mm[2], b = +mm[3];
                      if (Math.max(r, g, b) - Math.min(r, g, b) < 25) muted = true;
                    }
                  }
                }
                out.push({ name: name, count: count, muted: muted });
              }
              return JSON.stringify({ rows: names.length, chats: out });
            })()
        """.trimIndent()

        private val SEND_JS = """
            (function(){
              var B = window.__BRIDGE__;
              function done(o){ try { B.onResult(JSON.stringify(o)); } catch(e){} }

              var MSGTEXT = '__TEXT__';
              var WANT_TITLE = '__TITLE__';
              var WANT_ID = '__ID__';
              var SEQ = (window.__seq || 0) + 1;
              window.__seq = SEQ;
              function alive(){ return window.__seq === SEQ; }

              function norm(s){ return (s || '').replace(/\s+/g, ' ').trim(); }
              function chatTitle(){
                var h = document.querySelector('h2');
                if (!h) return '';
                var t = (h.textContent || '').trim();
                var p = 'Окно чата с ';
                if (t.indexOf(p) === 0) t = t.substring(p.length);
                return norm(t);
              }
              function pathId(){
                return decodeURIComponent(location.pathname.replace(/^\/+/, '').replace(/\/+$/, ''));
              }
              function isList(){
                var h = document.querySelector('h2');
                return !!h && norm(h.textContent) === 'Чаты';
              }
              function findRow(name){
                var hs = document.querySelectorAll('h3');
                var want = norm(name);
                for (var i = 0; i < hs.length; i++) {
                  if (norm(hs[i].textContent) === want) {
                    var e = hs[i];
                    return e.closest('button') || e.closest('a') || e.closest('li') || e.parentElement;
                  }
                }
                return null;
              }
              // Проверяем и id в адресе, и НАЗВАНИЕ чата в шапке. Если MAX
              // открыл не тот чат - текст не вставляем и не жмём "Отправить".
              function wrongChat(){
                if (WANT_TITLE && chatTitle() !== norm(WANT_TITLE)) {
                  return 'открыт другой чат: "' + chatTitle() + '" (нужен "' + norm(WANT_TITLE) + '")';
                }
                if (WANT_ID && pathId() !== WANT_ID) {
                  return 'адрес чата ' + (pathId() || '(нет)') + ' не совпадает с ' + WANT_ID;
                }
                return '';
              }

              // Поле чистим перед вставкой: иначе текст копится с прошлой попытки.
              function clearEd(ed){
                ed.focus();
                try {
                  var sel = window.getSelection();
                  var r = document.createRange();
                  r.selectNodeContents(ed);
                  sel.removeAllRanges();
                  sel.addRange(r);
                  document.execCommand('delete');
                } catch(e) {}
              }

              function paste(ed){
                try {
                  var dt = new DataTransfer();
                  dt.setData('text/plain', MSGTEXT);
                  ed.dispatchEvent(new ClipboardEvent('paste', {clipboardData: dt, bubbles:true, cancelable:true}));
                } catch(e) {}
              }

              function insert(ed){
                var bad = wrongChat();
                if (bad) { done({stage:'chat', ok:false, reason:bad}); return; }
                clearEd(ed);
                paste(ed);
                setTimeout(function(){
                  if(!alive()) return;
                  bad = wrongChat();
                  if (bad) { done({stage:'chat', ok:false, reason:bad}); return; }
                  var btn = document.querySelector('[aria-label="Отправить сообщение"]');
                  if(!btn){ done({stage:'button', ok:false, reason:'кнопка отправки не появилась'}); return; }
                  btn.click();
                  setTimeout(function(){
                    if(!alive()) return;
                    var empty = (ed.innerText||'').trim().length === 0;
                    done({stage:'done', ok:empty, reason: empty ? '' : 'поле не очистилось'});
                  }, 1200);
                }, 800);
              }

              var tries = 0;
              var LIMIT = 140; // ~35 с: список MAX на этом телефоне грузится до ~10 с
              var clickedAt = 0;
              var clicks = 0;

              function step(){
                if(!alive()) return;
                var ed = document.querySelector('[data-lexical-editor="true"]');
                if(ed){
                  var bad = wrongChat();
                  if(bad){ done({stage:'chat', ok:false, reason:bad}); return; }
                  insert(ed); return;
                }

                if(isList()){
                  // MAX сейчас сбрасывает прямой адрес чата на список. Поэтому
                  // открываем чат кликом по строке с нужным названием, а не по URL.
                  if(!clickedAt || (clicks < 2 && Date.now() - clickedAt > 8000)){
                    var row = findRow(WANT_TITLE);
                    if(row){
                      clickedAt = Date.now();
                      clicks++;
                      try { row.click(); } catch(e) {}
                    }
                  }
                  if(clicks >= 2 && clickedAt && Date.now() - clickedAt > 12000){
                    done({stage:'chat', ok:false, reason:'чат "' + norm(WANT_TITLE) + '" не открылся из списка'});
                    return;
                  }
                }

                if(++tries > LIMIT){
                  var where = isList() ? 'список чатов' : (chatTitle() || 'страница без чата');
                  done({stage:'editor', ok:false, reason:'поле ввода не появилось за 35 с (' + where + ')'});
                  return;
                }
                setTimeout(step, 250);
              }

              step();
            })();
        """.trimIndent()

        private val PROBE_JS = """
            (function(){
              var ed = document.querySelector('[data-lexical-editor="true"]');
              var h2 = document.querySelector('h2');
              var btn = document.querySelector('[aria-label="Отправить сообщение"]');
              return JSON.stringify({
                url: location.href,
                title: h2 ? h2.textContent.trim() : '(нет h2)',
                editor: !!ed,
                editorText: ed ? ed.innerText.slice(0,60) : '',
                sendButton: !!btn
              });
            })();
        """.trimIndent()
    }
}

// ---------------- сервис и автозапуск ----------------

class ForwardService : Service() {

    override fun onCreate() {
        super.onCreate()
        goForeground()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        goForeground()
        return START_STICKY
    }

    override fun onBind(intent: Intent?): IBinder? = null

    private fun goForeground() {
        try {
            startForeground(NOTIF_ID, build())
        } catch (e: Exception) {
            // на части прошивок запуск в foreground ограничен
        }
    }

    private fun build(): android.app.Notification {
        val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            nm.createNotificationChannel(
                NotificationChannel(CHANNEL, "Пересылка SMS", NotificationManager.IMPORTANCE_LOW)
            )
        }
        val on = Prefs.enabled(this)
        val pi = PendingIntent.getActivity(
            this, 0, Intent(this, MainActivity::class.java), PendingIntent.FLAG_UPDATE_CURRENT
        )
        val builder = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            android.app.Notification.Builder(this, CHANNEL)
        } else {
            @Suppress("DEPRECATION")
            android.app.Notification.Builder(this)
        }
        return builder
            .setSmallIcon(android.R.drawable.ic_dialog_email)
            .setContentTitle("SMS - MAX")
            .setContentText(if (on) "Пересылка включена" else "Пересылка выключена")
            .setOngoing(true)
            .setContentIntent(pi)
            .build()
    }

    companion object {
        const val CHANNEL = "forward"
        const val NOTIF_ID = 1001

        fun start(ctx: Context) {
            try {
                val i = Intent(ctx, ForwardService::class.java)
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) ctx.startForegroundService(i)
                else ctx.startService(i)
            } catch (e: Exception) {
            }
        }

        fun refresh(ctx: Context) {
            try {
                ctx.startService(Intent(ctx, ForwardService::class.java))
            } catch (e: Exception) {
            }
        }
    }
}

class BootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (Prefs.enabled(context)) ForwardService.start(context)
        // Для режима "экран всегда включён" окно должно подняться само:
        // без него нет ни WebView, ни отправки.
        if (Prefs.keepScreen(context)) {
            try {
                context.startActivity(
                    Intent(context, MainActivity::class.java)
                        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                )
            } catch (e: Exception) {
            }
        }
    }
}
