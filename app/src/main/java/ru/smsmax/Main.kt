package ru.smsmax

import android.Manifest
import android.app.Activity
import android.app.AlertDialog
import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Color
import android.os.Build
import android.os.Bundle
import android.provider.Telephony
import android.text.InputType
import android.text.method.ScrollingMovementMethod
import android.util.TypedValue
import android.view.ViewGroup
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
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

// ---------------- настройки и фильтр ----------------

object Prefs {
    const val NAME = "settings"
    const val KEY_CHAT = "chat_id"
    const val KEY_FROM = "filter_from"
    const val KEY_TEXT = "filter_text"
    const val KEY_SHOW_FROM = "show_from"
    const val KEY_SHOW_TIME = "show_time"
    const val KEY_PREFIX = "prefix"
    const val DEFAULT_CHAT = "84897906"

    private fun sp(ctx: Context) = ctx.getSharedPreferences(NAME, Context.MODE_PRIVATE)

    fun chat(ctx: Context): String = sp(ctx).getString(KEY_CHAT, DEFAULT_CHAT) ?: DEFAULT_CHAT
    fun filterFrom(ctx: Context): String = sp(ctx).getString(KEY_FROM, "") ?: ""
    fun filterText(ctx: Context): String = sp(ctx).getString(KEY_TEXT, "") ?: ""
    fun showFrom(ctx: Context): Boolean = sp(ctx).getBoolean(KEY_SHOW_FROM, true)
    fun showTime(ctx: Context): Boolean = sp(ctx).getBoolean(KEY_SHOW_TIME, false)
    fun prefix(ctx: Context): String = sp(ctx).getString(KEY_PREFIX, "") ?: ""

    fun digits(s: String): String = s.filter { it.isDigit() }

    fun passes(ctx: Context, from: String, body: String): Boolean {
        val wantFrom = digits(filterFrom(ctx))
        if (wantFrom.isNotEmpty() && !digits(from).contains(wantFrom)) return false

        val wantText = filterText(ctx)
        if (wantText.isNotEmpty() && !body.contains(wantText, ignoreCase = true)) return false

        return true
    }
}

// ---------------- очередь ----------------

