package com.todoconvierte.app

import android.app.Activity
import android.app.AlertDialog
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.content.SharedPreferences
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.graphics.pdf.PdfDocument
import android.graphics.pdf.PdfRenderer
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Environment
import android.os.ParcelFileDescriptor
import android.provider.DocumentsContract
import android.provider.MediaStore
import android.provider.Settings
import android.provider.OpenableColumns
import android.text.TextUtils
import android.view.Gravity
import android.view.View
import android.view.WindowInsets
import android.view.ViewGroup
import android.widget.Button
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import com.arthenica.ffmpegkit.FFmpegKit
import com.arthenica.ffmpegkit.ReturnCode
import com.tom_roush.pdfbox.android.PDFBoxResourceLoader
import com.tom_roush.pdfbox.multipdf.PDFMergerUtility
import com.tom_roush.pdfbox.multipdf.Splitter
import com.tom_roush.pdfbox.pdmodel.PDDocument
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream
import java.io.InputStream
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.CountDownLatch
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

// ---------------------------------------------------------------------------
// TodoConvierte 1.1.0 — conversiones 100% offline; la red solo se usa
// para buscar y descargar actualizaciones desde GitHub Releases.
// Diseño aprobado (vista previa 2): blanco limpio, azul índigo, convertidor
// primero, plano, radio 8dp, sin degradados ni brillo.
// ---------------------------------------------------------------------------

data class Tool(
    val id: String,
    val title: String,
    val desc: String,
    val category: String,
    val icon: String,
    val mime: String,
    val multiple: Boolean = false,
    val options: List<String> = emptyList()
)

data class PickedFile(val uri: Uri, val name: String, val size: Long)

data class OutputFile(val uri: Uri, val name: String, val size: Long)

class MainActivity : Activity() {

    private lateinit var prefs: SharedPreferences
    private lateinit var root: LinearLayout
    private lateinit var content: FrameLayout
    private lateinit var bottomBar: LinearLayout

    private var tab = "inicio"
    private var currentTool: Tool? = null
    private var picked: List<PickedFile> = emptyList()
    private var selectedOption: String = ""
    private var fromFormat = "JPG"
    private var toFormat = "PNG"
    private var converting = false

    private val reqPick = 1001
    private val reqFolder = 1002
    private val reqNotif = 1003
    private var pendingInstall: File? = null
    private var pendingTool: Tool? = null
    private var pendingGenericConvert = false

    private val dark: Boolean get() = prefs.getBoolean("dark", false)
    private val bg get() = if (dark) Color.parseColor("#0E1526") else Color.WHITE
    private val surface get() = if (dark) Color.parseColor("#182238") else Color.parseColor("#F2F5FA")
    private val ink get() = if (dark) Color.WHITE else Color.parseColor("#16233F")
    private val muted get() = if (dark) Color.parseColor("#A9B6D3") else Color.parseColor("#5B6B8C")
    private val accent get() = Color.parseColor("#3556D4")
    private val sky get() = Color.parseColor("#38BDF8")
    private val border get() = if (dark) Color.parseColor("#263354") else Color.parseColor("#E2E8F2")

