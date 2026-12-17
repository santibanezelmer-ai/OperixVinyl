// Presupuestos guardados: texto, PDF y CSV generados desde la copia guardada (importes, moneda y datos del negocio
// del momento en que se emitió). Nunca incluyen costos ni márgenes.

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
import android.util.Base64
import androidx.core.content.FileProvider
import java.io.File

private fun QuoteItem.detailLine(): String = listOf(material, dimensions).filter { it.isNotBlank() }.joinToString(" · ")

private fun QuoteRecord.contact(): List<String> {
    val b = business
    val lines = mutableListOf<String>()
    if (b.taxId.isNotBlank()) lines += "${b.taxLabel.ifBlank { "ID" }}: ${b.taxId}"
    listOf(b.phone, b.email).filter { it.isNotBlank() }.takeIf { it.isNotEmpty() }?.let { lines += it.joinToString(" · ") }
    if (b.address.isNotBlank()) lines += b.address
    return lines
}

private fun QuoteRecord.validity(): String? {
    val until = validUntil ?: return null
    return "Válido por ${business.validityDays} ${if (business.validityDays == 1) "día" else "días"} (hasta el ${fmtDay(until)})."
}

/** Fecha que se muestra en el documento: emisión, o creación si sigue en borrador. */
private val QuoteRecord.docDate: Long get() = issuedAt ?: createdAt

fun recordText(q: QuoteRecord): String {
    val c = currencyOf(q.currency)
    val out = mutableListOf<String>()
    out += "Presupuesto ${q.code}" + if (q.business.name.isNotBlank()) " — ${q.business.name}" else ""
    out += q.contact()
    out += ""
    if (q.clientName.isNotBlank()) out += "Cliente: ${q.clientName}"
    out += "Fecha: ${fmtDay(q.docDate)}"
    out += "Tipo de trabajo: ${q.typeLabel}"
    out += ""
    q.items.forEachIndexed { i, it ->
        out += "${i + 1}. ${it.title}" + it.detailLine().let { d -> if (d.isBlank()) "" else " · $d" }
        if (it.description.isNotBlank()) out += "   ${it.description}"
        out += "   ${it.quantity} × ${money(it.unitPrice, c)} = ${money(it.total, c)}"
    }
    out += ""
    out += "Total: ${money(q.total, c)} (${c.code})"
    q.validity()?.let { out += it }
    if (q.notes.isNotBlank()) { out += ""; out += q.notes.trim() }
    if (q.business.terms.isNotBlank()) { out += ""; out += q.business.terms }
    return out.joinToString("\n")
}

fun copyRecord(ctx: Context, q: QuoteRecord) {
    ctx.getSystemService(ClipboardManager::class.java).setPrimaryClip(ClipData.newPlainText("Presupuesto", recordText(q)))
}

fun whatsappRecord(ctx: Context, q: QuoteRecord): Boolean = try {
    ctx.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("https://wa.me/?text=" + Uri.encode(recordText(q)))))
    true
} catch (e: ActivityNotFoundException) {
    false
}

