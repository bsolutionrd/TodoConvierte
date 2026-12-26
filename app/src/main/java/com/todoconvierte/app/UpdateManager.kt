package com.todoconvierte.app

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.app.Notification
import android.app.job.JobInfo
import android.app.job.JobParameters
import android.app.job.JobScheduler
import android.app.job.JobService
import android.content.ComponentName
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream
import java.net.HttpURLConnection
import java.net.URL
import java.util.concurrent.TimeUnit

// ---------------------------------------------------------------------------
// Actualización dentro de la app (desde 1.1.0).
//
// La red se usa SOLO para esto: consultar la última Release en GitHub y
// descargar su APK. Las conversiones siguen siendo 100% offline y ningún
// archivo del usuario sale del teléfono.
// ---------------------------------------------------------------------------

data class UpdateInfo(
    val version: String,
    val notes: String,
    val apkUrl: String,
    val apkName: String,
    val apkSize: Long
)

object UpdateManager {

    private const val LATEST_URL =
        "https://api.github.com/repos/bsolutionrd/TodoConvierte/releases/latest"
    private const val CHANNEL_ID = "actualizaciones"
    private const val NOTIF_ID = 1100
    const val EXTRA_OPEN_UPDATE = "open_update"

    fun prefs(context: Context) =
        context.getSharedPreferences("todoconvierte", Context.MODE_PRIVATE)

    fun autoEnabled(context: Context): Boolean =
        prefs(context).getBoolean("autoUpdate", true)

    fun currentVersion(context: Context): String = try {
        context.packageManager.getPackageInfo(context.packageName, 0).versionName ?: "0.0.0"
    } catch (e: Exception) {
        "0.0.0"
    }

    /** Compara versiones tipo 1.2.3. Devuelve >0 si a es mayor que b. */
    fun compareVersions(a: String, b: String): Int {
        val pa = a.removePrefix("v").split(".").map { it.filter { c -> c.isDigit() }.toIntOrNull() ?: 0 }
        val pb = b.removePrefix("v").split(".").map { it.filter { c -> c.isDigit() }.toIntOrNull() ?: 0 }
        for (i in 0 until maxOf(pa.size, pb.size)) {
            val d = (pa.getOrElse(i) { 0 }) - (pb.getOrElse(i) { 0 })
            if (d != 0) return d
        }
        return 0
    }

    /** Consulta GitHub. Devuelve la info si hay versión nueva, null si no. Lanza en error de red. */
    fun fetchUpdate(context: Context): UpdateInfo? {
        val conn = URL(LATEST_URL).openConnection() as HttpURLConnection
        conn.connectTimeout = 15000
        conn.readTimeout = 15000
        conn.setRequestProperty("Accept", "application/vnd.github+json")
        conn.setRequestProperty("User-Agent", "TodoConvierte-Android")
        try {
            if (conn.responseCode != 200) {
                throw IllegalStateException("GitHub respondió ${conn.responseCode}")
            }
            val json = JSONObject(conn.inputStream.bufferedReader().use { it.readText() })
            val tag = json.optString("tag_name").removePrefix("v").trim()
            if (tag.isBlank()) return null
            if (compareVersions(tag, currentVersion(context)) <= 0) return null
            val assets = json.optJSONArray("assets") ?: return null
            for (i in 0 until assets.length()) {
                val asset = assets.getJSONObject(i)
                val name = asset.optString("name")
                if (name.endsWith(".apk", ignoreCase = true)) {
                    return UpdateInfo(
                        version = tag,
                        notes = json.optString("body").trim()
                            .ifBlank { "Nueva versión de TodoConvierte." },
                        apkUrl = asset.optString("browser_download_url"),
                        apkName = name,
                        apkSize = asset.optLong("size")
                    )
                }
            }
            return null
        } finally {
            conn.disconnect()
        }
    }

    /** Comprueba y, si hay versión nueva y el aviso está activo, notifica una vez por versión. */
    fun checkAndNotify(context: Context): UpdateInfo? {
        val info = fetchUpdate(context) ?: return null
        if (autoEnabled(context)) notify(context, info)
        return info
    }

