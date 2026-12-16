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

    /** Lê a imagem escolhida, reduz para no máximo 512 px e guarda como PNG. */
    fun add(name: String, uri: Uri): Expression? {
        val bmp = decode(uri) ?: return null
        val id = UUID.randomUUID().toString().replace("-", "").take(8)
        File(dir, "$id.png").outputStream().use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }
        cache[id] = bmp
        val e = Expression(id, name)
        val ed = prefs.edit().putString("expr_json", toJson(list() + e))
        if (currentId == null) ed.putString("current", id)
        ed.apply()
        return e
    }

    fun remove(id: String) {
        File(dir, "$id.png").delete()
        cache.remove(id)
        val rest = list().filter { it.id != id }
        val ed = prefs.edit().putString("expr_json", toJson(rest))
        if (currentId == id) ed.putString("current", rest.firstOrNull()?.id)
        ed.apply()
    }

    fun bitmap(id: String): Bitmap? {
        cache[id]?.let { return it }
        val f = File(dir, "$id.png")
        if (!f.exists()) return null
        val b = BitmapFactory.decodeFile(f.path) ?: return null
        cache[id] = b
        return b
    }

    /** PNG pequeno (até ~256 px) para enviar aos amigos pela chamada. */
    fun sendBytes(id: String): ByteArray? {
        val src = bitmap(id) ?: return null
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
