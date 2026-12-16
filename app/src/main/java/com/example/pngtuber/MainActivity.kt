package com.example.pngtuber

import android.Manifest
import android.content.Intent
import android.content.SharedPreferences
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.text.InputType
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.widget.Button
import android.widget.EditText
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.SeekBar
import android.widget.TextView
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat

class MainActivity : AppCompatActivity() {

    private lateinit var store: ExpressionStore
    private lateinit var prefs: SharedPreferences
    private lateinit var exprList: LinearLayout
    private lateinit var nameField: EditText
    private val callFields = LinkedHashMap<String, EditText>()
    private var pendingCall = false

    private var idleUri: Uri? = null
    private var talkUri: Uri? = null
    private lateinit var pickedInfo: TextView

    private val pickIdle = registerForActivityResult(ActivityResultContracts.GetContent()) { uri: Uri? ->
        if (uri != null) {
            idleUri = uri
            updatePicked()
        }
    }

    private val pickTalk = registerForActivityResult(ActivityResultContracts.GetContent()) { uri: Uri? ->
        if (uri != null) {
            talkUri = uri
            updatePicked()
        }
    }

    private fun updatePicked() {
        val idle = if (idleUri != null) "✓ escolhido" else "falta escolher"
        val talk = if (talkUri != null) "✓ escolhido" else "não escolhido (vai usar o parado)"
        pickedInfo.text = "PNG parado: $idle\nPNG falando: $talk"
    }

    private fun saveExpression() {
        val idle = idleUri
        if (idle == null) {
            toast("Escolha primeiro o PNG parado")
            return
        }
        if (store.list().size >= 8) {
            toast("Máximo de 8 expressões")
            return
        }
        val name = nameField.text.toString().trim().ifEmpty { "Expressão ${store.list().size + 1}" }
        if (store.add(name, idle, talkUri) == null) {
            toast("Não consegui abrir essa imagem")
            return
        }
        nameField.setText("")
        idleUri = null
        talkUri = null
        updatePicked()
        refreshList()
        toast("Expressão salva")
    }

