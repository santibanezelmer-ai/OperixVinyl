// Lectura y escritura del documento de NEXORA, migraciones y formato de respaldo. Sin dependencias de Android
// (se prueba en la Mac con org.json).

package cl.calculadora3d.app

import org.json.JSONArray
import org.json.JSONObject
import java.security.MessageDigest

class DataException(message: String) : Exception(message)

// ---------- Utilidades ----------

private fun JSONObject.str(k: String, d: String = "") = if (has(k) && !isNull(k)) optString(k, d) else d
private fun JSONObject.strOrNull(k: String) = if (has(k) && !isNull(k)) optString(k).ifEmpty { null } else null
private fun JSONObject.longOrNull(k: String) = if (has(k) && !isNull(k)) optLong(k) else null
private fun JSONObject.dbl(k: String, d: Double = 0.0) = optDouble(k, d).let { if (it.isNaN()) d else it }
private fun JSONObject.opt(k: String, v: Any?): JSONObject = put(k, v ?: JSONObject.NULL)
private inline fun <T> JSONArray?.mapObjects(f: (JSONObject) -> T): List<T> =
    if (this == null) emptyList() else (0 until length()).map { f(getJSONObject(it)) }
private fun <T> List<T>.toArray(f: (T) -> Any): JSONArray = JSONArray().also { a -> forEach { a.put(f(it)) } }
private inline fun <reified E : Enum<E>> enumOf(name: String, d: E): E = enumValues<E>().firstOrNull { it.name == name } ?: d

// ---------- Entidades ----------

private fun Client.json() = JSONObject().put("id", id).put("name", name).put("kind", kind.name).put("taxId", taxId)
    .put("phone", phone).put("email", email).put("address", address).put("city", city).put("country", country)
    .put("notes", notes).put("createdAt", createdAt).put("updatedAt", updatedAt)

private fun client(o: JSONObject) = Client(o.getString("id"), o.str("name"), enumOf(o.str("kind"), ClientKind.PERSON),
    o.str("taxId"), o.str("phone"), o.str("email"), o.str("address"), o.str("city"), o.str("country"), o.str("notes"),
    o.optLong("createdAt"), o.optLong("updatedAt"))

private fun MaterialUse.json() = JSONObject().put("kind", kind.name).put("category", category).put("label", label)
    .put("quantity", quantity).opt("stockId", stockId)

private fun use(o: JSONObject) = MaterialUse(enumOf(o.str("kind"), StockKind.FILAMENT), o.str("category"), o.str("label"),
    o.dbl("quantity"), o.strOrNull("stockId"))

private fun QuoteItem.json() = JSONObject().put("id", id).put("process", process.name).put("title", title)
    .put("description", description).put("material", material).put("dimensions", dimensions).put("quantity", quantity)
    .put("unitPrice", unitPrice).put("total", total).put("cost", cost).put("uses", uses.toArray { it.json() })

private fun item(o: JSONObject) = QuoteItem(o.getString("id"), enumOf(o.str("process"), Process.PRINT3D), o.str("title"),
    o.str("description"), o.str("material"), o.str("dimensions"), o.optInt("quantity", 1), o.dbl("unitPrice"),
    o.dbl("total"), o.dbl("cost"), o.optJSONArray("uses").mapObjects(::use))

private fun BusinessSnapshot.json() = JSONObject().put("name", name).put("country", country).put("taxLabel", taxLabel)
    .put("taxId", taxId).put("phone", phone).put("email", email).put("address", address)
    .put("validityDays", validityDays).put("terms", terms).opt("logoRef", logoRef)

private fun business(o: JSONObject?) = if (o == null) BusinessSnapshot() else BusinessSnapshot(o.str("name"),
    o.str("country"), o.str("taxLabel"), o.str("taxId"), o.str("phone"), o.str("email"), o.str("address"),
    o.optInt("validityDays", 15), o.str("terms"), o.strOrNull("logoRef"))

