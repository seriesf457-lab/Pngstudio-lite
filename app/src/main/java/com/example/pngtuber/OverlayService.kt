package com.example.pngtuber

import android.annotation.SuppressLint
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Intent
import android.content.pm.ServiceInfo
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Color
import android.graphics.PixelFormat
import android.graphics.drawable.GradientDrawable
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaRecorder
import android.os.IBinder
import android.util.Log
import android.util.TypedValue
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.view.WindowManager
import android.widget.HorizontalScrollView
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import io.livekit.android.LiveKit
import io.livekit.android.events.RoomEvent
import io.livekit.android.events.collect
import io.livekit.android.room.Room
import io.livekit.android.room.track.DataPublishReliability
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.math.pow
import kotlin.math.sqrt

/**
 * Serviço que mantém as janelinhas flutuantes (seu PNG e o dos amigos),
 * detecta a fala e, se estiver em chamada, conversa com os outros pelo LiveKit.
 *
 * Protocolo de dados entre os celulares (tudo "reliable", por tópico):
 *  hello -> "acabei de entrar, me diga sua expressão"
 *  cur   -> id (8 letras) da expressão atual de quem enviou
 *  need  -> id da expressão que o destinatário quer receber como imagem
 *  img   -> pedaço do PNG: [id 8 bytes][total 1 byte][índice 1 byte][dados]
 * (a imagem é dividida em pedaços porque cada pacote aceita só ~15 KB)
 */
class OverlayService : Service() {

    companion object {
        const val ACTION_START = "com.example.pngtuber.START"
        const val ACTION_STOP = "com.example.pngtuber.STOP"
        const val EXTRA_CALL = "call"
        private const val TAG = "PngTuber"
        private const val CHANNEL = "overlay"
        private const val NOTIF_ID = 1
        private const val CHUNK = 12_000
        private const val REPEAT_BOUNCE_MS = 450L

        @Volatile
        var running = false
    }

    private inner class Avatar(
        val key: String,
        val view: AvatarView,
        val lp: WindowManager.LayoutParams,
    ) {
        var speaking = false
        var lastBounce = 0L
    }

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private lateinit var wm: WindowManager
    private lateinit var store: ExpressionStore

    private var callMode = false
    private var myAvatar: Avatar? = null
    private val remotes = HashMap<String, Avatar>()
    private var menuView: View? = null

    private var micJob: Job? = null
    private var tickJob: Job? = null
    private var room: Room? = null
    private var myIdentity: String? = null