    fun notify(context: Context, info: UpdateInfo) {
        val p = prefs(context)
        if (p.getString("notifiedVersion", null) == info.version) return

        val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            nm.createNotificationChannel(
                NotificationChannel(
                    CHANNEL_ID, "Actualizaciones", NotificationManager.IMPORTANCE_DEFAULT
                ).apply { description = "Aviso cuando hay una versión nueva de TodoConvierte" }
            )
        }
        if (Build.VERSION.SDK_INT >= 33 &&
            context.checkSelfPermission(android.Manifest.permission.POST_NOTIFICATIONS) !=
            PackageManager.PERMISSION_GRANTED
        ) {
            // Sin permiso no se notifica; el aviso dentro de la app sigue funcionando.
            // No marcamos como notificada: si luego concede el permiso, se avisa.
            return
        }
        val intent = Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
            putExtra(EXTRA_OPEN_UPDATE, true)
        }
        val pending = PendingIntent.getActivity(
            context, NOTIF_ID, intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val notification = Notification.Builder(context, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.stat_sys_download_done)
            .setContentTitle("TodoConvierte ${info.version} disponible")
            .setContentText("Toca para ver las novedades y actualizar dentro de la app.")
            .setStyle(Notification.BigTextStyle().bigText(info.notes))
            .setContentIntent(pending)
            .setAutoCancel(true)
            .build()
        try {
            nm.notify(NOTIF_ID, notification)
            p.edit().putString("notifiedVersion", info.version).apply()
        } catch (e: SecurityException) {
            // Permiso revocado entre la comprobación y el envío: se ignora.
        }
    }

    /** Descarga el APK a la caché interna con progreso 0..100. */
    fun downloadApk(context: Context, info: UpdateInfo, onProgress: (Int) -> Unit): File {
        val dir = File(context.cacheDir, "updates").apply { mkdirs() }
        // Limpiar APK viejos de actualizaciones anteriores.
        dir.listFiles()?.forEach { if (it.name != info.apkName) it.delete() }
        val dest = File(dir, info.apkName)
        val conn = URL(info.apkUrl).openConnection() as HttpURLConnection
        conn.connectTimeout = 20000
        conn.readTimeout = 30000
        conn.setRequestProperty("User-Agent", "TodoConvierte-Android")
        conn.instanceFollowRedirects = true
        try {
            if (conn.responseCode !in 200..299) {
                throw IllegalStateException("La descarga respondió ${conn.responseCode}")
            }
            val total = if (conn.contentLengthLong > 0) conn.contentLengthLong else info.apkSize
            conn.inputStream.use { input ->
                FileOutputStream(dest).use { output ->
                    val buffer = ByteArray(64 * 1024)
                    var done = 0L
                    var lastPct = -1
                    while (true) {
                        val read = input.read(buffer)
                        if (read <= 0) break
                        output.write(buffer, 0, read)
                        done += read
                        if (total > 0) {
                            val pct = (done * 100 / total).toInt().coerceIn(0, 100)
                            if (pct != lastPct) {
                                lastPct = pct
                                onProgress(pct)
                            }
                        }
                    }
                }
            }
        } finally {
            conn.disconnect()
        }
        if (info.apkSize > 0 && dest.length() != info.apkSize) {
            dest.delete()
            throw IllegalStateException("La descarga quedó incompleta. Inténtalo otra vez.")
        }
        onProgress(100)
        return dest
    }

    private const val JOB_ID = 1101

    /** Programa la comprobación diaria en segundo plano (solo con red). */
    fun scheduleDailyCheck(context: Context) {
        try {
            val scheduler =
                context.getSystemService(Context.JOB_SCHEDULER_SERVICE) as JobScheduler
            val job = JobInfo.Builder(
                JOB_ID, ComponentName(context, UpdateJobService::class.java)
            )
                .setPeriodic(TimeUnit.DAYS.toMillis(1))
                .setRequiredNetworkType(JobInfo.NETWORK_TYPE_ANY)
                .setPersisted(true)
                .build()
            scheduler.schedule(job)
        } catch (e: Exception) {
            // Si el sistema no lo programa, queda la comprobación al abrir.
        }
    }
}

/** Trabajo diario en segundo plano: busca actualización y notifica si hay. */
class UpdateJobService : JobService() {
    override fun onStartJob(params: JobParameters?): Boolean {
        Thread {
            try {
                if (UpdateManager.autoEnabled(applicationContext)) {
                    UpdateManager.checkAndNotify(applicationContext)
                }
            } catch (e: Exception) {
                // Sin red o GitHub caído: se reintenta en la próxima ventana.
            } finally {
                jobFinished(params, false)
            }
        }.start()
        return true
    }

    override fun onStopJob(params: JobParameters?): Boolean = true
}