data class PendingSms(
    val from: String,
    val text: String,
    val receivedAt: Long,
    val attempts: Int = 0
) {
    fun toJson(): JSONObject = JSONObject().apply {
        put("from", from)
        put("text", text)
        put("at", receivedAt)
        put("attempts", attempts)
    }

    companion object {
        fun fromJson(o: JSONObject) = PendingSms(
            from = o.optString("from", "unknown"),
            text = o.optString("text", ""),
            receivedAt = o.optLong("at", 0L),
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

// ---------------- приём SMS ----------------

class SmsReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != Telephony.Sms.Intents.SMS_RECEIVED_ACTION) return

        val parts = Telephony.Sms.Intents.getMessagesFromIntent(intent) ?: return
        if (parts.isEmpty()) return

        val body = parts.joinToString("") { it.displayMessageBody ?: "" }
        val from = parts[0].displayOriginatingAddress ?: "неизвестный"

        if (!Prefs.passes(context, from, body)) return

        Queue.add(
            context,
            PendingSms(from = from, text = body, receivedAt = System.currentTimeMillis())
        )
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
        val preview = if (body.length > 60) body.take(60) + "…" else body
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

// ---------------- экран ----------------

class MainActivity : Activity() {

    private lateinit var web: WebView
    private lateinit var log: TextView
    private var nowView: TextView? = null

    private var chatId: String = Prefs.DEFAULT_CHAT
    private var busy = false
    private var currentUrl = ""
    private var pendingFromQueue: PendingSms? = null
    private var pendingBody: String? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        current = this

        chatId = Prefs.chat(this)

        val root = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        setContentView(root)

        web = WebView(this).apply {
            settings.javaScriptEnabled = true
            settings.domStorageEnabled = true
            settings.databaseEnabled = true
            settings.userAgentString = DESKTOP_UA
            addJavascriptInterface(Bridge(), BRIDGE)
            webViewClient = object : WebViewClient() {
                override fun onPageFinished(view: WebView?, url: String?) {
                    currentUrl = url ?: ""
                    nowView?.text = "открыто: " + currentUrl.removePrefix("https://")
                    if (!currentUrl.contains("max.ru")) return
                    if (pendingBody != null) injectNow() else drain()
                }
            }
        }
        root.addView(web, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))

        val bar = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }

        fun cell(title: String, action: () -> Unit) {
            bar.addView(
                btn(title, action),
                LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
            )
        }

        cell("Настр.") { showSettings() }
        cell("Чат") {
            pendingBody = null
            openChat(chatId)
        }
        cell("Очередь") { drain() }
        cell("Тест") { selfTest() }
        cell("Проба") { probe() }
        root.addView(bar)

        nowView = TextView(this).apply {
            textSize = 9f
            setTextColor(Color.parseColor("#555555"))
            setPadding(dp(8), 0, dp(8), 0)
            text = "открыто: web.max.ru/" + chatId
        }
        root.addView(nowView)

        log = TextView(this).apply {
            setBackgroundColor(Color.parseColor("#101010"))
            setTextColor(Color.parseColor("#00E676"))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 10f)
            setPadding(12, 6, 12, 6)
            movementMethod = ScrollingMovementMethod()
            text = "v4 · " + statusLine()
        }
        root.addView(log, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(110)))

        askPermissions()
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        openChat(chatId)
        startTick()
    }

    override fun onNewIntent(intent: Intent?) {
        super.onNewIntent(intent)
        onNewSms()
    }

    override fun onDestroy() {
        if (current === this) current = null
        super.onDestroy()
    }

    fun onNewSms() {
        runOnUiThread {
            if (::web.isInitialized) web.resumeTimers()
            drain()
        }
    }

    private fun startTick() {
        web.postDelayed(object : Runnable {
            override fun run() {
                drain()
                web.postDelayed(this, 20_000L)
            }
        }, 20_000L)
    }

    private fun statusLine(): String =
        "Чат " + chatId +
            " · от: " + Prefs.filterFrom(this).ifEmpty { "все" } +
            " · текст: " + Prefs.filterText(this).ifEmpty { "любой" } +
            " · шапка: " + if (Prefs.showFrom(this) || Prefs.showTime(this)) "да" else "нет"

    private fun isHere(id: String): Boolean = currentUrl.endsWith("/" + id)

    // ---------- настройки ----------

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

        val idIn = EditText(this).apply {
            setText(chatId)
            hint = "0 = Избранное"
            inputType = InputType.TYPE_CLASS_NUMBER
        }
        val fromIn = EditText(this).apply {
            setText(Prefs.filterFrom(this@MainActivity))
            hint = "например 7900 или пусто"
        }
        val textIn = EditText(this).apply {
            setText(Prefs.filterText(this@MainActivity))
            hint = "например Госуслуги или пусто"
        }
        val cbFrom = CheckBox(this).apply {
            text = "Добавлять строку «SMS от …»"
            isChecked = Prefs.showFrom(this@MainActivity)
        }
        val cbTime = CheckBox(this).apply {
            text = "Добавлять время"
            isChecked = Prefs.showTime(this@MainActivity)
        }
        val prefixIn = EditText(this).apply {
            setText(Prefs.prefix(this@MainActivity))
            hint = "необязательно, первая строка"
        }

        label("ID чата MAX")
        box.addView(idIn)
        label("Только от отправителя (часть номера)")
        box.addView(fromIn)
        label("Только если текст содержит")
        box.addView(textIn)

        label("Как выглядит сообщение")
        box.addView(cbFrom)
        box.addView(cbTime)
        box.addView(prefixIn)

        box.addView(TextView(this).apply {
            text = "Снимите галки — уйдёт только сам текст SMS. Пустые фильтры = без ограничения."
            textSize = 10f
            setTextColor(Color.GRAY)
            setPadding(0, dp(6), 0, 0)
        })

        AlertDialog.Builder(this)
            .setTitle("Настройки")
            .setView(ScrollView(this).apply { addView(box) })
            .setPositiveButton("Сохранить") { _, _ ->
                val newId = idIn.text.toString().trim().ifEmpty { Prefs.DEFAULT_CHAT }
                chatId = newId
                getSharedPreferences(Prefs.NAME, Context.MODE_PRIVATE).edit()
                    .putString(Prefs.KEY_CHAT, newId)
                    .putString(Prefs.KEY_FROM, fromIn.text.toString().trim())
                    .putString(Prefs.KEY_TEXT, textIn.text.toString().trim())
                    .putBoolean(Prefs.KEY_SHOW_FROM, cbFrom.isChecked)
                    .putBoolean(Prefs.KEY_SHOW_TIME, cbTime.isChecked)
                    .putString(Prefs.KEY_PREFIX, prefixIn.text.toString())
                    .apply()
                log.text = "Сохранено. " + statusLine()
                if (!isHere(newId)) openChat(newId) else drain()
            }
            .setNegativeButton("Отмена", null)
            .show()
    }

    // ---------- отправка ----------

    private fun openChat(id: String) {
        web.loadUrl("https://web.max.ru/" + id)
    }

    private fun drain() {
        if (busy) return
        val items = Queue.all(this)
        if (items.isEmpty()) return

        val first = items.first()
        busy = true
        pendingFromQueue = first
        pendingBody = format(first)

        if (!isHere(chatId)) {
            log.text = "Открываю чат для SMS от " + first.from + "…"
            openChat(chatId)
        } else {
            log.text = "Отправляю SMS от " + first.from + "…"
            injectNow()
        }
    }

    private fun selfTest() {
        if (busy) {
            toast("Занято")
            return
        }
        busy = true
        pendingFromQueue = null
        pendingBody = "ТЕСТ SMS→MAX " + System.currentTimeMillis()
        log.text = "Тест…"
        if (isHere(SAVED_ID)) injectNow() else openChat(SAVED_ID)
    }

    private fun injectNow() {
        val body = pendingBody ?: return
        pendingBody = null
        val js = SEND_JS
            .replace("__BRIDGE__", BRIDGE)
            .replace("__TEXT__", escape(body))
        web.evaluateJavascript(js, null)
    }

    /** Шапка сообщения зависит от настроек: префикс, отправитель, время. */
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

        if (ok) {
            if (item != null) Queue.remove(this, item)
            log.text = if (item != null) "Доставлено (от " + item.from + ")" else "Доставлено (тест)"
        } else {
            if (item != null) Queue.markAttempt(this, item)
            log.text = "Сбой [" + stage + "]: " + reason
            if (item != null && item.attempts + 1 >= MAX_ATTEMPTS) {
                toast("SMS от " + item.from + " не ушло — проверьте телефон")
            }
        }

        pendingFromQueue = null
        busy = false
        web.postDelayed({ drain() }, if (ok) 500L else 60_000L)
    }

    private fun probe() {
        web.evaluateJavascript(PROBE_JS) { raw ->
            runOnUiThread {
                log.text = (raw ?: "(пусто)") + "\n\n" + statusLine()
            }
        }
    }

    inner class Bridge {
        @JavascriptInterface
        fun onResult(payload: String) {
            runOnUiThread { onBridgeResult(payload) }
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

        private const val SAVED_ID = "0"
        private const val MAX_ATTEMPTS = 3

        private val TIME_FMT = SimpleDateFormat("HH:mm dd.MM", Locale.getDefault())

        private const val BRIDGE = "AndroidBridge"
        private const val DESKTOP_UA =
            "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 " +
                "(KHTML, like Gecko) Chrome/124.0.0.0 Safari/537.36"

        private val SEND_JS = """
            (function(){
              var B = window.__BRIDGE__;
              function done(o){ try { B.onResult(JSON.stringify(o)); } catch(e){} }

              var TEXT = '__TEXT__';
              var tries = 0;
              var LIMIT = 80;

              function insert(ed){
                ed.focus();
                try {
                  var dt = new DataTransfer();
                  dt.setData('text/plain', TEXT);
                  ed.dispatchEvent(new ClipboardEvent('paste', {clipboardData: dt, bubbles:true, cancelable:true}));
                } catch(e) {}

                setTimeout(function(){
                  if(!(ed.innerText||'').trim().length){
                    try {
                      var ev = new ClipboardEvent('paste', {bubbles:true, cancelable:true});
                      Object.defineProperty(ev, 'clipboardData', {
                        value: { getData: function(){ return TEXT; }, types: ['text/plain'] }
                      });
                      ed.dispatchEvent(ev);
                    } catch(e) {}
                  }
                  setTimeout(function(){
                    var btn = document.querySelector('[aria-label="Отправить сообщение"]');
                    if(!btn){ done({stage:'button', ok:false, reason:'кнопка отправки не появилась'}); return; }
                    btn.click();
                    setTimeout(function(){
                      var empty = (ed.innerText||'').trim().length === 0;
                      done({stage:'done', ok:empty, reason: empty ? '' : 'поле не очистилось'});
                    }, 1200);
                  }, 500);
                }, 700);
              }

              function step(){
                var ed = document.querySelector('[data-lexical-editor="true"]');
                if(ed){ insert(ed); return; }
                if(++tries > LIMIT){
                  done({stage:'editor', ok:false, reason:'поле ввода не появилось за 20 с'});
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