    // Estado dos amigos (chave = identity)
    private val names = HashMap<String, String>()
    private val cur = HashMap<String, String>()               // sender -> id da expressão atual
    private val images = HashMap<String, Bitmap>()             // "sender/id" -> imagem quieto
    private val talkImages = HashMap<String, Bitmap>()         // "sender/id" -> imagem falando
    private val assembling = HashMap<String, Array<ByteArray?>>()
    private val lastNeed = HashMap<String, Long>()

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        wm = getSystemService(WINDOW_SERVICE) as WindowManager
        store = ExpressionStore(this)
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP) {
            stopSelf()
            return START_NOT_STICKY
        }
        startAsForeground()
        if (running) return START_NOT_STICKY
        running = true
        callMode = intent?.getBooleanExtra(EXTRA_CALL, false) == true
        setup()
        return START_NOT_STICKY
    }

    override fun onDestroy() {
        running = false
        micJob?.cancel()
        tickJob?.cancel()
        closeMenu()
        myAvatar?.let { removeWindow(it.view) }
        remotes.values.forEach { removeWindow(it.view) }
        remotes.clear()
        room?.let {
            try {
                it.disconnect()
                it.release()
            } catch (e: Exception) {
                Log.w(TAG, "erro ao fechar sala", e)
            }
        }
        room = null
        scope.cancel()
        super.onDestroy()
    }

    // ---------------------------------------------------------------- início

    private fun startAsForeground() {
        val nm = getSystemService(NOTIFICATION_SERVICE) as NotificationManager
        nm.createNotificationChannel(
            NotificationChannel(CHANNEL, "PNG flutuante", NotificationManager.IMPORTANCE_LOW)
        )
        val flags = PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        val stop = PendingIntent.getService(
            this, 0, Intent(this, OverlayService::class.java).setAction(ACTION_STOP), flags
        )
        val open = PendingIntent.getActivity(this, 1, Intent(this, MainActivity::class.java), flags)
        val n: Notification = NotificationCompat.Builder(this, CHANNEL)
            .setSmallIcon(android.R.drawable.ic_btn_speak_now)
            .setContentTitle("PNG flutuante ativo")
            .setContentText(if (callMode) "Em chamada" else "Reagindo à sua voz")
            .setContentIntent(open)
            .addAction(0, "Parar", stop)
            .setOngoing(true)
            .build()
        ServiceCompat.startForeground(this, NOTIF_ID, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE)
    }

    private fun setup() {
        val id = store.currentId ?: store.list().firstOrNull()?.id
        if (id == null) {
            toast("Adicione pelo menos uma expressão primeiro")
            stopSelf()
            return
        }
        store.currentId = id
        val me = createAvatar("me", null, 0) { showMenu() }
        me.view.setBitmap(store.shown(id, false))
        myAvatar = me
        startTicker()
        if (callMode) startCall() else startMicMeter()
    }

    // ------------------------------------------------------ janelas flutuantes

    private fun dp(v: Int): Int =
        TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, v.toFloat(), resources.displayMetrics).toInt()

    @SuppressLint("ClickableViewAccessibility")
    private fun createAvatar(key: String, label: String?, index: Int, onTap: (() -> Unit)?): Avatar {
        val prefs = Prefs.get(this)
        val size = dp(prefs.getInt("size_dp", 140))
        val jump = (size * 0.18f).toInt()
        val view = AvatarView(this, size, jump)
        view.setLabel(label)

        val lp = WindowManager.LayoutParams(
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
            PixelFormat.TRANSLUCENT // fundo transparente
        )
        lp.gravity = Gravity.TOP or Gravity.START
        val screenW = resources.displayMetrics.widthPixels
        val defX = (dp(8) + index * (size + dp(8))) % maxOf(1, screenW - size)
        lp.x = prefs.getInt("pos_${key}_x", defX)
        lp.y = prefs.getInt("pos_${key}_y", dp(180))

        val avatar = Avatar(key, view, lp)

        val slop = ViewConfiguration.get(this).scaledTouchSlop
        var downX = 0f
        var downY = 0f
        var startX = 0
        var startY = 0
        var dragging = false
        view.setOnTouchListener { _, e ->
            when (e.action) {
                MotionEvent.ACTION_DOWN -> {
                    downX = e.rawX; downY = e.rawY
                    startX = lp.x; startY = lp.y
                    dragging = false
                }
                MotionEvent.ACTION_MOVE -> {
                    val dx = e.rawX - downX
                    val dy = e.rawY - downY
                    if (!dragging && (dx * dx + dy * dy) > slop * slop) dragging = true
                    if (dragging) {
                        lp.x = startX + dx.toInt()
                        lp.y = startY + dy.toInt()
                        try { wm.updateViewLayout(view, lp) } catch (_: Exception) {}
                    }
                }
                MotionEvent.ACTION_UP -> {
                    if (dragging) {
                        prefs.edit().putInt("pos_${key}_x", lp.x).putInt("pos_${key}_y", lp.y).apply()
                    } else {
                        onTap?.invoke()
                    }
                }
            }
            true
        }
        try {
            wm.addView(view, lp)
        } catch (e: Exception) {
            Log.e(TAG, "não consegui abrir a janela flutuante", e)
            toast("Permita \"Sobrepor a outros apps\" para este app")
            stopSelf()
        }
        return avatar
    }

    private fun removeWindow(v: View) {
        try { wm.removeView(v) } catch (_: Exception) {}
    }

    // ------------------------------------------------------ menu de expressões

    @SuppressLint("ClickableViewAccessibility")
    private fun showMenu() {
        closeMenu()
        val me = myAvatar ?: return
        val items = store.list()
        if (items.isEmpty()) return

        val row = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(dp(8), dp(8), dp(8), dp(8))
        }
        for (ex in items) {
            val cell = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                gravity = Gravity.CENTER_HORIZONTAL
                setPadding(dp(6), dp(6), dp(6), dp(6))
                if (ex.id == store.currentId) {
                    background = GradientDrawable().apply {
                        setColor(0x33FFFFFF)
                        setStroke(dp(2), Color.WHITE)
                        cornerRadius = dp(12).toFloat()
                    }
                }
                setOnClickListener { selectExpression(ex.id) }
            }
            cell.addView(ImageView(this).apply {
                setImageBitmap(store.bitmap(ex.id))
                scaleType = ImageView.ScaleType.FIT_CENTER
                layoutParams = LinearLayout.LayoutParams(dp(56), dp(56))
            })
            cell.addView(TextView(this).apply {
                text = ex.name
                setTextColor(Color.WHITE)
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 11f)
                maxLines = 1
                gravity = Gravity.CENTER
                layoutParams = LinearLayout.LayoutParams(dp(64), LinearLayout.LayoutParams.WRAP_CONTENT)
            })
            row.addView(cell)
        }
        // botão fechar
        row.addView(TextView(this).apply {
            text = "✕"
            setTextColor(Color.WHITE)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 20f)
            gravity = Gravity.CENTER
            layoutParams = LinearLayout.LayoutParams(dp(44), dp(56)).apply { gravity = Gravity.CENTER_VERTICAL }
            setOnClickListener { closeMenu() }
        })

        val scroll = HorizontalScrollView(this).apply {
            background = GradientDrawable().apply {
                setColor(0xE6202020.toInt())
                cornerRadius = dp(16).toFloat()
            }
            isHorizontalScrollBarEnabled = false
            addView(row)
            // toque fora do menu fecha
            setOnTouchListener { _, e ->
                if (e.action == MotionEvent.ACTION_OUTSIDE) closeMenu()
                false
            }
        }

        val lp = WindowManager.LayoutParams(
            resources.displayMetrics.widthPixels - dp(16),
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL or
                WindowManager.LayoutParams.FLAG_WATCH_OUTSIDE_TOUCH,
            PixelFormat.TRANSLUCENT
        )
        lp.gravity = Gravity.TOP or Gravity.START
        lp.x = dp(8)
        val above = me.lp.y - dp(110)
        lp.y = if (above >= dp(24)) above else me.lp.y + me.view.height
        try {
            wm.addView(scroll, lp)
            menuView = scroll
        } catch (e: Exception) {
            Log.w(TAG, "menu falhou", e)
        }
    }

    private fun closeMenu() {
        menuView?.let { removeWindow(it) }
        menuView = null
    }

    private fun selectExpression(id: String) {
        store.currentId = id
        myAvatar?.let { a ->
            a.view.setBitmap(store.shown(id, a.speaking))
            a.view.bounce()
        }
        closeMenu()
        if (callMode) publishCurrent(null)
    }

    // ------------------------------------------------------- detecção de fala

    private fun startTicker() {
        tickJob = scope.launch {
            while (isActive) {
                delay(100)
                val now = System.currentTimeMillis()
                (listOfNotNull(myAvatar) + remotes.values).forEach { a ->
                    if (a.speaking && now - a.lastBounce >= REPEAT_BOUNCE_MS) {
                        a.lastBounce = now
                        a.view.bounce()
                    }
                }
            }
        }
    }

    /** Mostra o PNG certo: "falando" enquanto fala (se existir), "quieto" caso contrário. */
    private fun refreshAvatar(a: Avatar) {
        if (a === myAvatar) {
            a.view.setBitmap(store.shown(store.currentId, a.speaking))
        } else {
            val id = cur[a.key] ?: return
            val k = "${a.key}/$id"
            val bmp = (if (a.speaking) talkImages[k] else null) ?: images[k] ?: return
            a.view.setBitmap(bmp)
        }
    }

    private fun setSpeaking(a: Avatar, speaking: Boolean) {
        if (a.speaking == speaking) return
        a.speaking = speaking
        refreshAvatar(a)
        if (speaking) {
            a.lastBounce = System.currentTimeMillis()
            a.view.bounce()
        }
    }

    /** Sensibilidade 0..100 (maior = pega falas mais baixas) -> limite de volume. */
    private fun threshold(): Double {
        val s = Prefs.get(this).getInt("sensitivity", 60).coerceIn(0, 100)
        return 100.0 * 10.0.pow(1.7 * (1.0 - s / 100.0))
    }

    /** Modo solo: mede o volume do microfone. */
    @SuppressLint("MissingPermission")
    private fun startMicMeter() {
        micJob = scope.launch(Dispatchers.Default) {
            val rate = 16000
            val minBuf = AudioRecord.getMinBufferSize(rate, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT)
            val rec = try {
                AudioRecord(
                    MediaRecorder.AudioSource.MIC, rate,
                    AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT,
                    maxOf(minBuf, 4096)
                )
            } catch (e: Exception) {
                null
            }
            if (rec == null || rec.state != AudioRecord.STATE_INITIALIZED) {
                rec?.release()
                withContext(Dispatchers.Main) {
                    toast("Não consegui usar o microfone (permissão negada ou em uso)")
                }
                return@launch
            }
            val buf = ShortArray(800) // ~50 ms
            var hold = 0
            var speaking = false
            try {
                rec.startRecording()
                while (isActive) {
                    val n = rec.read(buf, 0, buf.size)
                    if (n <= 0) continue
                    var sum = 0.0
                    for (i in 0 until n) sum += buf[i].toDouble() * buf[i].toDouble()
                    val rms = sqrt(sum / n)
                    if (rms > threshold()) hold = 4 else if (hold > 0) hold--
                    val now = hold > 0
                    if (now != speaking) {
                        speaking = now
                        withContext(Dispatchers.Main) { myAvatar?.let { setSpeaking(it, now) } }
                    }
                }
            } finally {
                try { rec.stop() } catch (_: Exception) {}
                rec.release()
            }
        }
    }

    // ------------------------------------------------------------- chamada

    private fun startCall() {
        val p = Prefs.get(this)
        val url = p.getString("lk_url", "").orEmpty().trim()
        val key = p.getString("lk_key", "").orEmpty().trim()
        val secret = p.getString("lk_secret", "").orEmpty().trim()
        val roomName = p.getString("lk_room", "").orEmpty().trim()
        val display = p.getString("display_name", "").orEmpty().trim().ifEmpty { "Amigo" }
        var identity = p.getString("identity", null)
        if (identity == null) {
            identity = "u" + java.util.UUID.randomUUID().toString().replace("-", "").take(10)
            p.edit().putString("identity", identity).apply()
        }
        if (url.isEmpty() || key.isEmpty() || secret.isEmpty() || roomName.isEmpty()) {
            toast("Preencha os dados da chamada")
            stopSelf()
            return
        }

        val token = LiveKitToken.create(key, secret, roomName, identity, display)
        val r = LiveKit.create(applicationContext)
        room = r

        scope.launch {
            launch { r.events.collect { handleEvent(it) } }
            try {
                r.connect(url, token)
                r.localParticipant.setMicrophoneEnabled(true)
            } catch (e: Exception) {
                Log.e(TAG, "falha ao entrar na sala", e)
                toast("Não consegui entrar na chamada: ${e.message}")
                stopSelf()
                return@launch
            }
            myIdentity = r.localParticipant.identity?.value ?: identity
            r.remoteParticipants.values.forEach { part ->
                part.identity?.value?.let { names[it] = part.name ?: it }
            }
            toast("Na chamada: $roomName")
            delay(600) // dá tempo do canal de dados abrir
            publish("hello", byteArrayOf(1))
            publishCurrent(null)
        }
    }

    private fun handleEvent(event: RoomEvent) {
        when (event) {
            is RoomEvent.ActiveSpeakersChanged -> {
                val ids = event.speakers.mapNotNull { it.identity?.value }.toSet()
                myAvatar?.let { setSpeaking(it, myIdentity != null && myIdentity in ids) }
                remotes.forEach { (id, a) -> setSpeaking(a, id in ids) }
            }
            is RoomEvent.ParticipantConnected -> {
                val id = event.participant.identity?.value ?: return
                names[id] = event.participant.name ?: id
                publishCurrent(id)
            }
            is RoomEvent.ParticipantDisconnected -> {
                val id = event.participant.identity?.value ?: return
                remotes.remove(id)?.let { removeWindow(it.view) }
                names.remove(id)
                cur.remove(id)
                images.keys.filter { it.startsWith("$id/") }.forEach { images.remove(it) }
                talkImages.keys.filter { it.startsWith("$id/") }.forEach { talkImages.remove(it) }
            }
            is RoomEvent.DataReceived -> onData(event)
            is RoomEvent.Disconnected -> {
                toast("Chamada encerrada")
                stopSelf()
            }
            else -> {}
        }
    }

    // ---------------------------------------- troca de expressões entre amigos

    private fun findIdentity(r: Room, id: String) =
        r.remoteParticipants.values.firstOrNull { it.identity?.value == id }?.identity

    /** Envia uma mensagem curta. [to] = identity do destinatário, ou null para todos. */
    private fun publish(topic: String, data: ByteArray, to: String? = null) {
        val r = room ?: return
        val ids = if (to == null) null else listOfNotNull(findIdentity(r, to)).ifEmpty { return }
        scope.launch {
            r.localParticipant
                .publishData(data, DataPublishReliability.RELIABLE, topic, ids)
                .onFailure { Log.w(TAG, "falha ao enviar $topic", it) }
        }
    }

    private fun publishCurrent(to: String?) {
        val id = store.currentId ?: return
        publish("cur", id.toByteArray(Charsets.US_ASCII), to)
    }

    /** Envia o PNG da expressão [id] para [to], em pedaços. */
    private fun sendImage(to: String, id: String) {
        val r = room ?: return
        val target = findIdentity(r, to) ?: return
        scope.launch(Dispatchers.Default) {
            val idBytes = id.toByteArray(Charsets.US_ASCII)
            if (idBytes.size != 8) return@launch
            // primeiro o PNG "quieto" (tópico img), depois o "falando" (tópico imgt), se existir
            for (talk in listOf(false, true)) {
                val bytes = store.sendBytes(id, talk) ?: continue
                val topic = if (talk) "imgt" else "img"
                val total = (bytes.size + CHUNK - 1) / CHUNK
                for (i in 0 until total) {
                    val part = bytes.copyOfRange(i * CHUNK, minOf(bytes.size, (i + 1) * CHUNK))
                    val pkt = ByteArray(10 + part.size)
                    System.arraycopy(idBytes, 0, pkt, 0, 8)
                    pkt[8] = total.toByte()
                    pkt[9] = i.toByte()
                    System.arraycopy(part, 0, pkt, 10, part.size)
                    val res = r.localParticipant.publishData(pkt, DataPublishReliability.RELIABLE, topic, listOf(target))
                    if (res.isFailure) {
                        Log.w(TAG, "falha ao enviar imagem", res.exceptionOrNull())
                        return@launch
                    }
                }
            }
        }
    }

    private fun onData(e: RoomEvent.DataReceived) {
        val sender = e.participant?.identity?.value.orEmpty()
        if (sender.isEmpty()) return
        when (e.topic) {
            "img" -> onImagePacket(sender, e.data, false)
            "imgt" -> onImagePacket(sender, e.data, true)
            "cur" -> {
                val id = String(e.data, Charsets.US_ASCII)
                cur[sender] = id
                if (images.containsKey("$sender/$id")) showRemote(sender) else requestImage(sender, id)
            }
            "need" -> sendImage(sender, String(e.data, Charsets.US_ASCII))
            "hello" -> publishCurrent(sender)
        }
    }

    private fun requestImage(sender: String, id: String) {
        val key = "$sender/$id"
        val now = System.currentTimeMillis()
        if (now - (lastNeed[key] ?: 0L) < 5000) return
        lastNeed[key] = now
        publish("need", id.toByteArray(Charsets.US_ASCII), sender)
    }

    private fun onImagePacket(sender: String, d: ByteArray, talk: Boolean) {
        if (d.size <= 10) return
        val id = String(d, 0, 8, Charsets.US_ASCII)
        val total = d[8].toInt() and 0xFF
        val idx = d[9].toInt() and 0xFF
        if (total == 0 || idx >= total) return

        val key = "$sender/$id"
        val asmKey = if (talk) "t:$key" else key
        var parts = assembling[asmKey]
        if (parts == null || parts.size != total || idx == 0) {
            parts = arrayOfNulls(total)
            assembling[asmKey] = parts
        }
        parts[idx] = d.copyOfRange(10, d.size)
        if (parts.any { it == null }) return

        assembling.remove(asmKey)
        val out = java.io.ByteArrayOutputStream()
        parts.forEach { out.write(it!!) }
        val bytes = out.toByteArray()
        val bmp = BitmapFactory.decodeByteArray(bytes, 0, bytes.size) ?: return
        if (talk) {
            talkImages[key] = bmp
            // o PNG "falando" chegou depois: só atualiza, sem pulinho
            if (cur[sender] == id) remotes[sender]?.let { refreshAvatar(it) }
        } else {
            images[key] = bmp
            if (cur[sender] == id) showRemote(sender)
        }
    }

    private fun showRemote(sender: String) {
        val id = cur[sender] ?: return
        if (images["$sender/$id"] == null) return
        val avatar = remotes.getOrPut(sender) {
            createAvatar(sender, names[sender] ?: sender, remotes.size + 1, null)
        }
        refreshAvatar(avatar)
        avatar.view.bounce()
    }

    private fun toast(msg: String) {
        Toast.makeText(applicationContext, msg, Toast.LENGTH_LONG).show()
    }
}