    private val askPermissions = registerForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
        if (hasMic()) startOverlay(pendingCall) else toast("Sem permissão do microfone o app não funciona")
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        store = ExpressionStore(this)
        prefs = Prefs.get(this)
        buildUi()
        refreshList()
    }

    // ------------------------------------------------------------------ UI

    private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()

    private fun title(text: String) = TextView(this).apply {
        this.text = text
        setTextSize(TypedValue.COMPLEX_UNIT_SP, 18f)
        setPadding(0, dp(20), 0, dp(6))
        setTypeface(typeface, android.graphics.Typeface.BOLD)
    }

    private fun note(text: String) = TextView(this).apply {
        this.text = text
        setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
        alpha = 0.7f
        setPadding(0, 0, 0, dp(6))
    }

    private fun button(text: String, onClick: () -> Unit) = Button(this).apply {
        this.text = text
        setOnClickListener { onClick() }
    }

    private fun field(hint: String, prefKey: String, secret: Boolean = false): EditText {
        val e = EditText(this)
        e.hint = hint
        e.setSingleLine()
        e.setText(prefs.getString(prefKey, ""))
        if (secret) e.inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD
        callFields[prefKey] = e
        return e
    }

    private fun slider(label: String, key: String, min: Int, max: Int, def: Int): View {
        val box = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        val value = TextView(this)
        val cur = prefs.getInt(key, def).coerceIn(min, max)
        value.text = "$label: $cur"
        box.addView(value)
        box.addView(SeekBar(this).apply {
            this.max = max - min
            progress = cur - min
            setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                override fun onProgressChanged(sb: SeekBar?, p: Int, fromUser: Boolean) {
                    val v = p + min
                    value.text = "$label: $v"
                    prefs.edit().putInt(key, v).apply()
                }
                override fun onStartTrackingTouch(sb: SeekBar?) {}
                override fun onStopTrackingTouch(sb: SeekBar?) {}
            })
        })
        return box
    }

    private fun buildUi() {
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16), dp(16), dp(16), dp(32))
        }

        root.addView(TextView(this).apply {
            text = "PNG Flutuante"
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 26f)
            setTypeface(typeface, android.graphics.Typeface.BOLD)
        })
        root.addView(note("Seu PNG flutua sobre qualquer app, dá um pulinho quando você fala e troca de expressão com um toque."))

        // 1) Expressões
        root.addView(title("1. Suas expressões"))
        root.addView(note("Cada expressão tem 2 PNGs: o parado (quando você está quieto) e o falando (quando você fala). Use PNGs com fundo transparente e do mesmo tamanho. Máximo de 8. Toque no PNG flutuante para trocar de expressão."))
        exprList = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        root.addView(exprList)
        nameField = EditText(this).apply {
            hint = "Nome da expressão (ex.: feliz)"
            setSingleLine()
        }
        root.addView(nameField)
        root.addView(button("1. Escolher PNG parado (boca fechada)") { pickIdle.launch("image/*") })
        root.addView(button("2. Escolher PNG falando (boca aberta)") { pickTalk.launch("image/*") })
        pickedInfo = note("")
        updatePicked()
        root.addView(pickedInfo)
        root.addView(button("3. Salvar expressão") { saveExpression() })

        // 2) Ajustes
        root.addView(title("2. Ajustes"))
        root.addView(slider("Tamanho do PNG (dp)", "size_dp", 60, 300, 140))
        root.addView(slider("Sensibilidade do microfone", "sensitivity", 0, 100, 60))
        root.addView(note("O tamanho vale na próxima vez que iniciar. A sensibilidade só vale no modo sozinho; em chamada, quem detecta a fala é o servidor."))

        // 3) Iniciar sozinho
        root.addView(title("3. Usar sozinho (gravar vídeo)"))
        root.addView(button("Iniciar PNG flutuante") { start(false) })

        // 4) Chamada
        root.addView(title("4. Chamada com amigos"))
        root.addView(note("Todos usam a mesma URL, chave, segredo e nome de sala (conta grátis em livekit.io). Veja o LEIAME."))
        root.addView(field("URL (wss://seuprojeto.livekit.cloud)", "lk_url"))
        root.addView(field("API Key", "lk_key"))
        root.addView(field("API Secret", "lk_secret", secret = true))
        root.addView(field("Nome da sala", "lk_room"))
        root.addView(field("Seu nome", "display_name"))
        root.addView(button("Entrar na chamada") { start(true) })

        // Parar
        root.addView(title("Parar"))
        root.addView(button("Parar tudo") {
            startService(Intent(this, OverlayService::class.java).setAction(OverlayService.ACTION_STOP))
        })

        setContentView(ScrollView(this).apply { addView(root) })
    }

    private fun refreshList() {
        exprList.removeAllViews()
        val items = store.list()
        if (items.isEmpty()) {
            exprList.addView(note("Nenhuma expressão ainda."))
            return
        }
        for (ex in items) {
            val row = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setPadding(0, dp(4), 0, dp(4))
            }
            row.addView(ImageView(this).apply {
                setImageBitmap(store.bitmap(ex.id))
                scaleType = ImageView.ScaleType.FIT_CENTER
                layoutParams = LinearLayout.LayoutParams(dp(56), dp(56))
            })
            store.bitmap(ex.id, true)?.let { talk ->
                row.addView(ImageView(this).apply {
                    setImageBitmap(talk)
                    scaleType = ImageView.ScaleType.FIT_CENTER
                    layoutParams = LinearLayout.LayoutParams(dp(56), dp(56)).apply { leftMargin = dp(6) }
                })
            }
            row.addView(TextView(this).apply {
                text = ex.name + if (ex.id == store.currentId) "  (atual)" else ""
                setPadding(dp(12), 0, dp(12), 0)
                layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
            })
            row.addView(Button(this).apply {
                text = "Excluir"
                setOnClickListener { store.remove(ex.id); refreshList() }
            })
            exprList.addView(row)
        }
    }

    // ------------------------------------------------------------- iniciar

    private fun hasMic() =
        ContextCompat.checkSelfPermission(this, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED

    private fun start(call: Boolean) {
        // salva os campos da chamada
        val ed = prefs.edit()
        callFields.forEach { (k, v) -> ed.putString(k, v.text.toString().trim()) }
        ed.apply()

        if (store.list().isEmpty()) {
            toast("Adicione pelo menos uma expressão")
            return
        }
        if (call) {
            val missing = listOf("lk_url", "lk_key", "lk_secret", "lk_room").any { prefs.getString(it, "").isNullOrEmpty() }
            if (missing) {
                toast("Preencha URL, chave, segredo e sala")
                return
            }
        }
        if (!Settings.canDrawOverlays(this)) {
            toast("Ative \"Sobrepor a outros apps\" para este app e volte")
            startActivity(
                Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:$packageName"))
            )
            return
        }
        if (!hasMic() || (Build.VERSION.SDK_INT >= 33 && !hasNotifications())) {
            pendingCall = call
            val perms = mutableListOf(Manifest.permission.RECORD_AUDIO)
            if (Build.VERSION.SDK_INT >= 33) perms += Manifest.permission.POST_NOTIFICATIONS
            askPermissions.launch(perms.toTypedArray())
            return
        }
        startOverlay(call)
    }

    private fun hasNotifications() =
        ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED

    private fun startOverlay(call: Boolean) {
        ContextCompat.startForegroundService(
            this,
            Intent(this, OverlayService::class.java)
                .setAction(OverlayService.ACTION_START)
                .putExtra(OverlayService.EXTRA_CALL, call)
        )
        toast(if (call) "Entrando na chamada..." else "PNG flutuante iniciado")
        moveTaskToBack(true)
    }

    private fun toast(msg: String) = Toast.makeText(this, msg, Toast.LENGTH_LONG).show()
}
