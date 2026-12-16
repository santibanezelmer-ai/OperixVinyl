// Presupuesto para el cliente: PDF, texto para copiar y WhatsApp. Ninguno incluye costos ni margen.

package cl.calculadora3d.app

import android.content.ActivityNotFoundException
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.graphics.BitmapFactory
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import android.graphics.pdf.PdfDocument
import android.net.Uri
import android.text.Layout
import android.text.StaticLayout
import android.text.TextPaint
import androidx.core.content.FileProvider
import java.io.File
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale

/** Detalle de un trabajo de plotter para el cliente (sin costos ni márgenes). */
data class PlotterQuoteLine(val material: String, val color: String, val widthCm: Double, val heightCm: Double, val piecesPerUnit: Int)

data class PlotterQuoteInfo(val name: String, val description: String, val quantity: Int, val lines: List<PlotterQuoteLine>)

data class Quote(
    /** Pieza de impresión 3D; null en un trabajo de plotter. */
    val piece: Piece?,
    val unitPrice: Double,
    val total: Double,
    val client: String,
    /** Datos del negocio, moneda, validez y notas. */
    val business: Settings,
    val date: Date = Date(),
    /** Detalle de plotter de corte; null = impresión 3D. */
    val plotter: PlotterQuoteInfo? = null,
)

/** Medidas de una línea de plotter: "30 × 10 cm". */
private fun PlotterQuoteLine.size() = "${num(widthCm)} × ${num(heightCm)} cm"

private fun PlotterQuoteLine.materialLabel() = if (color.isBlank()) material else "$material, $color"

private fun fmtDate(d: Date) = SimpleDateFormat("dd-MM-yyyy", Locale.US).format(d)

private fun Quote.validUntil(): Date? {
    if (business.validityDays <= 0) return null
    return Calendar.getInstance().apply { time = date; add(Calendar.DAY_OF_YEAR, business.validityDays) }.time
}

/** Líneas de contacto del negocio (ID tributario, teléfono, correo, dirección). */
private fun Quote.contactLines(): List<String> {
    val b = business
    val lines = mutableListOf<String>()
    if (b.taxId.isNotBlank()) lines += "${b.cur.taxIdLabel}: ${b.taxId.trim()}"
    val contact = listOf(b.phone, b.email).map { it.trim() }.filter { it.isNotEmpty() }
    if (contact.isNotEmpty()) lines += contact.joinToString(" · ")
    if (b.address.isNotBlank()) lines += b.address.trim()
    return lines
}

private fun Quote.validityLine(): String? = validUntil()?.let {
    "Válido por ${business.validityDays} ${if (business.validityDays == 1) "día" else "días"} (hasta el ${fmtDate(it)})."
}

/** Texto para el cliente: no incluye costos ni margen. */
fun quoteText(q: Quote): String {
    q.plotter?.let { return plotterQuoteText(q, it) }
    val c = q.business.cur
    val lines = mutableListOf<String>()
    lines += if (q.business.businessName.isNotBlank()) "Presupuesto — ${q.business.businessName.trim()}" else "Presupuesto de impresión 3D"
    lines += q.contactLines()
    lines += ""
    if (q.client.isNotBlank()) lines += "Cliente: ${q.client.trim()}"
    val piece = q.piece!!
    if (piece.name.isNotEmpty()) lines += "Pieza: ${piece.name}"
    lines += "Material: ${piece.material}"
    lines += "Cantidad: ${piece.qty}"
    lines += "Precio por unidad: ${money(q.unitPrice, c)}"
    lines += "Total: ${money(q.total, c)} (${c.code})"
    lines += ""
    lines += "Fecha: ${fmtDate(q.date)}"
    q.validityLine()?.let { lines += it }
    if (q.business.notes.isNotBlank()) { lines += ""; lines += q.business.notes.trim() }
    return lines.joinToString("\n")
}