/** PDF A4 con todos los ítems (salta de página si no caben). */
fun recordPdf(ctx: Context, q: QuoteRecord, logos: Map<String, String>): File {
    val c = currencyOf(q.currency)
    val pageW = 595; val pageH = 842; val margin = 40f; val width = pageW - margin * 2
    val ink = Color.rgb(17, 24, 39); val muted = Color.rgb(107, 114, 128); val line = Color.rgb(229, 231, 235)
    val primary = Color.rgb(29, 78, 216)
    fun paint(size: Float, color: Int, bold: Boolean = false, align: Paint.Align = Paint.Align.LEFT) = TextPaint().apply {
        isAntiAlias = true; textSize = size; this.color = color; typeface = if (bold) Typeface.DEFAULT_BOLD else Typeface.DEFAULT; textAlign = align
    }
    fun layout(text: String, p: TextPaint, w: Int, right: Boolean = false) = StaticLayout.Builder.obtain(text, 0, text.length, p, w)
        .setAlignment(if (right) Layout.Alignment.ALIGN_OPPOSITE else Layout.Alignment.ALIGN_NORMAL).build()

    val doc = PdfDocument()
    var pageNo = 1
    var page = doc.startPage(PdfDocument.PageInfo.Builder(pageW, pageH, pageNo).create())
    var cv = page.canvas
    var y = margin
    fun draw(l: StaticLayout, x: Float, yy: Float) { cv.save(); cv.translate(x, yy); l.draw(cv); cv.restore() }
    fun footer() = cv.drawText("${q.code} · Valores en ${c.plural} (${c.code}) · página $pageNo", margin, pageH - margin + 10, paint(9f, Color.rgb(156, 163, 175)))
    fun newPage() { footer(); doc.finishPage(page); pageNo++; page = doc.startPage(PdfDocument.PageInfo.Builder(pageW, pageH, pageNo).create()); cv = page.canvas; y = margin }

    // Encabezado
    var textX = margin; var logoH = 0f
    q.business.logoRef?.let { logos[it] }?.let { Base64.decode(it, Base64.DEFAULT) }?.let { BitmapFactory.decodeByteArray(it, 0, it.size) }?.let { bmp ->
        val scale = minOf(140f / bmp.width, 64f / bmp.height, 1f)
        val w = bmp.width * scale; logoH = bmp.height * scale
        cv.drawBitmap(bmp, null, RectF(margin, y, margin + w, y + logoH), Paint(Paint.FILTER_BITMAP_FLAG))
        textX = margin + w + 16
    }
    val textW = (margin + width - textX).toInt()
    val title = layout(q.business.name.ifBlank { "Presupuesto" }, paint(20f, ink, bold = true), textW)
    draw(title, textX, y)
    var ty = y + title.height + 4
    q.contact().forEach { val l = layout(it, paint(11f, muted), textW); draw(l, textX, ty); ty += l.height + 2 }
    y = maxOf(ty, y + logoH) + 16
    cv.drawRect(margin, y, margin + width, y + 2, Paint().apply { color = primary })
    y += 22
    val heading = if (q.status == QuoteStatus.DRAFT) "PRESUPUESTO ${q.code} · BORRADOR" else "PRESUPUESTO ${q.code}"
    cv.drawText(heading, margin, y + 14, paint(16f, primary, bold = true))
    cv.drawText("Fecha: ${fmtDay(q.docDate)}", margin + width, y + 14, paint(11f, muted, align = Paint.Align.RIGHT))
    y += 26
    val meta = listOfNotNull(q.clientName.takeIf { it.isNotBlank() }?.let { "Cliente: $it" }, "Tipo de trabajo: ${q.typeLabel}")
    meta.forEach { val l = layout(it, paint(12f, ink), width.toInt()); draw(l, margin, y); y += l.height + 2 }
    y += 14

    // Tabla
    data class Col(val title: String, val frac: Float, val right: Boolean)
    val cols = listOf(Col("PRODUCTO", .30f, false), Col("DETALLE", .26f, false), Col("CANT.", .10f, true),
        Col("P. UNITARIO", .17f, true), Col("SUBTOTAL", .17f, true))
    val linePaint = Paint().apply { color = line }
    fun row(texts: List<String>, size: Float, color: Int, bold: Boolean, minH: Float) {
        val layouts = cols.mapIndexed { i, col -> layout(texts[i], paint(size, color, bold), (width * col.frac - 16).toInt(), col.right) }
        val h = maxOf(minH, layouts.maxOf { it.height } + 22f)
        if (y + h > pageH - margin - 40) newPage()
        var x = margin
        layouts.forEachIndexed { i, l -> draw(l, x + 8, y + 11); x += width * cols[i].frac }
        y += h
        cv.drawRect(margin, y, margin + width, y + 1, linePaint)
    }
    row(cols.map { it.title }, 9f, muted, true, 30f)
    q.items.forEach {
        row(listOf(listOf(it.title, it.description).filter { s -> s.isNotBlank() }.joinToString("\n"),
            it.detailLine().replace(" · ", "\n").replace(" / ", "\n"), it.quantity.toString(), money(it.unitPrice, c), money(it.total, c)),
            12f, ink, false, 38f)
    }
    if (y + 120 > pageH - margin) newPage()
    y += 32
    cv.drawText("Total: ${money(q.total, c)}", margin + width, y, paint(20f, primary, bold = true, align = Paint.Align.RIGHT))
    y += 28
    listOfNotNull(q.validity(), q.notes.trim().ifBlank { null }, q.business.terms.ifBlank { null }).forEach {
        val l = layout(it, paint(11f, ink), width.toInt())
        if (y + l.height > pageH - margin - 20) newPage()
        draw(l, margin, y); y += l.height + 8
    }
    footer()
    doc.finishPage(page)
    val dir = File(ctx.cacheDir, "pdf").apply { mkdirs() }
    val file = File(dir, "Presupuesto-${q.code}.pdf")
    file.outputStream().use { doc.writeTo(it) }
    doc.close()
    return file
}

/** Comparte un archivo de la caché (PDF o CSV) con el menú de Android. */
fun shareFile(ctx: Context, file: File, mime: String, title: String) {
    val uri = FileProvider.getUriForFile(ctx, "${ctx.packageName}.files", file)
    val send = Intent(Intent.ACTION_SEND).apply {
        type = mime
        putExtra(Intent.EXTRA_STREAM, uri)
        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    }
    ctx.startActivity(Intent.createChooser(send, title))
}

fun exportQuotesCsv(ctx: Context, d: NexoraData, now: Long) {
    val dir = File(ctx.cacheDir, "pdf").apply { mkdirs() }
    val f = File(dir, "presupuestos-${NexoraStore.day(now)}.csv")
    f.writeText("﻿" + quotesCsv(d, now) { fmtDay(it) }) // BOM: Excel lee bien los acentos
    shareFile(ctx, f, "text/csv", "Exportar presupuestos")
}
