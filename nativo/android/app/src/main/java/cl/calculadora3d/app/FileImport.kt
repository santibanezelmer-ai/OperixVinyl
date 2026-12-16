package cl.calculadora3d.app

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns

private const val CHUNK = 512 * 1024 // los datos del G-code están al inicio (Bambu) o al final (Orca/Prusa/Cura)

/** Nombre visible de un archivo (content:// o file://). */
fun displayName(context: Context, uri: Uri): String {
    if (uri.scheme == "content") {
        context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
            if (c.moveToFirst() && !c.isNull(0)) return c.getString(0)
        }
    }
    return Uri.decode(uri.lastPathSegment ?: "archivo").substringAfterLast('/')
}

/** Lee un .3mf / .gcode desde una URI local. Hacerlo fuera del hilo principal. */
fun importFromUri(context: Context, uri: Uri, name: String = displayName(context, uri)): ImportResult {
    val lower = name.lowercase()
    val resolver = context.contentResolver
    fun open() = resolver.openInputStream(uri) ?: throw ImportException("No se pudo abrir el archivo.")

    if (lower.endsWith(".3mf")) return parse3mf(open().use { it.readBytes() }, name)
    if (lower.endsWith(".bgcode")) {
        throw ImportException("El G-code binario (.bgcode) no se puede leer. En PrusaSlicer desactiva \"G-code binario\" o exporta el .3mf.")
    }
    if (!Regex("""\.(gcode|gco|g)$""").containsMatchIn(lower)) {
        throw ImportException("Elige un archivo .3mf o .gcode laminado.")
    }

    // G-code: leer solo el inicio y el final
    val size = resolver.openAssetFileDescriptor(uri, "r")?.use { it.length } ?: -1L
    if (size in 0..(CHUNK * 2L)) return gcodeResult(String(open().use { it.readBytes() }), name)
    open().use { input ->
        val head = input.readNBytesCompat(CHUNK)
        val tail: ByteArray
        if (size > 0) {
            input.skipFully(size - CHUNK - head.size)
            tail = input.readNBytesCompat(CHUNK)
        } else {
            // Tamaño desconocido: recorrer el archivo guardando los últimos 512 KB
            val ring = ArrayDeque<ByteArray>()
            var kept = 0
            val buf = ByteArray(64 * 1024)
            while (true) {
                val n = input.read(buf)
                if (n < 0) break
                ring.addLast(buf.copyOf(n)); kept += n
                while (kept - ring.first().size >= CHUNK) kept -= ring.removeFirst().size
            }
            tail = ring.fold(ByteArray(0)) { a, b -> a + b }
        }
        return gcodeResult(String(head) + "\n" + String(tail), name)
    }
}

private fun java.io.InputStream.readNBytesCompat(n: Int): ByteArray {
    val out = ByteArray(n)
    var read = 0
    while (read < n) {
        val r = read(out, read, n - read)
        if (r < 0) break
        read += r
    }
    return out.copyOf(read)
}

private fun java.io.InputStream.skipFully(n: Long) {
    var left = n
    while (left > 0) {
        val s = skip(left)
        if (s <= 0) { if (read() < 0) return; left-- } else left -= s
    }
}