/** Texto para el cliente de un trabajo de plotter de corte: producto, medidas, cantidad, material y precio. */
private fun plotterQuoteText(q: Quote, p: PlotterQuoteInfo): String {
    val c = q.business.cur
    val lines = mutableListOf<String>()
    lines += if (q.business.businessName.isNotBlank()) "Presupuesto — ${q.business.businessName.trim()}" else "Presupuesto de corte en plotter"
    lines += q.contactLines()
    lines += ""
    if (q.client.isNotBlank()) lines += "Cliente: ${q.client.trim()}"
    lines += "Trabajo: corte en plotter"
    if (p.name.isNotEmpty()) lines += "Producto: ${p.name}"
    if (p.description.isNotEmpty()) lines += "Descripción: ${p.description}"
    if (p.lines.size == 1) {
        val l = p.lines[0]
        lines += "Material: ${l.materialLabel()}"
        lines += "Medidas: ${l.size()}"
    } else {
        p.lines.forEachIndexed { i, l -> lines += "Diseño ${i + 1}: ${l.materialLabel()} · ${l.size()}" + if (l.piecesPerUnit > 1) " × ${l.piecesPerUnit}" else "" }
    }
    lines += "Cantidad: ${p.quantity}"
    lines += "Precio por unidad: ${money(q.unitPrice, c)}"
    lines += "Total: ${money(q.total, c)} (${c.code})"
    lines += ""
    lines += "Fecha: ${fmtDate(q.date)}"
    q.validityLine()?.let { lines += it }
    if (q.business.notes.isNotBlank()) { lines += ""; lines += q.business.notes.trim() }
    return lines.joinToString("\n")
}

/** Copia el presupuesto al portapapeles. */
fun copyQuote(context: Context, q: Quote) {
    val cm = context.getSystemService(ClipboardManager::class.java)
    cm.setPrimaryClip(ClipData.newPlainText("Presupuesto", quoteText(q)))
}

/** Abre WhatsApp con el mensaje. Devuelve false si no se pudo. */
fun sendWhatsApp(context: Context, q: Quote): Boolean = try {
    context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("https://wa.me/?text=" + Uri.encode(quoteText(q)))))
    true
} catch (e: ActivityNotFoundException) {
    false
}

