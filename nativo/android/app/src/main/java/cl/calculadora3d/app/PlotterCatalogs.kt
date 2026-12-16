// Catálogos del plotter: crear, editar y eliminar materiales y máquinas.

package cl.calculadora3d.app

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import java.util.Locale
import kotlin.math.abs

/** Montos pequeños (precio por cm²) con hasta 4 decimales, con los separadores de la moneda. */
fun moneyRate(n: Double, c: Currency): String {
    if (!n.isFinite()) return ""
    val decimals = if (abs(n) >= 100) c.decimals else 4
    var t = String.format(Locale.US, "%.${decimals}f", n)
    if (decimals > c.decimals && t.contains('.')) t = t.trimEnd('0').trimEnd('.')
    val parts = t.split('.')
    val whole = parts[0].reversed().chunked(3).joinToString(c.thousands.toString()).reversed()
    val dec = if (parts.size > 1) c.decimal + parts[1] else ""
    return c.symbol + (if (c.symbol == "$") "" else " ") + whole + dec
}

/** "30 × 500 cm" */
fun dims(w: Double, l: Double) = "${num(w)} × ${num(l)} cm"

// ---------- Listas ----------

@Composable
internal fun MaterialRow(m: PlotterMaterial, s: PlotterSettings, cur: Currency, selected: Boolean = false, onClick: () -> Unit) {
    Column(
        Modifier.padding(top = 8.dp).fillMaxWidth().clip(RoundedCornerShape(10.dp))
            .background(if (selected) C.primarySoft else Color.Transparent)
            .border(1.dp, if (selected) C.primary else C.border, RoundedCornerShape(10.dp))
            .clickable(onClick = onClick).padding(12.dp),
    ) {
        Text(m.name, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, color = if (selected) C.primary else C.text,
            maxLines = 1, overflow = TextOverflow.Ellipsis)
        val cat = s.category(m.categoryId)
        val meta = listOfNotNull(cat?.name, m.brand.ifBlank { null }, m.color.ifBlank { null }).joinToString(" · ")
        if (meta.isNotEmpty()) Text(meta, fontSize = 12.sp, color = C.muted, modifier = Modifier.padding(top = 2.dp))
        Text("${dims(m.widthCm, m.lengthCm)} · ${money(m.price, cur)} · ${moneyRate(m.pricePerCm2, cur)}/cm² · ${money(m.pricePerMeter, cur)}/m",
            fontSize = 12.sp, color = C.muted, modifier = Modifier.padding(top = 2.dp))
    }
}

/** Capacidades conocidas de la máquina, o aviso si faltan. */
fun machineSummary(m: PlotterMachine): String {
    val parts = listOfNotNull(
        m.cutWidthCm?.let { "corte ${num(it)} cm" },
        m.maxMediaWidthCm?.let { "material hasta ${num(it)} cm" },
        m.maxCutLengthCm?.let { "largo hasta ${num(it)} cm" },
    )
    return if (parts.isEmpty()) "Medidas sin completar" else parts.joinToString(" · ")
}

@Composable
internal fun MachineRow(m: PlotterMachine, onClick: () -> Unit) {
    Column(
        Modifier.padding(top = 8.dp).fillMaxWidth().clip(RoundedCornerShape(10.dp))
            .border(1.dp, C.border, RoundedCornerShape(10.dp)).clickable(onClick = onClick).padding(12.dp),
    ) {
        Text(m.name, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, color = C.text)
        val unknown = m.cutWidthCm == null && m.maxMediaWidthCm == null && m.maxCutLengthCm == null
        Text(machineSummary(m), fontSize = 12.sp, color = if (unknown) C.amber else C.muted, modifier = Modifier.padding(top = 2.dp))
    }
}

// ---------- Editores ----------

