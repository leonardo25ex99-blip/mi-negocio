package com.leonardo.minegocio.generador

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import androidx.work.Worker
import androidx.work.WorkerParameters
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder

/** Revisa en segundo plano si hay solicitudes nuevas de activación y avisa con una notificación. */
class RevisarSolicitudes(ctx: Context, params: WorkerParameters) : Worker(ctx, params) {

    companion object {
        const val PREFS = "generador_sesion"
        const val CANAL = "solicitudes"
    }

    override fun doWork(): Result {
        val p = applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val rt = p.getString("rt", null) ?: return Result.success()
        val key = p.getString("key", null) ?: return Result.success()
        val project = p.getString("project", null) ?: return Result.success()
        return try {
            // 1. Obtener un token de acceso con la sesión guardada
            val tok = post(
                "https://securetoken.googleapis.com/v1/token?key=" + key,
                "grant_type=refresh_token&refresh_token=" + URLEncoder.encode(rt, "UTF-8")
            )
            val idToken = tok.getString("id_token")
            p.edit().putString("rt", tok.optString("refresh_token", rt)).apply()

            // 2. Leer las cuentas
            val ultimo = p.getLong("ultimo", System.currentTimeMillis())
            var maximo = ultimo
            val nuevas = mutableListOf<String>()
            var pageToken = ""
            do {
                var url = "https://firestore.googleapis.com/v1/projects/" + project +
                    "/databases/(default)/documents/mn_cuentas?pageSize=300"
                if (pageToken.isNotEmpty()) url += "&pageToken=" + URLEncoder.encode(pageToken, "UTF-8")
                val r = get(url, idToken)
                val docs = r.optJSONArray("documents")
                if (docs != null) {
                    for (i in 0 until docs.length()) {
                        val f = docs.getJSONObject(i).optJSONObject("fields") ?: continue
                        val sol = numero(f.optJSONObject("solicitado"))
                        if (sol > ultimo) {
                            val nombre = texto(f.optJSONObject("nombre"))
                            val negocio = texto(f.optJSONObject("negocio"))
                            nuevas.add(if (negocio.isNotEmpty()) "$nombre ($negocio)" else nombre)
                            if (sol > maximo) maximo = sol
                        }
                    }
                }
                pageToken = r.optString("nextPageToken", "")
            } while (pageToken.isNotEmpty())

            if (nuevas.isNotEmpty()) {
                avisar(nuevas)
                p.edit().putLong("ultimo", maximo).apply()
            }
            Result.success()
        } catch (e: java.io.IOException) {
            Result.retry()
        } catch (e: Exception) {
            Result.success()
        }
    }

    private fun numero(v: JSONObject?): Long {
        if (v == null) return 0L
        if (v.has("integerValue")) return v.optString("integerValue", "0").toLongOrNull() ?: 0L
        if (v.has("doubleValue")) return v.optDouble("doubleValue", 0.0).toLong()
        return 0L
    }

    private fun texto(v: JSONObject?): String = v?.optString("stringValue", "") ?: ""

    private fun avisar(nuevas: List<String>) {
        val ctx = applicationContext
        if (Build.VERSION.SDK_INT >= 33 &&
            ContextCompat.checkSelfPermission(ctx, Manifest.permission.POST_NOTIFICATIONS)
            != PackageManager.PERMISSION_GRANTED
        ) return
        val nm = ctx.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        if (Build.VERSION.SDK_INT >= 26) {
            nm.createNotificationChannel(
                NotificationChannel(CANAL, "Solicitudes de activación", NotificationManager.IMPORTANCE_HIGH)
            )
        }
        val abrir = PendingIntent.getActivity(
            ctx, 0,
            Intent(ctx, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val titulo = if (nuevas.size == 1) "Nueva solicitud de activación" else "${nuevas.size} solicitudes de activación"
        val n = NotificationCompat.Builder(ctx, CANAL)
            .setSmallIcon(R.drawable.ic_notificacion)
            .setContentTitle(titulo)
            .setContentText(nuevas.joinToString(", "))
            .setStyle(NotificationCompat.BigTextStyle().bigText(nuevas.joinToString("\n")))
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setAutoCancel(true)
            .setContentIntent(abrir)
            .build()
        NotificationManagerCompat.from(ctx).notify(1001, n)
    }

    private fun post(url: String, body: String): JSONObject {
        val c = URL(url).openConnection() as HttpURLConnection
        c.requestMethod = "POST"
        c.doOutput = true
        c.connectTimeout = 15000
        c.readTimeout = 15000
        c.setRequestProperty("Content-Type", "application/x-www-form-urlencoded")
        c.outputStream.use { it.write(body.toByteArray()) }
        return leer(c)
    }

    private fun get(url: String, token: String): JSONObject {
        val c = URL(url).openConnection() as HttpURLConnection
        c.connectTimeout = 15000
        c.readTimeout = 15000
        c.setRequestProperty("Authorization", "Bearer " + token)
        return leer(c)
    }

    private fun leer(c: HttpURLConnection): JSONObject {
        val code = c.responseCode
        val txt = (if (code in 200..299) c.inputStream else c.errorStream)
            ?.bufferedReader()?.use { it.readText() } ?: "{}"
        c.disconnect()
        if (code !in 200..299) throw IllegalStateException("HTTP $code")
        return JSONObject(txt)
    }
}
