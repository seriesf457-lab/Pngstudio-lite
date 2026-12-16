package com.example.pngtuber

import android.content.Context
import android.content.SharedPreferences

/**
 * Configurações compartilhadas entre a tela principal e o serviço flutuante.
 *
 * Chaves usadas:
 *  expr_json, current   -> lista de expressões e a expressão atual
 *  size_dp, sensitivity -> tamanho do PNG e sensibilidade do microfone
 *  lk_url, lk_key, lk_secret, lk_room, display_name, identity -> chamada (LiveKit)
 *  pos_<avatar>_x / _y  -> posição de cada janelinha flutuante
 */
object Prefs {
    fun get(ctx: Context): SharedPreferences =
        ctx.applicationContext.getSharedPreferences("pngtuber", Context.MODE_PRIVATE)
}