private fun QuoteRecord.json() = JSONObject().put("id", id).put("number", number).put("createdAt", createdAt)
    .put("updatedAt", updatedAt).opt("issuedAt", issuedAt).opt("clientId", clientId).put("clientName", clientName)
    .put("items", items.toArray { it.json() }).put("currency", currency).put("business", business.json())
    .put("notes", notes).put("status", status.name).put("statusAt", statusAt).opt("orderId", orderId)

private fun quote(o: JSONObject) = QuoteRecord(o.getString("id"), o.getInt("number"), o.optLong("createdAt"),
    o.optLong("updatedAt"), o.longOrNull("issuedAt"), o.strOrNull("clientId"), o.str("clientName"),
    o.optJSONArray("items").mapObjects(::item), o.str("currency", "CLP"), business(o.optJSONObject("business")),
    o.str("notes"), enumOf(o.str("status"), QuoteStatus.DRAFT), o.optLong("statusAt"), o.strOrNull("orderId"))

private fun StockItem.json() = JSONObject().put("id", id).put("kind", kind.name).put("category", category)
    .put("name", name).put("brand", brand).put("color", color).put("initial", initial).put("widthCm", widthCm)
    .put("price", price).put("purchaseDate", purchaseDate).put("lowStock", lowStock).put("archived", archived)
    .put("createdAt", createdAt).put("updatedAt", updatedAt)

private fun stock(o: JSONObject) = StockItem(o.getString("id"), enumOf(o.str("kind"), StockKind.FILAMENT), o.str("category"),
    o.str("name"), o.str("brand"), o.str("color"), o.dbl("initial"), o.dbl("widthCm"), o.dbl("price"),
    o.str("purchaseDate"), o.dbl("lowStock"), o.optBoolean("archived"), o.optLong("createdAt"), o.optLong("updatedAt"))

private fun StockMovement.json() = JSONObject().put("id", id).put("itemId", itemId).put("type", type.name)
    .put("quantity", quantity).put("date", date).put("reason", reason).opt("orderId", orderId)
    .opt("reversesId", reversesId).opt("reversedById", reversedById)

private fun movement(o: JSONObject) = StockMovement(o.getString("id"), o.getString("itemId"),
    enumOf(o.str("type"), MovementType.ADJUSTMENT), o.dbl("quantity"), o.optLong("date"), o.str("reason"),
    o.strOrNull("orderId"), o.strOrNull("reversesId"), o.strOrNull("reversedById"))

private fun WorkOrder.json() = JSONObject().put("id", id).put("number", number).put("quoteId", quoteId)
    .put("quoteNumber", quoteNumber).opt("clientId", clientId).put("clientName", clientName)
    .put("items", items.toArray { it.json() }).put("currency", currency).put("status", status.name)
    .put("createdAt", createdAt).put("updatedAt", updatedAt).opt("startDate", startDate).opt("dueDate", dueDate)
    .opt("finishedAt", finishedAt).opt("deliveredAt", deliveredAt).put("notes", notes)
    .put("progress", progress.toArray { JSONObject().put("at", it.at).put("text", it.text) })
    .put("stockApplied", stockApplied).put("paidAmount", paidAmount).opt("paidAt", paidAt)

private fun order(o: JSONObject) = WorkOrder(o.getString("id"), o.getInt("number"), o.str("quoteId"), o.optInt("quoteNumber"),
    o.strOrNull("clientId"), o.str("clientName"), o.optJSONArray("items").mapObjects(::item), o.str("currency", "CLP"),
    enumOf(o.str("status"), OrderStatus.PENDING), o.optLong("createdAt"), o.optLong("updatedAt"), o.longOrNull("startDate"),
    o.longOrNull("dueDate"), o.longOrNull("finishedAt"), o.longOrNull("deliveredAt"), o.str("notes"),
    o.optJSONArray("progress").mapObjects { ProgressNote(it.optLong("at"), it.str("text")) },
    o.optBoolean("stockApplied"), o.dbl("paidAmount"), o.longOrNull("paidAt"))

// ---------- Documento ----------