/** Dibuja el presupuesto en un PDF A4 y devuelve el archivo. */
fun makeQuotePdf(context: Context, q: Quote): File {
    val c = q.business.cur
    val pageW = 595
    val pageH = 842 // A4 en puntos
    val margin = 40f
    val width = pageW - margin * 2
    val ink = Color.rgb(17, 24, 39)
    val muted = Color.rgb(107, 114, 128)
    val line = Color.rgb(229, 231, 235)
    val primary = Color.rgb(29, 78, 216)

    fun paint(size: Float, color: Int, bold: Boolean = false, align: Paint.Align = Paint.Align.LEFT) = TextPaint().apply {
        isAntiAlias = true
        textSize = size
        this.color = color
        typeface = if (bold) Typeface.DEFAULT_BOLD else Typeface.DEFAULT
        textAlign = align
    }

    fun layout(text: String, p: TextPaint, w: Int, right: Boolean = false) =
        StaticLayout.Builder.obtain(text, 0, text.length, p, w)
            .setAlignment(if (right) Layout.Alignment.ALIGN_OPPOSITE else Layout.Alignment.ALIGN_NORMAL).build()

    val doc = PdfDocument()
    val page = doc.startPage(PdfDocument.PageInfo.Builder(pageW, pageH, 1).create())
    val cv = page.canvas
    fun draw(l: StaticLayout, x: Float, y: Float) { cv.save(); cv.translate(x, y); l.draw(cv); cv.restore() }
    var y = margin

    // Encabezado: logo + nombre + datos del negocio
    var textX = margin
    var logoH = 0f
    q.business.logo?.let { BitmapFactory.decodeByteArray(it, 0, it.size) }?.let { bmp ->
        val scale = minOf(140f / bmp.width, 64f / bmp.height, 1f)
        val w = bmp.width * scale
        logoH = bmp.height * scale
        cv.drawBitmap(bmp, null, RectF(margin, y, margin + w, y + logoH), Paint(Paint.FILTER_BITMAP_FLAG))
        textX = margin + w + 16
    }
    val textW = (margin + width - textX).toInt()
    val title = layout(q.business.businessName.trim().ifEmpty { if (q.plotter != null) "Presupuesto de corte en plotter" else "Presupuesto de impresión 3D" },
        paint(20f, ink, bold = true), textW)
    draw(title, textX, y)
    var ty = y + title.height + 4
    for (l in q.contactLines()) {
        val sl = layout(l, paint(11f, muted), textW)
        draw(sl, textX, ty)
        ty += sl.height + 2
    }
    y = maxOf(ty, y + logoH) + 16
    cv.drawRect(margin, y, margin + width, y + 2, Paint().apply { color = primary })
    y += 22

    // Título del documento, fecha y cliente
    cv.drawText(if (q.plotter != null) "PRESUPUESTO · CORTE EN PLOTTER" else "PRESUPUESTO", margin, y + 14, paint(16f, primary, bold = true))
    cv.drawText("Fecha: ${fmtDate(q.date)}", margin + width, y + 14, paint(11f, muted, align = Paint.Align.RIGHT))
    y += 24
    if (q.client.isNotBlank()) {
        val cl = layout("Cliente: ${q.client.trim()}", paint(12f, ink), width.toInt())
        draw(cl, margin, y)
        y += cl.height
    }
    y += 16

    // Tabla
    data class Col(val title: String, val frac: Float, val right: Boolean)
    val p = q.plotter
    val cols = if (p == null) listOf(Col("PIEZA", .34f, false), Col("MATERIAL", .14f, false), Col("CANTIDAD", .14f, true),
        Col("P. UNITARIO", .19f, true), Col("SUBTOTAL", .19f, true))
    else listOf(Col("PRODUCTO", .25f, false), Col("MATERIAL", .19f, false), Col("MEDIDAS", .16f, false), Col("CANT.", .10f, true),
        Col("P. UNITARIO", .15f, true), Col("SUBTOTAL", .15f, true))
    val values = if (p == null) {
        val piece = q.piece!!
        listOf(piece.name.ifEmpty { "Impresión 3D" }, piece.material.name, piece.qty.toString(), money(q.unitPrice, c), money(q.total, c))
    } else listOf(
        listOf(p.name.ifEmpty { "Corte en plotter" }, p.description).filter { it.isNotEmpty() }.joinToString("\n"),
        p.lines.joinToString("\n") { it.materialLabel() },
        p.lines.joinToString("\n") { it.size() + if (it.piecesPerUnit > 1) " × ${it.piecesPerUnit}" else "" },
        p.quantity.toString(), money(q.unitPrice, c), money(q.total, c),
    )
    val linePaint = Paint().apply { color = line }

    fun row(texts: List<String>, size: Float, color: Int, bold: Boolean, minH: Float) {
        var x = margin
        val layouts = cols.mapIndexed { i, col -> layout(texts[i], paint(size, color, bold), (width * col.frac - 16).toInt(), col.right) }
        val h = maxOf(minH, layouts.maxOf { it.height } + 22f)
        layouts.forEachIndexed { i, l -> draw(l, x + 8, y + 11); x += width * cols[i].frac }
        y += h
        cv.drawRect(margin, y, margin + width, y + 1, linePaint)
    }
    row(cols.map { it.title }, 9f, muted, true, 32f)
    row(values, 13f, ink, false, 40f)

    y += 34
    cv.drawText("Total: ${money(q.total, c)}", margin + width, y, paint(20f, primary, bold = true, align = Paint.Align.RIGHT))
    y += 30

    // Validez y condiciones
    q.validityLine()?.let {
        val v = layout(it, paint(11f, ink), width.toInt())
        draw(v, margin, y); y += v.height + 8
    }
    if (q.business.notes.isNotBlank()) {
        val n = layout(q.business.notes.trim(), paint(11f, muted), width.toInt())
        draw(n, margin, y); y += n.height + 8
    }
    cv.drawText("Valores en ${c.plural} (${c.code}).", margin, pageH - margin, paint(10f, Color.rgb(156, 163, 175)))

    doc.finishPage(page)
    val dir = File(context.cacheDir, "pdf").apply { mkdirs() }
    val file = File(dir, "Presupuesto-${fmtDate(q.date)}.pdf")
    file.outputStream().use { doc.writeTo(it) }
    doc.close()
    return file
}

/** Crea el PDF y abre el menú de compartir. */
fun exportPdf(context: Context, q: Quote) {
    val file = makeQuotePdf(context, q)
    val uri = FileProvider.getUriForFile(context, "${context.packageName}.files", file)
    val send = Intent(Intent.ACTION_SEND).apply {
        type = "application/pdf"
        putExtra(Intent.EXTRA_STREAM, uri)
        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    }
    context.startActivity(Intent.createChooser(send, "Compartir presupuesto"))
}