    private val tools = listOf(
        Tool("img", "Convertir imagen", "JPG, PNG, WebP y HEIC entre sí", "Imágenes", "🖼", "image/*", options = listOf("JPG", "PNG", "WEBP")),
        Tool("imgpdf", "Imagen a PDF", "Una o varias fotos en un solo PDF", "Imágenes", "📄", "image/*", multiple = true),
        Tool("pdfimg", "PDF a imagen", "Cada página como imagen JPG o PNG", "PDF", "🖼", "application/pdf", options = listOf("JPG", "PNG")),
        Tool("merge", "Unir PDF", "Junta varios PDF en uno solo", "PDF", "📚", "application/pdf", multiple = true),
        Tool("split", "Dividir PDF", "Un PDF por cada página", "PDF", "✂", "application/pdf"),
        Tool("pdfzip", "Comprimir PDF", "Reduce el peso del PDF", "PDF", "🗜", "application/pdf", options = listOf("Media", "Alta")),
        Tool("photozip", "Comprimir foto", "Menos peso, misma foto", "Comprimir", "📷", "image/*", options = listOf("Baja", "Media", "Alta")),
        Tool("videozip", "Comprimir video", "Reduce el peso del video", "Comprimir", "🎬", "video/*", options = listOf("Baja", "Media", "Alta")),
        Tool("audiomp3", "Audio a MP3", "Convierte cualquier audio a MP3", "Audio", "🎵", "audio/*", options = listOf("128 kbps", "192 kbps", "320 kbps")),
        Tool("videomp3", "Video a MP3", "Extrae el audio del video", "Video", "🎧", "video/*", options = listOf("128 kbps", "192 kbps", "320 kbps")),
        Tool("videogif", "Video a GIF", "Crea un GIF animado del video", "Video", "🎞", "video/*", options = listOf("480 px", "720 px"))
    )

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        prefs = getSharedPreferences("todoconvierte", Context.MODE_PRIVATE)
        PDFBoxResourceLoader.init(applicationContext)
        buildShell()
        showInicio()
        UpdateManager.scheduleDailyCheck(this)
        if (intent?.getBooleanExtra(UpdateManager.EXTRA_OPEN_UPDATE, false) == true) {
            checkForUpdate(manual = true)
        } else if (UpdateManager.autoEnabled(this)) {
            checkForUpdate(manual = false)
        }
        maybeAskNotificationPermission()
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        if (intent.getBooleanExtra(UpdateManager.EXTRA_OPEN_UPDATE, false)) {
            checkForUpdate(manual = true)
        }
    }

    override fun onResume() {
        super.onResume()
        // Si volvió de conceder el permiso de instalar, seguimos con la instalación.
        val apk = pendingInstall
        if (apk != null && apk.exists() && packageManager.canRequestPackageInstalls()) {
            pendingInstall = null
            installApk(apk)
        }
    }

    // ----------------------------- utilidades UI -----------------------------

    private fun dp(v: Int): Int = (v * resources.displayMetrics.density).roundToInt()

    private fun rounded(fill: Int, stroke: Int? = null, radius: Int = 8, dashed: Boolean = false): GradientDrawable {
        val d = GradientDrawable()
        d.shape = GradientDrawable.RECTANGLE
        d.cornerRadius = dp(radius).toFloat()
        d.setColor(fill)
        if (stroke != null) {
            if (dashed) d.setStroke(dp(2), stroke, dp(6).toFloat(), dp(4).toFloat())
            else d.setStroke(dp(1), stroke)
        }
        return d
    }

    private fun text(s: String, size: Float, color: Int = ink, bold: Boolean = false): TextView {
        val t = TextView(this)
        t.text = s
        t.textSize = size
        t.setTextColor(color)
        if (bold) t.typeface = Typeface.DEFAULT_BOLD
        return t
    }

    private fun lp(w: Int, h: Int, top: Int = 0, bottom: Int = 0, left: Int = 0, right: Int = 0): LinearLayout.LayoutParams {
        val p = LinearLayout.LayoutParams(w, h)
        p.topMargin = dp(top); p.bottomMargin = dp(bottom); p.leftMargin = dp(left); p.rightMargin = dp(right)
        return p
    }

    private fun column(padding: Int = 20): LinearLayout {
        val l = LinearLayout(this)
        l.orientation = LinearLayout.VERTICAL
        l.setPadding(dp(padding), dp(padding), dp(padding), dp(padding))
        return l
    }

    private fun scroll(child: View): ScrollView {
        val s = ScrollView(this)
        s.setBackgroundColor(bg)
        s.addView(child, ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        return s
    }

    private fun primaryButton(label: String, onClick: () -> Unit): Button {
        val b = Button(this)
        b.text = label
        b.textSize = 17f
        b.isAllCaps = false
        b.typeface = Typeface.DEFAULT_BOLD
        b.setTextColor(Color.WHITE)
        b.background = rounded(accent)
        b.setOnClickListener { onClick() }
        return b
    }

    private fun ghostButton(label: String, onClick: () -> Unit): Button {
        val b = Button(this)
        b.text = label
        b.textSize = 15f
        b.isAllCaps = false
        b.setTextColor(accent)
        b.background = rounded(surface, border)
        b.setOnClickListener { onClick() }
        return b
    }

    private fun chip(label: String, selected: Boolean, onClick: () -> Unit): TextView {
        val t = text(label, 15f, if (selected) Color.WHITE else ink, selected)
        t.gravity = Gravity.CENTER
        t.setPadding(dp(18), dp(10), dp(18), dp(10))
        t.background = rounded(if (selected) accent else surface, if (selected) null else border, 20)
        t.isClickable = true
        t.setOnClickListener { onClick() }
        return t
    }

    private fun toast(msg: String) = Toast.makeText(this, msg, Toast.LENGTH_LONG).show()

    private fun fmtSize(bytes: Long): String = when {
        bytes < 1024 -> "$bytes B"
        bytes < 1024 * 1024 -> String.format(Locale.US, "%.0f KB", bytes / 1024.0)
        else -> String.format(Locale.US, "%.1f MB", bytes / (1024.0 * 1024.0)).replace('.', ',')
    }

    // ------------------------------- estructura ------------------------------

    private fun buildShell() {
        root = LinearLayout(this)
        root.orientation = LinearLayout.VERTICAL
        root.setBackgroundColor(bg)
        content = FrameLayout(this)
        root.addView(content, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))
        bottomBar = LinearLayout(this)
        bottomBar.orientation = LinearLayout.HORIZONTAL
        bottomBar.setBackgroundColor(bg)
        bottomBar.setPadding(dp(8), dp(6), dp(8), dp(10))
        root.addView(bottomBar, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        // targetSdk 35 dibuja edge-to-edge: sin esto el encabezado choca con
        // la barra de estado. El padding de insets en la raíz protege todas
        // las pantallas arriba y la barra inferior abajo.
        root.setOnApplyWindowInsetsListener { v, insets ->
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                val bars = insets.getInsets(WindowInsets.Type.systemBars())
                v.setPadding(bars.left, bars.top, bars.right, bars.bottom)
            } else {
                @Suppress("DEPRECATION")
                v.setPadding(
                    insets.systemWindowInsetLeft, insets.systemWindowInsetTop,
                    insets.systemWindowInsetRight, insets.systemWindowInsetBottom
                )
            }
            insets
        }
        setContentView(root)
        root.requestApplyInsets()
        refreshBottomBar()
    }

    private fun refreshBottomBar() {
        bottomBar.removeAllViews()
        bottomBar.setBackgroundColor(bg)
        val items = listOf(
            Triple("inicio", "⌂", "Inicio"),
            Triple("herramientas", "🧰", "Herramientas"),
            Triple("historial", "🕘", "Historial"),
            Triple("ajustes", "⚙", "Ajustes")
        )
        for ((id, icon, label) in items) {
            val cell = LinearLayout(this)
            cell.orientation = LinearLayout.VERTICAL
            cell.gravity = Gravity.CENTER
            cell.setPadding(0, dp(6), 0, dp(4))
            val active = tab == id
            val ic = text(icon, 20f, if (active) accent else muted)
            ic.gravity = Gravity.CENTER
            val lb = text(label, 12f, if (active) accent else muted, active)
            lb.gravity = Gravity.CENTER
            cell.addView(ic)
            cell.addView(lb)
            cell.isClickable = true
            cell.setOnClickListener {
                if (converting) return@setOnClickListener
                tab = id
                currentTool = null
                when (id) {
                    "inicio" -> showInicio()
                    "herramientas" -> showHerramientas()
                    "historial" -> showHistorial()
                    "ajustes" -> showAjustes()
                }
                refreshBottomBar()
            }
            bottomBar.addView(cell, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        }
    }

    private fun setScreen(view: View) {
        content.removeAllViews()
        content.addView(view, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
    }

    private fun header(parent: LinearLayout) {
        val row = LinearLayout(this)
        row.orientation = LinearLayout.HORIZONTAL
        row.gravity = Gravity.CENTER_VERTICAL
        val logoId = resources.getIdentifier("logo", "drawable", packageName)
        if (logoId != 0) {
            val iv = ImageView(this)
            iv.setImageResource(logoId)
            iv.background = rounded(Color.TRANSPARENT, null, 8)
            iv.clipToOutline = true
            row.addView(iv, lp(dp(44), dp(44), right = 12))
        }
        val col = LinearLayout(this)
        col.orientation = LinearLayout.VERTICAL
        col.addView(text("TodoConvierte", 22f, ink, true))
        col.addView(text("Conversiones 100% offline · tus archivos no salen del teléfono", 13f, muted))
        row.addView(col)
        parent.addView(row, lp(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT, bottom = 20))
    }

    // --------------------------------- Inicio --------------------------------

    private fun showInicio() {
        tab = "inicio"
        val col = column()
        header(col)

        // Zona punteada para elegir archivo
        val drop = LinearLayout(this)
        drop.orientation = LinearLayout.VERTICAL
        drop.gravity = Gravity.CENTER
        drop.setPadding(dp(20), dp(34), dp(20), dp(34))
        drop.background = rounded(surface, sky, 8, dashed = true)
        val dropIcon = text("⬆", 34f, accent, true); dropIcon.gravity = Gravity.CENTER
        val dropTitle = text(
            if (picked.isEmpty()) "Toca para elegir un archivo" else picked.joinToString(", ") { it.name },
            17f, ink, true
        )
        dropTitle.gravity = Gravity.CENTER
        dropTitle.maxLines = 2
        dropTitle.ellipsize = TextUtils.TruncateAt.END
        val dropSub = text(
            if (picked.isEmpty()) "Imagen, PDF, audio o video" else fmtSize(picked.sumOf { it.size }) + " · toca para cambiar",
            13f, muted
        )
        dropSub.gravity = Gravity.CENTER
        drop.addView(dropIcon); drop.addView(dropTitle); drop.addView(dropSub)
        drop.isClickable = true
        drop.setOnClickListener { pickGeneric() }
        col.addView(drop, lp(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT, bottom = 18))

        // Selector De → A con intercambio
        val row = LinearLayout(this)
        row.orientation = LinearLayout.HORIZONTAL
        row.gravity = Gravity.CENTER_VERTICAL
        row.addView(formatBox("De", fromFormat) { chooseFormat(true) },
            LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        val swap = text("⇄", 24f, Color.WHITE, true)
        swap.gravity = Gravity.CENTER
        swap.background = rounded(accent, null, 24)
        swap.isClickable = true
        swap.setOnClickListener {
            val tmp = fromFormat; fromFormat = toFormat; toFormat = tmp
            showInicio()
        }
        val swapLp = lp(dp(48), dp(48), left = 10, right = 10)
        row.addView(swap, swapLp)
        row.addView(formatBox("A", toFormat) { chooseFormat(false) },
            LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        col.addView(row, lp(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT, bottom = 18))

        col.addView(primaryButton("Convertir") { genericConvert() },
            lp(ViewGroup.LayoutParams.MATCH_PARENT, dp(56), bottom = 26))

        col.addView(text("Herramientas rápidas", 18f, ink, true),
            lp(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT, bottom = 10))
        for (tool in tools) col.addView(toolRow(tool))

        setScreen(scroll(col))
        refreshBottomBar()
    }

    private fun formatBox(label: String, value: String, onClick: () -> Unit): LinearLayout {
        val box = LinearLayout(this)
        box.orientation = LinearLayout.VERTICAL
        box.gravity = Gravity.CENTER
        box.setPadding(dp(12), dp(12), dp(12), dp(12))
        box.background = rounded(surface, border)
        val l = text(label, 12f, muted, true); l.gravity = Gravity.CENTER
        val v = text(value, 20f, ink, true); v.gravity = Gravity.CENTER
        box.addView(l); box.addView(v)
        box.isClickable = true
        box.setOnClickListener { onClick() }
        return box
    }

    private fun chooseFormat(isFrom: Boolean) {
        val formats = arrayOf("JPG", "PNG", "WEBP", "HEIC", "PDF", "MP3", "GIF", "MP4")
        AlertDialog.Builder(this)
            .setTitle(if (isFrom) "Formato de origen" else "Convertir a")
            .setItems(formats) { _, which ->
                if (isFrom) fromFormat = formats[which] else toFormat = formats[which]
                showInicio()
            }
            .show()
    }

    private fun toolRow(tool: Tool): LinearLayout {
        val row = LinearLayout(this)
        row.orientation = LinearLayout.HORIZONTAL
        row.gravity = Gravity.CENTER_VERTICAL
        row.setPadding(dp(16), dp(14), dp(16), dp(14))
        row.background = rounded(surface, border)
        val ic = text(tool.icon, 22f, accent)
        ic.gravity = Gravity.CENTER
        row.addView(ic, lp(dp(44), dp(44), right = 12))
        val col = LinearLayout(this)
        col.orientation = LinearLayout.VERTICAL
        col.addView(text(tool.title, 16f, ink, true))
        col.addView(text(tool.desc, 13f, muted))
        row.addView(col, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        row.addView(text("›", 22f, muted))
        row.isClickable = true
        row.setOnClickListener { openTool(tool) }
        val wrap = LinearLayout(this)
        wrap.orientation = LinearLayout.VERTICAL
        wrap.addView(row, lp(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT, bottom = 10))
        return wrap
    }

    // ------------------------------ Herramientas -----------------------------

    private fun showHerramientas() {
        tab = "herramientas"
        val col = column()
        header(col)
        col.addView(text("Herramientas", 20f, ink, true),
            lp(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT, bottom = 14))
        for (cat in listOf("Imágenes", "PDF", "Comprimir", "Audio", "Video")) {
            col.addView(text(cat, 15f, accent, true),
                lp(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT, top = 8, bottom = 8))
            for (tool in tools.filter { it.category == cat }) col.addView(toolRow(tool))
        }
        setScreen(scroll(col))
        refreshBottomBar()
    }

    // --------------------------- Pantalla de herramienta ---------------------

    private fun openTool(tool: Tool) {
        currentTool = tool
        picked = emptyList()
        selectedOption = when {
            tool.options.isEmpty() -> ""
            tool.id in listOf("photozip", "videozip", "pdfzip") ->
                prefs.getString("quality", "Media")?.takeIf { it in tool.options } ?: tool.options.first()
            else -> tool.options.first()
        }
        showTool(tool)
    }

    private fun showTool(tool: Tool, result: List<OutputFile>? = null, error: String? = null) {
        val col = column()
        val back = text("‹ Volver", 16f, accent, true)
        back.isClickable = true
        back.setOnClickListener { if (!converting) { currentTool = null; showInicio() } }
        col.addView(back, lp(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT, bottom = 14))
        col.addView(text("${tool.icon}  ${tool.title}", 24f, ink, true))
        col.addView(text(tool.desc + " · 100% offline", 14f, muted),
            lp(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT, bottom = 20))

        if (result != null) {
            val ok = LinearLayout(this)
            ok.orientation = LinearLayout.VERTICAL
            ok.gravity = Gravity.CENTER
            ok.setPadding(dp(20), dp(26), dp(20), dp(26))
            ok.background = rounded(surface, border)
            val check = text("✓", 40f, accent, true); check.gravity = Gravity.CENTER
            val listo = text("¡Listo!", 24f, ink, true); listo.gravity = Gravity.CENTER
            val before = picked.sumOf { it.size }
            val after = result.sumOf { it.size }
            val detail = text(
                result.joinToString("\n") { it.name } + "\n" + fmtSize(before) + " → " + fmtSize(after) +
                    if (before > 0 && after < before) "  (${((before - after) * 100 / before)}% menos)" else "",
                14f, muted
            )
            detail.gravity = Gravity.CENTER
            ok.addView(check); ok.addView(listo); ok.addView(detail)
            col.addView(ok, lp(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT, bottom = 18))
            col.addView(primaryButton("Compartir") { share(result) },
                lp(ViewGroup.LayoutParams.MATCH_PARENT, dp(54), bottom = 10))
            col.addView(ghostButton("Convertir otro") { picked = emptyList(); showTool(tool) },
                lp(ViewGroup.LayoutParams.MATCH_PARENT, dp(50), bottom = 10))
            col.addView(ghostButton("Ir a Inicio") { currentTool = null; picked = emptyList(); showInicio() },
                lp(ViewGroup.LayoutParams.MATCH_PARENT, dp(50)))
            setScreen(scroll(col))
            return
        }

        if (error != null) {
            val err = text("No se pudo convertir: $error", 14f, Color.parseColor("#D64545"))
            err.setPadding(dp(16), dp(14), dp(16), dp(14))
            err.background = rounded(surface, border)
            col.addView(err, lp(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT, bottom = 16))
        }

        val drop = LinearLayout(this)
        drop.orientation = LinearLayout.VERTICAL
        drop.gravity = Gravity.CENTER
        drop.setPadding(dp(20), dp(30), dp(20), dp(30))
        drop.background = rounded(surface, sky, 8, dashed = true)
        val dt = text(
            if (picked.isEmpty()) (if (tool.multiple) "Toca para elegir archivos" else "Toca para elegir un archivo")
            else picked.joinToString(", ") { it.name },
            16f, ink, true
        )
        dt.gravity = Gravity.CENTER; dt.maxLines = 3; dt.ellipsize = TextUtils.TruncateAt.END
        val ds = text(if (picked.isEmpty()) tool.desc else fmtSize(picked.sumOf { it.size }) + " · toca para cambiar", 13f, muted)
        ds.gravity = Gravity.CENTER
        drop.addView(dt); drop.addView(ds)
        drop.isClickable = true
        drop.setOnClickListener { if (!converting) pickForTool(tool) }
        col.addView(drop, lp(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT, bottom = 18))

        if (tool.options.isNotEmpty()) {
            col.addView(text(
                when (tool.id) {
                    "img", "pdfimg" -> "Formato destino"
                    "audiomp3", "videomp3" -> "Calidad de audio"
                    "videogif" -> "Ancho del GIF"
                    else -> "Nivel de compresión"
                }, 15f, ink, true),
                lp(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT, bottom = 10))
            val chips = LinearLayout(this)
            chips.orientation = LinearLayout.HORIZONTAL
            for (opt in tool.options) {
                chips.addView(chip(opt, opt == selectedOption) {
                    selectedOption = opt
                    showTool(tool)
                }, lp(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT, right = 10))
            }
            col.addView(chips, lp(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT, bottom = 22))
        }

        val progress = ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal)
        progress.max = 100
        progress.visibility = if (converting) View.VISIBLE else View.GONE
        progress.tag = "progress"
        col.addView(progress, lp(ViewGroup.LayoutParams.MATCH_PARENT, dp(10), bottom = 8))
        val status = text(if (converting) "Convirtiendo…" else "", 14f, muted)
        status.tag = "status"
        col.addView(status, lp(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT, bottom = 12))

        val btn = primaryButton(if (converting) "Convirtiendo…" else "Convertir") {
            if (converting) return@primaryButton
            if (picked.isEmpty()) { pickForTool(tool); return@primaryButton }
            runConversion(tool)
        }
        btn.isEnabled = !converting
        col.addView(btn, lp(ViewGroup.LayoutParams.MATCH_PARENT, dp(56)))
        setScreen(scroll(col))
    }

    private fun updateProgress(pct: Int, msg: String) {
        runOnUiThread {
            val p = content.findViewWithTag<ProgressBar>("progress")
            p?.visibility = View.VISIBLE
            p?.progress = pct.coerceIn(0, 100)
            content.findViewWithTag<TextView>("status")?.text = msg
        }
    }

    private fun share(outputs: List<OutputFile>) {
        try {
            val intent = if (outputs.size == 1) {
                Intent(Intent.ACTION_SEND).apply {
                    type = contentResolver.getType(outputs[0].uri) ?: "*/*"
                    putExtra(Intent.EXTRA_STREAM, outputs[0].uri)
                }
            } else {
                Intent(Intent.ACTION_SEND_MULTIPLE).apply {
                    type = "*/*"
                    putParcelableArrayListExtra(Intent.EXTRA_STREAM, ArrayList(outputs.map { it.uri }))
                }
            }
            intent.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            startActivity(Intent.createChooser(intent, "Compartir"))
        } catch (e: Exception) {
            toast("No se pudo compartir: ${e.message}")
        }
    }

    // -------------------------------- Historial ------------------------------

    private fun historyArray(): JSONArray =
        try { JSONArray(prefs.getString("history", "[]")) } catch (e: Exception) { JSONArray() }

    private fun addHistory(tool: Tool, before: Long, outputs: List<OutputFile>) {
        val arr = historyArray()
        val obj = JSONObject()
        obj.put("tool", tool.title)
        obj.put("icon", tool.icon)
        obj.put("name", outputs.joinToString(", ") { it.name })
        obj.put("before", before)
        obj.put("after", outputs.sumOf { it.size })
        obj.put("date", System.currentTimeMillis())
        val newArr = JSONArray()
        newArr.put(obj)
        for (i in 0 until min(arr.length(), 99)) newArr.put(arr.get(i))
        prefs.edit().putString("history", newArr.toString()).apply()
    }

    private fun showHistorial() {
        tab = "historial"
        val col = column()
        header(col)
        col.addView(text("Historial", 20f, ink, true),
            lp(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT, bottom = 14))
        val arr = historyArray()
        if (arr.length() == 0) {
            val empty = LinearLayout(this)
            empty.orientation = LinearLayout.VERTICAL
            empty.gravity = Gravity.CENTER
            empty.setPadding(dp(20), dp(44), dp(20), dp(44))
            empty.background = rounded(surface, border)
            val ic = text("🕘", 36f, muted); ic.gravity = Gravity.CENTER
            val t1 = text("Todavía no has convertido nada", 16f, ink, true); t1.gravity = Gravity.CENTER
            val t2 = text("Tus conversiones aparecerán aquí.", 13f, muted); t2.gravity = Gravity.CENTER
            empty.addView(ic); empty.addView(t1); empty.addView(t2)
            col.addView(empty, lp(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        } else {
            val fmt = SimpleDateFormat("d MMM, h:mm a", Locale("es"))
            for (i in 0 until arr.length()) {
                val o = arr.getJSONObject(i)
                val row = LinearLayout(this)
                row.orientation = LinearLayout.HORIZONTAL
                row.gravity = Gravity.CENTER_VERTICAL
                row.setPadding(dp(16), dp(14), dp(16), dp(14))
                row.background = rounded(surface, border)
                val ic = text(o.optString("icon", "📄"), 22f, accent); ic.gravity = Gravity.CENTER
                row.addView(ic, lp(dp(44), dp(44), right = 12))
                val c = LinearLayout(this)
                c.orientation = LinearLayout.VERTICAL
                val name = text(o.optString("name"), 15f, ink, true)
                name.maxLines = 1; name.ellipsize = TextUtils.TruncateAt.END
                c.addView(name)
                c.addView(text(
                    o.optString("tool") + " · " + fmtSize(o.optLong("before")) + " → " +
                        fmtSize(o.optLong("after")) + " · " + fmt.format(Date(o.optLong("date"))),
                    12f, muted
                ))
                row.addView(c, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
                col.addView(row, lp(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT, bottom = 10))
            }
            col.addView(ghostButton("Limpiar historial") {
                AlertDialog.Builder(this)
                    .setTitle("Limpiar historial")
                    .setMessage("Se borrará la lista. Tus archivos convertidos no se tocan.")
                    .setPositiveButton("Limpiar") { _, _ ->
                        prefs.edit().remove("history").apply()
                        showHistorial()
                    }
                    .setNegativeButton("Cancelar", null)
                    .show()
            }, lp(ViewGroup.LayoutParams.MATCH_PARENT, dp(50), top = 8))
        }
        setScreen(scroll(col))
        refreshBottomBar()
    }

    // --------------------------------- Ajustes -------------------------------

    private fun showAjustes() {
        tab = "ajustes"
        val col = column()
        header(col)
        col.addView(text("Ajustes", 20f, ink, true),
            lp(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT, bottom = 14))

        fun settingRow(title: String, value: String, onClick: () -> Unit) {
            val row = LinearLayout(this)
            row.orientation = LinearLayout.HORIZONTAL
            row.gravity = Gravity.CENTER_VERTICAL
            row.setPadding(dp(16), dp(16), dp(16), dp(16))
            row.background = rounded(surface, border)
            val c = LinearLayout(this)
            c.orientation = LinearLayout.VERTICAL
            c.addView(text(title, 16f, ink, true))
            c.addView(text(value, 13f, muted))
            row.addView(c, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
            row.addView(text("›", 22f, muted))
            row.isClickable = true
            row.setOnClickListener { onClick() }
            col.addView(row, lp(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT, bottom = 10))
        }

        settingRow("Tema", if (dark) "Oscuro" else "Claro") {
            val opts = arrayOf("Claro", "Oscuro")
            AlertDialog.Builder(this).setTitle("Tema").setItems(opts) { _, w ->
                prefs.edit().putBoolean("dark", w == 1).apply()
                buildShell(); showAjustes()
            }.show()
        }
        settingRow("Carpeta de guardado", prefs.getString("folderName", "Descargas/TodoConvierte") ?: "Descargas/TodoConvierte") {
            val intent = Intent(Intent.ACTION_OPEN_DOCUMENT_TREE)
            intent.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION or Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION)
            startActivityForResult(intent, reqFolder)
        }
        settingRow("Calidad por defecto", prefs.getString("quality", "Media") ?: "Media") {
            val opts = arrayOf("Baja", "Media", "Alta")
            AlertDialog.Builder(this).setTitle("Calidad por defecto").setItems(opts) { _, w ->
                prefs.edit().putString("quality", opts[w]).apply()
                showAjustes()
            }.show()
        }
        settingRow("Buscar actualizaciones", "Versión actual ${UpdateManager.currentVersion(this)} · toca para comprobar") {
            checkForUpdate(manual = true)
        }
        settingRow(
            "Avisos de actualización",
            if (UpdateManager.autoEnabled(this)) "Activados · te aviso con una notificación"
            else "Desactivados · solo al buscar a mano"
        ) {
            val opts = arrayOf("Activar avisos", "Desactivar avisos")
            AlertDialog.Builder(this).setTitle("Avisos de actualización").setItems(opts) { _, w ->
                prefs.edit().putBoolean("autoUpdate", w == 0).apply()
                if (w == 0) requestNotificationPermissionWithExplanation()
                showAjustes()
            }.show()
        }
        settingRow("Idioma", "Español") {
            toast("Por ahora solo español. Más idiomas en próximas versiones.")
        }
        settingRow("Acerca de", "TodoConvierte 1.1.0 · conversiones offline, sin registro ni anuncios") {
            AlertDialog.Builder(this)
                .setTitle("TodoConvierte 1.1.0")
                .setMessage("Convertidor de archivos con conversiones 100% offline.\n\nTus archivos nunca salen del teléfono. La conexión solo se usa para buscar y descargar actualizaciones desde GitHub, si dejas los avisos activados.\n\n© 2026 Perez Systems")
                .setPositiveButton("Cerrar", null)
                .show()
        }
        setScreen(scroll(col))
        refreshBottomBar()
    }


    // ------------------------------ Actualización ----------------------------

    private fun maybeAskNotificationPermission() {
        if (Build.VERSION.SDK_INT < 33) return
        if (prefs.getBoolean("askedNotif", false)) return
        if (!UpdateManager.autoEnabled(this)) return
        if (checkSelfPermission(android.Manifest.permission.POST_NOTIFICATIONS) ==
            android.content.pm.PackageManager.PERMISSION_GRANTED) return
        prefs.edit().putBoolean("askedNotif", true).apply()
        AlertDialog.Builder(this)
            .setTitle("Avisos de actualización")
            .setMessage("¿Quieres que te avise con una notificación cuando haya una versión nueva de TodoConvierte? Podrás ver las novedades y actualizar dentro de la app. Puedes cambiarlo en Ajustes.")
            .setPositiveButton("Sí, avísame") { _, _ ->
                requestPermissions(arrayOf(android.Manifest.permission.POST_NOTIFICATIONS), reqNotif)
            }
            .setNegativeButton("Ahora no", null)
            .show()
    }

    private fun requestNotificationPermissionWithExplanation() {
        if (Build.VERSION.SDK_INT < 33) return
        if (checkSelfPermission(android.Manifest.permission.POST_NOTIFICATIONS) ==
            android.content.pm.PackageManager.PERMISSION_GRANTED) return
        AlertDialog.Builder(this)
            .setTitle("Permiso de notificaciones")
            .setMessage("Para avisarte cuando haya una versión nueva, Android pide tu permiso de notificaciones. Si lo niegas, igual verás el aviso dentro de la app.")
            .setPositiveButton("Continuar") { _, _ ->
                requestPermissions(arrayOf(android.Manifest.permission.POST_NOTIFICATIONS), reqNotif)
            }
            .setNegativeButton("Cancelar", null)
            .show()
    }

    private fun checkForUpdate(manual: Boolean) {
        Thread {
            try {
                val info = UpdateManager.fetchUpdate(this)
                runOnUiThread {
                    when {
                        info != null -> {
                            UpdateManager.notify(this, info)
                            val dismissed = prefs.getString("dismissedVersion", null)
                            if (manual || dismissed != info.version) showUpdateDialog(info)
                        }
                        manual -> toast("Ya tienes la última versión (${UpdateManager.currentVersion(this)})")
                    }
                }
            } catch (e: Exception) {
                if (manual) runOnUiThread {
                    AlertDialog.Builder(this)
                        .setTitle("No se pudo comprobar")
                        .setMessage("Revisa tu conexión e inténtalo otra vez.\n\n${e.message ?: ""}")
                        .setPositiveButton("Reintentar") { _, _ -> checkForUpdate(manual = true) }
                        .setNegativeButton("Cerrar", null)
                        .show()
                }
            }
        }.start()
    }

    private fun showUpdateDialog(info: UpdateInfo) {
        if (isFinishing || isDestroyed) return
        val scroll = ScrollView(this)
        val body = text(info.notes, 15f, ink)
        body.setPadding(dp(20), dp(8), dp(20), dp(8))
        scroll.addView(body)
        AlertDialog.Builder(this)
            .setTitle("Actualización disponible: versión ${info.version}")
            .setView(scroll)
            .setPositiveButton("Actualizar ahora") { _, _ -> downloadAndInstall(info) }
            .setNegativeButton("Después") { _, _ ->
                prefs.edit().putString("dismissedVersion", info.version).apply()
            }
            .show()
    }

    private fun downloadAndInstall(info: UpdateInfo) {
        val layout = LinearLayout(this)
        layout.orientation = LinearLayout.VERTICAL
        layout.setPadding(dp(20), dp(16), dp(20), dp(8))
        val label = text("Descargando TodoConvierte ${info.version}… 0%", 15f, ink)
        val bar = ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal)
        bar.max = 100
        layout.addView(label)
        layout.addView(bar, lp(ViewGroup.LayoutParams.MATCH_PARENT, dp(10), top = 12))
        val dialog = AlertDialog.Builder(this)
            .setTitle("Actualizando")
            .setView(layout)
            .setCancelable(false)
            .create()
        dialog.show()
        Thread {
            try {
                val apk = UpdateManager.downloadApk(this, info) { pct ->
                    runOnUiThread {
                        bar.progress = pct
                        label.text = "Descargando TodoConvierte ${info.version}… $pct%"
                    }
                }
                runOnUiThread {
                    dialog.dismiss()
                    installApk(apk)
                }
            } catch (e: Exception) {
                runOnUiThread {
                    dialog.dismiss()
                    AlertDialog.Builder(this)
                        .setTitle("No se pudo descargar")
                        .setMessage("Revisa tu conexión e inténtalo otra vez.\n\n${e.message ?: ""}")
                        .setPositiveButton("Reintentar") { _, _ -> downloadAndInstall(info) }
                        .setNegativeButton("Cerrar", null)
                        .show()
                }
            }
        }.start()
    }

    private fun installApk(apk: File) {
        if (!packageManager.canRequestPackageInstalls()) {
            pendingInstall = apk
            AlertDialog.Builder(this)
                .setTitle("Permiso para instalar")
                .setMessage("Android pide que autorices a TodoConvierte a instalar la actualización. Toca «Ir a ajustes», activa «Permitir desde esta fuente» y vuelve: la instalación seguirá sola.")
                .setPositiveButton("Ir a ajustes") { _, _ ->
                    try {
                        startActivity(
                            Intent(
                                Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                                Uri.parse("package:$packageName")
                            )
                        )
                    } catch (e: Exception) {
                        toast("Abre Ajustes > Apps > TodoConvierte > Instalar apps desconocidas")
                    }
                }
                .setNegativeButton("Cancelar") { _, _ -> pendingInstall = null }
                .show()
            return
        }
        try {
            val uri = androidx.core.content.FileProvider.getUriForFile(
                this, "$packageName.fileprovider", apk
            )
            val intent = Intent(Intent.ACTION_VIEW).apply {
                setDataAndType(uri, "application/vnd.android.package-archive")
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            startActivity(intent)
        } catch (e: Exception) {
            AlertDialog.Builder(this)
                .setTitle("No se pudo instalar")
                .setMessage(e.message ?: "Error desconocido al abrir el instalador.")
                .setPositiveButton("Reintentar") { _, _ -> installApk(apk) }
                .setNegativeButton("Cerrar", null)
                .show()
        }
    }

    // --------------------------------- Selector ------------------------------

    private fun pickForTool(tool: Tool) {
        pendingTool = tool
        pendingGenericConvert = false
        val intent = Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
            addCategory(Intent.CATEGORY_OPENABLE)
            type = tool.mime
            if (tool.multiple) putExtra(Intent.EXTRA_ALLOW_MULTIPLE, true)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        startActivityForResult(intent, reqPick)
    }

    private fun pickGeneric() {
        pendingTool = null
        pendingGenericConvert = false
        val intent = Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
            addCategory(Intent.CATEGORY_OPENABLE)
            type = "*/*"
            putExtra(Intent.EXTRA_MIME_TYPES, arrayOf("image/*", "application/pdf", "audio/*", "video/*"))
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        startActivityForResult(intent, reqPick)
    }

    @Deprecated("Deprecated in Java")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (resultCode != RESULT_OK || data == null) return
        if (requestCode == reqFolder) {
            val uri = data.data ?: return
            try {
                contentResolver.takePersistableUriPermission(
                    uri, Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION
                )
            } catch (e: Exception) { /* seguimos con el permiso temporal */ }
            prefs.edit()
                .putString("folderUri", uri.toString())
                .putString("folderName", uri.lastPathSegment?.substringAfterLast(':') ?: "Carpeta elegida")
                .apply()
            toast("Carpeta de guardado actualizada")
            showAjustes()
            return
        }
        if (requestCode != reqPick) return
        val uris = mutableListOf<Uri>()
        val clip = data.clipData
        if (clip != null) {
            for (i in 0 until clip.itemCount) uris.add(clip.getItemAt(i).uri)
        } else {
            data.data?.let { uris.add(it) }
        }
        if (uris.isEmpty()) return
        picked = uris.map { uri ->
            var name = "archivo"
            var size = 0L
            contentResolver.query(uri, null, null, null, null)?.use { c ->
                if (c.moveToFirst()) {
                    val ni = c.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                    val si = c.getColumnIndex(OpenableColumns.SIZE)
                    if (ni >= 0) name = c.getString(ni) ?: name
                    if (si >= 0 && !c.isNull(si)) size = c.getLong(si)
                }
            }
            PickedFile(uri, name, size)
        }
        // Detectar formato de origen para el selector De → A
        val ext = picked.first().name.substringAfterLast('.', "").uppercase(Locale.US)
        if (ext in listOf("JPG", "JPEG", "PNG", "WEBP", "HEIC", "PDF", "MP3", "GIF", "MP4")) {
            fromFormat = if (ext == "JPEG") "JPG" else ext
        }
        val tool = pendingTool
        when {
            tool != null -> showTool(tool)
            pendingGenericConvert -> { pendingGenericConvert = false; genericConvert() }
            else -> showInicio()
        }
    }

    // --------------------------- Convertidor general -------------------------

    private fun genericConvert() {
        if (picked.isEmpty()) {
            pendingGenericConvert = true
            pickGeneric()
            return
        }
        val name = picked.first().name.lowercase(Locale.US)
        val isImage = name.endsWith(".jpg") || name.endsWith(".jpeg") || name.endsWith(".png") ||
            name.endsWith(".webp") || name.endsWith(".heic") || name.endsWith(".heif")
        val isPdf = name.endsWith(".pdf")
        val isAudio = listOf(".mp3", ".wav", ".m4a", ".aac", ".ogg", ".flac").any { name.endsWith(it) }
        val isVideo = listOf(".mp4", ".mov", ".mkv", ".webm", ".avi", ".3gp").any { name.endsWith(it) }
        val tool: Tool? = when {
            isImage && toFormat in listOf("JPG", "PNG", "WEBP") -> tools.first { it.id == "img" }
            isImage && toFormat == "PDF" -> tools.first { it.id == "imgpdf" }
            isPdf && toFormat in listOf("JPG", "PNG") -> tools.first { it.id == "pdfimg" }
            isAudio && toFormat == "MP3" -> tools.first { it.id == "audiomp3" }
            isVideo && toFormat == "MP3" -> tools.first { it.id == "videomp3" }
            isVideo && toFormat == "GIF" -> tools.first { it.id == "videogif" }
            isVideo && toFormat == "MP4" -> tools.first { it.id == "videozip" }
            else -> null
        }
        if (tool == null) {
            AlertDialog.Builder(this)
                .setTitle("Esa conversión no va así")
                .setMessage("De ${fromFormat} a ${toFormat} no está en la v1. Prueba con las herramientas rápidas de abajo.")
                .setPositiveButton("Entendido", null)
                .show()
            return
        }
        currentTool = tool
        selectedOption = when {
            tool.id == "img" || tool.id == "pdfimg" -> toFormat
            tool.options.isNotEmpty() -> tool.options.getOrElse(1) { tool.options.first() }
            else -> ""
        }
        showTool(tool)
        runConversion(tool)
    }

    // ------------------------------- Conversión ------------------------------

    private fun runConversion(tool: Tool) {
        if (converting || picked.isEmpty()) return
        converting = true
        showTool(tool)
        val inputs = picked
        val option = selectedOption
        Thread {
            try {
                val outputs = convert(tool, inputs, option)
                addHistory(tool, inputs.sumOf { it.size }, outputs)
                runOnUiThread {
                    converting = false
                    showTool(tool, result = outputs)
                }
            } catch (e: Exception) {
                runOnUiThread {
                    converting = false
                    showTool(tool, error = e.message ?: "error desconocido")
                }
            }
        }.start()
    }

    private fun convert(tool: Tool, inputs: List<PickedFile>, option: String): List<OutputFile> {
        updateProgress(5, "Preparando…")
        return when (tool.id) {
            "img" -> listOf(convertImage(inputs[0], option.lowercase(Locale.US)))
            "imgpdf" -> listOf(imagesToPdf(inputs))
            "pdfimg" -> pdfToImages(inputs[0], option.lowercase(Locale.US))
            "merge" -> listOf(mergePdfs(inputs))
            "split" -> splitPdf(inputs[0])
            "pdfzip" -> listOf(compressPdf(inputs[0], option))
            "photozip" -> listOf(compressPhoto(inputs[0], option))
            "videozip" -> listOf(compressVideo(inputs[0], option))
            "audiomp3", "videomp3" -> listOf(toMp3(inputs[0], option))
            "videogif" -> listOf(videoToGif(inputs[0], option))
            else -> throw IllegalStateException("Herramienta desconocida")
        }
    }

    // --------------------------- Archivos temporales -------------------------

    private fun copyToCache(input: PickedFile): File {
        val dir = File(cacheDir, "trabajo").apply { mkdirs() }
        val safe = input.name.replace(Regex("[^A-Za-z0-9._-]"), "_")
        val f = File(dir, "${System.currentTimeMillis()}_$safe")
        contentResolver.openInputStream(input.uri)?.use { inp ->
            FileOutputStream(f).use { out -> inp.copyTo(out) }
        } ?: throw IllegalStateException("No se pudo leer ${input.name}")
        return f
    }

    private fun tempOut(name: String): File {
        val dir = File(cacheDir, "salida").apply { mkdirs() }
        return File(dir, name)
    }

    private fun baseName(name: String): String =
        name.substringBeforeLast('.').replace(Regex("[^A-Za-z0-9._-]"), "_").ifBlank { "archivo" }

    /** Guarda el archivo temporal en la carpeta elegida o en Descargas/TodoConvierte. */
    private fun saveOutput(file: File, displayName: String, mime: String): OutputFile {
        val folderUri = prefs.getString("folderUri", null)
        if (folderUri != null) {
            try {
                val tree = Uri.parse(folderUri)
                val docId = DocumentsContract.getTreeDocumentId(tree)
                val parent = DocumentsContract.buildDocumentUriUsingTree(tree, docId)
                val created = DocumentsContract.createDocument(contentResolver, parent, mime, displayName)
                    ?: throw IllegalStateException("No se pudo crear el archivo")
                contentResolver.openOutputStream(created)?.use { out ->
                    file.inputStream().use { it.copyTo(out) }
                }
                return OutputFile(created, displayName, file.length())
            } catch (e: Exception) {
                // Si la carpeta ya no responde, caemos a Descargas.
            }
        }
        if (Build.VERSION.SDK_INT >= 29) {
            val values = ContentValues().apply {
                put(MediaStore.Downloads.DISPLAY_NAME, displayName)
                put(MediaStore.Downloads.MIME_TYPE, mime)
                put(MediaStore.Downloads.RELATIVE_PATH, Environment.DIRECTORY_DOWNLOADS + "/TodoConvierte")
                put(MediaStore.Downloads.IS_PENDING, 1)
            }
            val uri = contentResolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values)
                ?: throw IllegalStateException("No se pudo guardar en Descargas")
            contentResolver.openOutputStream(uri)?.use { out ->
                file.inputStream().use { it.copyTo(out) }
            }
            values.clear()
            values.put(MediaStore.Downloads.IS_PENDING, 0)
            contentResolver.update(uri, values, null, null)
            return OutputFile(uri, displayName, file.length())
        }
        val dir = File(getExternalFilesDir(Environment.DIRECTORY_DOWNLOADS), "TodoConvierte").apply { mkdirs() }
        val dest = File(dir, displayName)
        file.copyTo(dest, overwrite = true)
        return OutputFile(Uri.fromFile(dest), displayName, dest.length())
    }

    private fun mimeFor(ext: String): String = when (ext.lowercase(Locale.US)) {
        "jpg", "jpeg" -> "image/jpeg"
        "png" -> "image/png"
        "webp" -> "image/webp"
        "gif" -> "image/gif"
        "pdf" -> "application/pdf"
        "mp3" -> "audio/mpeg"
        "mp4" -> "video/mp4"
        else -> "application/octet-stream"
    }

    // ------------------------------ Imágenes ---------------------------------

    private fun decodeBitmap(input: PickedFile, maxDim: Int = 4096): Bitmap {
        val bytes = contentResolver.openInputStream(input.uri)?.use { it.readBytes() }
            ?: throw IllegalStateException("No se pudo leer la imagen")
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
        var sample = 1
        while (max(bounds.outWidth, bounds.outHeight) / (sample * 2) >= maxDim) sample *= 2
        val opts = BitmapFactory.Options().apply { inSampleSize = sample }
        return BitmapFactory.decodeByteArray(bytes, 0, bytes.size, opts)
            ?: throw IllegalStateException("Formato de imagen no soportado en este teléfono")
    }

    private fun writeBitmap(bmp: Bitmap, ext: String, quality: Int, out: File) {
        val format = when (ext) {
            "png" -> Bitmap.CompressFormat.PNG
            "webp" -> if (Build.VERSION.SDK_INT >= 30) Bitmap.CompressFormat.WEBP_LOSSY else @Suppress("DEPRECATION") Bitmap.CompressFormat.WEBP
            else -> Bitmap.CompressFormat.JPEG
        }
        val toWrite = if (ext == "jpg" && bmp.hasAlpha()) {
            val flat = Bitmap.createBitmap(bmp.width, bmp.height, Bitmap.Config.ARGB_8888)
            val canvas = android.graphics.Canvas(flat)
            canvas.drawColor(Color.WHITE)
            canvas.drawBitmap(bmp, 0f, 0f, null)
            flat
        } else bmp
        FileOutputStream(out).use { fos ->
            if (!toWrite.compress(format, quality, fos)) throw IllegalStateException("No se pudo escribir la imagen")
        }
    }

    private fun convertImage(input: PickedFile, ext: String): OutputFile {
        updateProgress(30, "Convirtiendo imagen…")
        val bmp = decodeBitmap(input)
        val out = tempOut("${baseName(input.name)}.$ext")
        writeBitmap(bmp, ext, 92, out)
        updateProgress(90, "Guardando…")
        return saveOutput(out, "${baseName(input.name)}.$ext", mimeFor(ext))
    }

    private fun compressPhoto(input: PickedFile, level: String): OutputFile {
        updateProgress(30, "Comprimiendo foto…")
        val (maxDim, quality) = when (level) {
            "Baja" -> 1280 to 60
            "Alta" -> 2560 to 85
            else -> 1920 to 75
        }
        var bmp = decodeBitmap(input, maxDim)
        val scale = min(1f, maxDim.toFloat() / max(bmp.width, bmp.height))
        if (scale < 1f) {
            bmp = Bitmap.createScaledBitmap(bmp, (bmp.width * scale).roundToInt(), (bmp.height * scale).roundToInt(), true)
        }
        val out = tempOut("${baseName(input.name)}_comprimida.jpg")
        writeBitmap(bmp, "jpg", quality, out)
        updateProgress(90, "Guardando…")
        return saveOutput(out, "${baseName(input.name)}_comprimida.jpg", "image/jpeg")
    }

    private fun imagesToPdf(inputs: List<PickedFile>): OutputFile {
        val doc = PdfDocument()
        try {
            inputs.forEachIndexed { index, input ->
                updateProgress(10 + (index * 70 / inputs.size), "Agregando imagen ${index + 1} de ${inputs.size}…")
                val bmp = decodeBitmap(input, 2480)
                val pageWidth = 595 // A4 a 72 dpi
                val pageHeight = max(1, (pageWidth.toFloat() * bmp.height / bmp.width).roundToInt())
                val page = doc.startPage(PdfDocument.PageInfo.Builder(pageWidth, pageHeight, index + 1).create())
                val dest = android.graphics.Rect(0, 0, pageWidth, pageHeight)
                page.canvas.drawBitmap(bmp, null, dest, Paint(Paint.FILTER_BITMAP_FLAG))
                doc.finishPage(page)
            }
            val name = if (inputs.size == 1) "${baseName(inputs[0].name)}.pdf" else "TodoConvierte_${inputs.size}_imagenes.pdf"
            val out = tempOut(name)
            FileOutputStream(out).use { doc.writeTo(it) }
            updateProgress(90, "Guardando…")
            return saveOutput(out, name, "application/pdf")
        } finally {
            doc.close()
        }
    }

    // --------------------------------- PDF -----------------------------------

    private fun pdfToImages(input: PickedFile, ext: String): List<OutputFile> {
        val file = copyToCache(input)
        val fd = ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY)
        val renderer = PdfRenderer(fd)
        try {
            val outputs = mutableListOf<OutputFile>()
            for (i in 0 until renderer.pageCount) {
                updateProgress(10 + (i * 80 / max(1, renderer.pageCount)), "Página ${i + 1} de ${renderer.pageCount}…")
                val page = renderer.openPage(i)
                val scale = 2
                val bmp = Bitmap.createBitmap(page.width * scale, page.height * scale, Bitmap.Config.ARGB_8888)
                bmp.eraseColor(Color.WHITE)
                page.render(bmp, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
                page.close()
                val name = "${baseName(input.name)}_pagina${i + 1}.$ext"
                val out = tempOut(name)
                writeBitmap(bmp, ext, 90, out)
                bmp.recycle()
                outputs.add(saveOutput(out, name, mimeFor(ext)))
            }
            if (outputs.isEmpty()) throw IllegalStateException("El PDF no tiene páginas")
            return outputs
        } finally {
            renderer.close()
            fd.close()
        }
    }

    private fun mergePdfs(inputs: List<PickedFile>): OutputFile {
        if (inputs.size < 2) throw IllegalStateException("Elige al menos 2 PDF para unir")
        updateProgress(30, "Uniendo ${inputs.size} PDF…")
        val merger = PDFMergerUtility()
        val out = tempOut("PDF_unido.pdf")
        merger.destinationFileName = out.absolutePath
        inputs.forEach { merger.addSource(copyToCache(it)) }
        merger.mergeDocuments(null)
        updateProgress(90, "Guardando…")
        return saveOutput(out, "PDF_unido.pdf", "application/pdf")
    }

    private fun splitPdf(input: PickedFile): List<OutputFile> {
        val file = copyToCache(input)
        val doc = PDDocument.load(file)
        try {
            updateProgress(30, "Dividiendo ${doc.numberOfPages} páginas…")
            val pages = Splitter().split(doc)
            val outputs = mutableListOf<OutputFile>()
            pages.forEachIndexed { index, pageDoc ->
                val name = "${baseName(input.name)}_pagina${index + 1}.pdf"
                val out = tempOut(name)
                pageDoc.save(out)
                pageDoc.close()
                outputs.add(saveOutput(out, name, "application/pdf"))
                updateProgress(30 + (index * 60 / max(1, pages.size)), "Página ${index + 1} de ${pages.size}…")
            }
            return outputs
        } finally {
            doc.close()
        }
    }

    private fun compressPdf(input: PickedFile, level: String): OutputFile {
        val file = copyToCache(input)
        val doc = PDDocument.load(file)
        try {
            updateProgress(40, "Recomprimiendo PDF…")
            doc.documentInformation.title = null
            doc.documentInformation.author = null
            doc.documentInformation.creator = "TodoConvierte"
            doc.documentInformation.producer = "TodoConvierte"
            if (level == "Alta") {
                // Reescribe las imágenes incrustadas como JPEG de menor calidad.
                val quality = 0.55f
                for (page in doc.pages) {
                    val resources = page.resources ?: continue
                    for (name in resources.xObjectNames) {
                        val xobj = try { resources.getXObject(name) } catch (e: Exception) { null }
                        if (xobj is com.tom_roush.pdfbox.pdmodel.graphics.image.PDImageXObject) {
                            try {
                                val bmp = xobj.image
                                if (bmp != null && bmp.width > 800) {
                                    val scaled = Bitmap.createScaledBitmap(
                                        bmp, 800, max(1, bmp.height * 800 / bmp.width), true
                                    )
                                    val jpeg = com.tom_roush.pdfbox.pdmodel.graphics.image.JPEGFactory
                                        .createFromImage(doc, scaled, quality)
                                    resources.put(name, jpeg)
                                }
                            } catch (e: Exception) { /* imagen que no se deja: se queda igual */ }
                        }
                    }
                }
            }
            val name = "${baseName(input.name)}_comprimido.pdf"
            val out = tempOut(name)
            doc.save(out)
            updateProgress(90, "Guardando…")
            return saveOutput(out, name, "application/pdf")
        } finally {
            doc.close()
        }
    }

    // --------------------------- Audio / Video (FFmpeg) ----------------------

    private fun durationMs(file: File): Long {
        val r = MediaMetadataRetriever()
        return try {
            r.setDataSource(file.absolutePath)
            r.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull() ?: 0L
        } catch (e: Exception) {
            0L
        } finally {
            try { r.release() } catch (e: Exception) { }
        }
    }

    /** Ejecuta FFmpeg de verdad, con progreso real por estadísticas. */
    private fun runFfmpeg(command: String, input: File, label: String) {
        val total = durationMs(input)
        val latch = CountDownLatch(1)
        var failure: String? = null
        FFmpegKit.executeAsync(command, { session ->
            if (!ReturnCode.isSuccess(session.returnCode)) {
                val tail = session.allLogsAsString?.takeLast(400) ?: ""
                failure = "FFmpeg no pudo: $tail"
            }
            latch.countDown()
        }, { /* logs */ }, { stats ->
            if (total > 0) {
                val pct = (stats.time * 100 / total).toInt()
                updateProgress(10 + pct * 80 / 100, "$label $pct%")
            }
        })
        latch.await()
        failure?.let { throw IllegalStateException(it) }
    }

    private fun q(s: String): String = "'" + s.replace("'", "'\\''") + "'"

    private fun toMp3(input: PickedFile, quality: String): OutputFile {
        val file = copyToCache(input)
        val bitrate = when (quality) {
            "128 kbps" -> "128k"
            "320 kbps" -> "320k"
            else -> "192k"
        }
        val name = "${baseName(input.name)}.mp3"
        val out = tempOut(name)
        if (out.exists()) out.delete()
        runFfmpeg(
            "-y -i ${q(file.absolutePath)} -vn -codec:a libmp3lame -b:a $bitrate ${q(out.absolutePath)}",
            file, "Convirtiendo a MP3…"
        )
        if (!out.exists() || out.length() == 0L) throw IllegalStateException("No se generó el MP3")
        updateProgress(95, "Guardando…")
        return saveOutput(out, name, "audio/mpeg")
    }

    private fun videoToGif(input: PickedFile, widthOption: String): OutputFile {
        val file = copyToCache(input)
        val width = if (widthOption.startsWith("720")) 720 else 480
        val name = "${baseName(input.name)}.gif"
        val out = tempOut(name)
        if (out.exists()) out.delete()
        // Primeros 30 segundos máximo para que el GIF no pese una tonelada.
        runFfmpeg(
            "-y -t 30 -i ${q(file.absolutePath)} -vf \"fps=12,scale=$width:-1:flags=lanczos," +
                "split[s0][s1];[s0]palettegen[p];[s1][p]paletteuse\" -loop 0 ${q(out.absolutePath)}",
            file, "Creando GIF…"
        )
        if (!out.exists() || out.length() == 0L) throw IllegalStateException("No se generó el GIF")
        updateProgress(95, "Guardando…")
        return saveOutput(out, name, "image/gif")
    }

    private fun compressVideo(input: PickedFile, level: String): OutputFile {
        val file = copyToCache(input)
        val (height, vBitrate, aBitrate) = when (level) {
            "Baja" -> Triple(480, "800k", "96k")
            "Alta" -> Triple(1080, "3500k", "160k")
            else -> Triple(720, "1800k", "128k")
        }
        val name = "${baseName(input.name)}_comprimido.mp4"
        val out = tempOut(name)
        if (out.exists()) out.delete()
        // Primero el codificador H.264 del propio teléfono (rápido); si el
        // equipo no lo acepta, MPEG-4 por software.
        try {
            runFfmpeg(
                "-y -i ${q(file.absolutePath)} -vf \"scale=-2:'min($height,ih)'\" " +
                    "-codec:v h264_mediacodec -b:v $vBitrate -codec:a aac -b:a $aBitrate " +
                    "-movflags +faststart ${q(out.absolutePath)}",
                file, "Comprimiendo video…"
            )
        } catch (e: Exception) {
            if (out.exists()) out.delete()
            runFfmpeg(
                "-y -i ${q(file.absolutePath)} -vf \"scale=-2:'min($height,ih)'\" " +
                    "-codec:v mpeg4 -b:v $vBitrate -codec:a aac -b:a $aBitrate " +
                    "-movflags +faststart ${q(out.absolutePath)}",
                file, "Comprimiendo video…"
            )
        }
        if (!out.exists() || out.length() == 0L) throw IllegalStateException("No se generó el video")
        updateProgress(95, "Guardando…")
        return saveOutput(out, name, "video/mp4")
    }

    @Deprecated("Deprecated in Java")
    override fun onBackPressed() {
        if (converting) return
        if (currentTool != null) {
            currentTool = null
            showInicio()
        } else if (tab != "inicio") {
            showInicio()
        } else {
            super.onBackPressed()
        }
    }
}