fun dataToJson(d: NexoraData): JSONObject = JSONObject().put("schema", d.schema)
    .put("clients", d.clients.toArray { it.json() }).put("quotes", d.quotes.toArray { it.json() })
    .put("stock", d.stock.toArray { it.json() }).put("movements", d.movements.toArray { it.json() })
    .put("orders", d.orders.toArray { it.json() }).put("quoteSeq", d.quoteSeq).put("orderSeq", d.orderSeq)
    .put("businessCountry", d.businessCountry).opt("activeDraftId", d.activeDraftId)
    .put("logos", JSONObject().also { o -> d.logos.forEach { (k, v) -> o.put(k, v) } })

/** Lee un documento de cualquier versión conocida (migrándolo). Lanza [DataException] si no se puede leer. */
fun dataFromJson(raw: JSONObject): NexoraData {
    val o = migrate(raw)
    return try {
        val logos = o.optJSONObject("logos")
        NexoraData(
            schema = NEXORA_SCHEMA,
            clients = o.optJSONArray("clients").mapObjects(::client),
            quotes = o.optJSONArray("quotes").mapObjects(::quote),
            stock = o.optJSONArray("stock").mapObjects(::stock),
            movements = o.optJSONArray("movements").mapObjects(::movement),
            orders = o.optJSONArray("orders").mapObjects(::order),
            quoteSeq = o.optInt("quoteSeq"),
            orderSeq = o.optInt("orderSeq"),
            businessCountry = o.str("businessCountry", "CL"),
            activeDraftId = o.strOrNull("activeDraftId"),
            logos = logos?.keys()?.asSequence()?.associateWith { logos.getString(it) } ?: emptyMap(),
        )
    } catch (e: DataException) {
        throw e
    } catch (e: Exception) {
        throw DataException("El archivo de datos está dañado: ${e.message}")
    }
}

/**
 * Lleva un documento a la versión actual. Cada versión nueva agrega aquí su paso (1 → 2, 2 → 3…), sin borrar datos.
 * Un documento sin "schema" se trata como versión 1 (la primera que se guardó).
 */
fun migrate(o: JSONObject): JSONObject {
    val v = o.optInt("schema", 1)
    if (v > NEXORA_SCHEMA) throw DataException("Los datos son de una versión más nueva de NEXORA (esquema $v). Actualiza la app.")
    if (v < 1) throw DataException("Versión de datos desconocida ($v).")
    // v1 es la versión actual: no hay pasos todavía.
    return o
}

/**
 * Primer arranque con datos de versiones anteriores: crea el documento a partir de los ajustes que ya existían.
 * El país del negocio sale de la moneda configurada y cada material del catálogo del plotter pasa al inventario con
 * su rollo completo como saldo inicial (se puede ajustar después). Los ajustes antiguos no se modifican.
 */
fun dataFromLegacy(s: Settings, p: PlotterSettings, now: Long, ids: () -> String): NexoraData {
    val stock = p.materials.map { m ->
        StockItem(m.id, StockKind.PLOTTER, m.categoryId, m.name, m.brand, m.color, m.lengthCm, m.widthCm, m.price,
            m.purchaseDate, 0.0, false, now, now)
    }
    val movements = stock.map {
        StockMovement(ids(), it.id, MovementType.PURCHASE, it.initial, now, "Saldo inicial (material del catálogo existente)")
    }
    return NexoraData(stock = stock, movements = movements, businessCountry = countryForCurrency(s.currency))
}

// ---------- Respaldo ----------

const val BACKUP_FORMAT = "nexora-respaldo"

/** Ajustes guardados por las versiones anteriores (se respaldan tal cual). */
data class LegacyPrefs(val settings3d: String?, val plotter: String?)

data class BackupContent(val data: NexoraData, val legacy: LegacyPrefs, val createdAt: Long)

data class BackupCheck(
    val content: BackupContent?,
    val errors: List<String>,
    val warnings: List<String>,
) {
    val ok: Boolean get() = content != null && errors.isEmpty()
}