@Composable
private fun EditorFrame(
    title: String,
    subtitle: String,
    canSave: Boolean,
    onSave: () -> Unit,
    onCancel: () -> Unit,
    onDelete: (() -> Unit)?,
    deleteQuestion: String,
    content: @Composable () -> Unit,
) {
    var confirmDelete by remember { mutableStateOf(false) }
    BackHandler(onBack = onCancel)
    ScreenColumn(title, subtitle) {
        LinkText("‹ Cancelar", onClick = onCancel)
        content()
        Button(
            onClick = onSave, enabled = canSave, shape = RoundedCornerShape(10.dp),
            colors = ButtonDefaults.buttonColors(containerColor = C.primary, disabledContainerColor = C.primary.copy(alpha = 0.45f)),
            modifier = Modifier.fillMaxWidth().height(48.dp),
        ) { Text("Guardar", fontWeight = FontWeight.Bold, color = Color.White) }
        if (onDelete != null) {
            TextButton(onClick = { confirmDelete = true }, modifier = Modifier.align(Alignment.CenterHorizontally)) {
                Text("Eliminar", color = C.red, fontWeight = FontWeight.SemiBold)
            }
        }
    }
    if (confirmDelete && onDelete != null) {
        AlertDialog(
            onDismissRequest = { confirmDelete = false },
            title = { Text("Eliminar") },
            text = { Text(deleteQuestion) },
            confirmButton = { TextButton({ confirmDelete = false; onDelete() }) { Text("Eliminar", color = C.red) } },
            dismissButton = { TextButton({ confirmDelete = false }) { Text("Cancelar") } },
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun MaterialEditor(pvm: PlotterViewModel, d: MaterialDraft, cur: Currency) {
    val built = d.build()
    EditorFrame(
        title = if (d.id == null) "Nuevo material" else "Editar material",
        subtitle = "Rollo u hoja para el plotter. Las medidas van en centímetros y el precio en ${cur.plural}.",
        canSave = built != null,
        onSave = { built?.let { pvm.saveMaterial(it) }; pvm.closeEditor() },
        onCancel = pvm::closeEditor,
        onDelete = d.id?.let { id -> { pvm.deleteMaterial(id); pvm.closeEditor() } },
        deleteQuestion = "¿Eliminar «${d.name}» del catálogo?",
    ) {
        SectionCard("Material") {
            Field("Nombre") { Input(d.name, { d.name = it }, "Ej. Vinilo Oracal 651") }
            Text("Categoría", fontSize = 13.sp, color = C.label, modifier = Modifier.padding(top = 10.dp, bottom = 6.dp))
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                pvm.ps.categories.forEach { c ->
                    val on = c.id == d.categoryId
                    Text("${c.name} · ×${num(c.factor)}", fontSize = 13.sp, color = if (on) C.primary else C.text,
                        fontWeight = if (on) FontWeight.SemiBold else FontWeight.Normal,
                        modifier = Modifier.clip(CircleShape).background(if (on) C.primarySoft else Color.Transparent)
                            .border(1.dp, if (on) C.primary else C.border, CircleShape)
                            .clickable { d.categoryId = c.id }.padding(horizontal = 12.dp, vertical = 8.dp))
                }
            }
            Hint("El factor de la categoría se ajusta en Costos → Plotter.")
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Column(Modifier.weight(1f)) { Field("Marca") { Input(d.brand, { d.brand = it }, "Opcional") } }
                Column(Modifier.weight(1f)) { Field("Color") { Input(d.color, { d.color = it }, "Ej. Negro") } }
            }
        }
        SectionCard("Medidas y precio") {
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                NumField("Ancho", d.width, { d.width = it }, unit = "cm", placeholder = "30")
                NumField("Largo", d.length, { d.length = it }, unit = "cm", placeholder = "500")
            }
            Row { NumField("Precio de compra", d.price, { d.price = it }, prefix = cur.symbol, placeholder = "0") }
            if (built != null) {
                Column(Modifier.padding(top = 12.dp).fillMaxWidth().background(C.bg, RoundedCornerShape(10.dp)).padding(12.dp)) {
                    Text("Superficie: ${num(built.areaCm2)} cm²", fontSize = 13.sp, color = C.text)
                    Text("Precio por cm²: ${moneyRate(built.pricePerCm2, cur)}", fontSize = 13.sp, color = C.text)
                    Text("Precio por metro lineal: ${money(built.pricePerMeter, cur)}", fontSize = 13.sp, color = C.text)
                }
            } else {
                Hint("Completa nombre, ancho, largo y precio para guardar.")
            }
        }
        SectionCard("Compra — opcional") {
            Field("Proveedor") { Input(d.supplier, { d.supplier = it }, "Ej. Distribuidora") }
            Field("Fecha de compra") { Input(d.purchaseDate, { d.purchaseDate = it }, "dd-mm-aaaa") }
            Field("Observaciones") { Input(d.notes, { d.notes = it }, "Ej. Mate, para exterior", lines = 3) }
        }
    }
}

@Composable
fun MachineEditor(pvm: PlotterViewModel, d: MachineDraft, cur: Currency) {
    val built = d.build()
    EditorFrame(
        title = if (d.id == null) "Nuevo plotter" else "Editar plotter",
        subtitle = "Deja vacío lo que no sepas: la app no inventa capacidades. Revisa el manual de tu máquina.",
        canSave = built != null,
        onSave = { built?.let { pvm.saveMachine(it) }; pvm.closeEditor() },
        onCancel = pvm::closeEditor,
        onDelete = d.id?.let { id -> { pvm.deleteMachine(id); pvm.closeEditor() } },
        deleteQuestion = "¿Eliminar «${d.name}»?",
    ) {
        SectionCard("Máquina") {
            Field("Nombre") { Input(d.name, { d.name = it }, "Ej. Silhouette Cameo 5") }
        }
        SectionCard("Capacidades", "Se usan en el cálculo por rollo: el ancho útil es el menor entre el material y el ancho de corte.") {
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                NumField("Ancho de corte", d.cutWidth, { d.cutWidth = it }, unit = "cm", placeholder = "—")
                NumField("Material máx.", d.mediaWidth, { d.mediaWidth = it }, unit = "cm", placeholder = "—")
            }
            Row { NumField("Largo máximo de corte", d.maxLength, { d.maxLength = it }, unit = "cm", placeholder = "—") }
        }
        SectionCard("Costo de uso — opcional", "Depreciación, luz de la máquina u otros, por hora. Se multiplica por el tiempo estimado del trabajo.") {
            Row { NumField("Costo por hora", d.hourly, { d.hourly = it }, prefix = cur.symbol, placeholder = "0") }
        }
        SectionCard("Observaciones") {
            Input(d.notes, { d.notes = it }, "Fuente de las medidas, accesorios…", Modifier.fillMaxWidth().padding(top = 10.dp), lines = 3,
                keyboard = KeyboardOptions(keyboardType = KeyboardType.Text))
        }
    }
}
