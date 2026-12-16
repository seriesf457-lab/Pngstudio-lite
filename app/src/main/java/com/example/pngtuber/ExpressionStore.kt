package com.example.pngtuber

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.io.File
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap

data class Expression(val id: String, val name: String)

private const val MAX_STORE = 512

fun scaleDown(src: Bitmap, max: Int): Bitmap {
    val m = maxOf(src.width, src.height)
    if (m <= max) return src
    val r = max.toFloat() / m
    return Bitmap.createScaledBitmap(
        src,
        (src.width * r).toInt().coerceAtLeast(1),
        (src.height * r).toInt().coerceAtLeast(1),
        true
    )
}

/** Guarda os PNGs das expressões em arquivos internos do app. */
class ExpressionStore(private val ctx: Context) {

    private val prefs = Prefs.get(ctx)
    private val dir = File(ctx.filesDir, "expr").also { it.mkdirs() }
    private val cache = ConcurrentHashMap<String, Bitmap>()

    var currentId: String?
        get() = prefs.getString("current", null)
        set(v) {
            prefs.edit().putString("current", v).apply()
        }

    fun list(): List<Expression> {
        val raw = prefs.getString("expr_json", "[]") ?: "[]"
        val arr = try { JSONArray(raw) } catch (e: Exception) { JSONArray() }
        return (0 until arr.length()).map {
            val o = arr.getJSONObject(it)
            Expression(o.getString("id"), o.getString("name"))
        }
    }

    private fun toJson(items: List<Expression>): String {
        val arr = JSONArray()
        items.forEach { arr.put(JSONObject().put("id", it.id).put("name", it.name)) }
        return arr.toString()
    }

    private fun key(id: String, talk: Boolean) = if (talk) "${id}_talk" else id

    private fun save(id: String, talk: Boolean, bmp: Bitmap) {
        val k = key(id, talk)
        File(dir, "$k.png").outputStream().use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }
        cache[k] = bmp
    }

    /**
     * Guarda uma expressão com dois PNGs: [idleUri] (quieto) e [talkUri] (falando, opcional).
     * Cada imagem é reduzida para no máximo 512 px.
     */
    fun add(name: String, idleUri: Uri, talkUri: Uri? = null): Expression? {
        val idle = decode(idleUri) ?: return null
        val talk = if (talkUri != null) (decode(talkUri) ?: return null) else null
        val id = UUID.randomUUID().toString().replace("-", "").take(8)
        save(id, false, idle)
        if (talk != null) save(id, true, talk)
        val e = Expression(id, name)
        val ed = prefs.edit().putString("expr_json", toJson(list() + e))
        if (currentId == null) ed.putString("current", id)
        ed.apply()
        return e
    }

    fun remove(id: String) {
        File(dir, "$id.png").delete()
        File(dir, "${id}_talk.png").delete()
        cache.remove(id)
        cache.remove(key(id, true))
        val rest = list().filter { it.id != id }
        val ed = prefs.edit().putString("expr_json", toJson(rest))
        if (currentId == id) ed.putString("current", rest.firstOrNull()?.id)
        ed.apply()
    }

    /** PNG da expressão: [talk] = false é o "quieto", true é o "falando" (pode não existir). */
    fun bitmap(id: String, talk: Boolean = false): Bitmap? {
        val k = key(id, talk)
        cache[k]?.let { return it }
        val f = File(dir, "$k.png")
        if (!f.exists()) return null
        val b = BitmapFactory.decodeFile(f.path) ?: return null
        cache[k] = b
        return b
    }

    /** Bitmap a mostrar agora: o "falando" se estiver falando e existir, senão o "quieto". */
    fun shown(id: String?, speaking: Boolean): Bitmap? {
        if (id == null) return null
        if (speaking) bitmap(id, true)?.let { return it }
        return bitmap(id)
    }

    /** PNG pequeno (até ~256 px) para enviar aos amigos pela chamada. */
    fun sendBytes(id: String, talk: Boolean = false): ByteArray? {
        val src = bitmap(id, talk) ?: return null
        var size = 256
        while (true) {
            val out = ByteArrayOutputStream()
            scaleDown(src, size).compress(Bitmap.CompressFormat.PNG, 100, out)
            if (out.size() <= 150_000 || size <= 96) return out.toByteArray()
            size = size * 3 / 4
        }
    }

    private fun decode(uri: Uri): Bitmap? {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        ctx.contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, bounds) }
        var sample = 1
        while (maxOf(bounds.outWidth, bounds.outHeight) / sample > MAX_STORE * 2) sample *= 2
        val opts = BitmapFactory.Options().apply { inSampleSize = sample }
        val raw = ctx.contentResolver.openInputStream(uri)?.use {
            BitmapFactory.decodeStream(it, null, opts)
        } ?: return null
        return scaleDown(raw, MAX_STORE)
    }
}