fun sha256(text: String): String =
    MessageDigest.getInstance("SHA-256").digest(text.toByteArray(Charsets.UTF_8)).joinToString("") { "%02x".format(it) }

/** El contenido va como texto dentro del archivo, así la suma de verificación no depende del orden de las claves. */
fun makeBackup(d: NexoraData, legacy: LegacyPrefs, now: Long): String {
    val payload = JSONObject().put("data", dataToJson(d)).opt("settings3d", legacy.settings3d).opt("plotter", legacy.plotter)
        .toString()
    return JSONObject().put("format", BACKUP_FORMAT).put("schema", NEXORA_SCHEMA).put("app", "NEXORA Calculadora")
        .put("createdAt", now).put("payload", payload).put("sha256", sha256(payload)).toString(2)
}

/** Valida un respaldo antes de restaurarlo: formato, suma de verificación, versión y referencias entre datos. */
fun checkBackup(text: String): BackupCheck {
    val root = try { JSONObject(text) } catch (e: Exception) { return BackupCheck(null, listOf("El archivo no es un respaldo de NEXORA (no es JSON)."), emptyList()) }
    if (root.optString("format") != BACKUP_FORMAT) return BackupCheck(null, listOf("El archivo no es un respaldo de NEXORA."), emptyList())
    val payload = root.optString("payload")
    if (payload.isEmpty() || sha256(payload) != root.optString("sha256"))
        return BackupCheck(null, listOf("El respaldo está incompleto o fue modificado (la suma de verificación no coincide)."), emptyList())
    val p = try { JSONObject(payload) } catch (e: Exception) { return BackupCheck(null, listOf("El contenido del respaldo está dañado."), emptyList()) }
    val data = try { dataFromJson(p.getJSONObject("data")) } catch (e: Exception) {
        return BackupCheck(null, listOf(e.message ?: "No se pudieron leer los datos."), emptyList())
    }
    val legacy = LegacyPrefs(p.strOrNull("settings3d"), p.strOrNull("plotter"))
    val (errors, warnings) = integrity(data)
    return BackupCheck(BackupContent(data, legacy, root.optLong("createdAt")), errors, warnings)
}

/** Revisa que las relaciones entre datos sean coherentes. Errores impiden restaurar; advertencias no. */
fun integrity(d: NexoraData): Pair<List<String>, List<String>> {
    val errors = mutableListOf<String>()
    val warnings = mutableListOf<String>()
    fun dup(kind: String, ids: List<String>) { if (ids.size != ids.toSet().size) errors += "Hay $kind con identificadores repetidos." }
    dup("clientes", d.clients.map { it.id }); dup("presupuestos", d.quotes.map { it.id }); dup("materiales", d.stock.map { it.id })
    dup("movimientos", d.movements.map { it.id }); dup("órdenes", d.orders.map { it.id })
    val stockIds = d.stock.map { it.id }.toSet()
    val moveIds = d.movements.map { it.id }.toSet()
    val missingItem = d.movements.count { it.itemId !in stockIds }
    if (missingItem > 0) errors += "$missingItem movimientos de inventario apuntan a materiales que no existen."
    if (d.movements.any { it.reversesId != null && it.reversesId !in moveIds }) errors += "Hay reversas de movimientos que no existen."
    if (d.orders.any { d.quote(it.quoteId) == null }) warnings += "Algunas órdenes no tienen su presupuesto de origen."
    if (d.quotes.any { it.clientId != null && d.client(it.clientId) == null }) warnings += "Algunos presupuestos apuntan a clientes que ya no existen (se conserva el nombre copiado)."
    if (d.quotes.any { it.business.logoRef != null && it.business.logoRef !in d.logos }) warnings += "Faltan logos de algunos presupuestos."
    if (d.quoteSeq < (d.quotes.maxOfOrNull { it.number } ?: 0)) errors += "La numeración de presupuestos es inconsistente."
    if (d.orderSeq < (d.orders.maxOfOrNull { it.number } ?: 0)) errors += "La numeración de órdenes es inconsistente."
    return errors to warnings
}
