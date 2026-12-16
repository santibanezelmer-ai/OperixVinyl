// Sección "Calcular": nueva impresión, resultado y envío del presupuesto.

package cl.calculadora3d.app

import android.os.Build
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

@Composable
fun CalculateScreen(vm: CalculatorViewModel, pvm: PlotterViewModel, go: (Tab) -> Unit) {
    val result = vm.result
    val plotter = vm.process == Process.PLOTTER
    ScreenColumn("Cotizar", if (plotter) "Corte en plotter: material, medidas y cantidad para obtener el precio sugerido."
        else "Impresión 3D: importa o ingresa los datos y obtén el precio sugerido.") {
        ProcessSelector(vm.process, vm::choose)
        if (plotter) {
            PlotterForm(vm, pvm, go)
        } else {
            ImportCard(vm)

            // 1 · Pieza
            Card(1, "La pieza") {
                Field("Nombre de la pieza — opcional") {
                    Input(vm.name, { vm.name = it }, "Ej. Soporte de audífonos")
                }
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    NumField("Filamento", vm.grams, { vm.grams = it }, unit = "g", placeholder = "50")
                    NumField("Impresión", vm.hours, { vm.hours = it }, unit = "h", placeholder = "3,5")
                    NumField("Cantidad", vm.qty, { vm.qty = it }, integer = true)
                }
                Hint("Gramos y horas los entrega tu slicer (Bambu Studio, OrcaSlicer, PrusaSlicer…).")
            }

            // 2 · Material
            Card(2, "Material") {
                MaterialSelector(vm)
                val cur = vm.s.cur
                Hint(Material.entries.joinToString(" · ") { "${it.name} ${money(vm.s.price(it), cur)}/g" })
                LinkText("Editar precios en Costos") { go(Tab.COSTS) }
            }

            // 3 · Parámetros
            Card(3, "Parámetros de cálculo") {
                ParamsSummary(vm)
                LinkText("Ajustar en Costos", Modifier.padding(top = 6.dp)) { go(Tab.COSTS) }
            }

            // Resultado
            ResultCard(vm, result)

            if (result != null) SendQuoteCard(vm, makeQuote = vm::makeQuote, onPreview = { go(Tab.QUOTES) })
        }
    }
}

@Composable
private fun MaterialSelector(vm: CalculatorViewModel) {
    Row(Modifier.padding(top = 10.dp).fillMaxWidth().background(C.bg, RoundedCornerShape(10.dp)).padding(3.dp)) {
        Material.entries.forEach { m ->
            val on = vm.material == m
            Box(
                Modifier.weight(1f).clip(RoundedCornerShape(8.dp))
                    .background(if (on) Color.White else Color.Transparent)
                    .clickable { vm.selectMaterial(m) }.padding(vertical = 9.dp),
                contentAlignment = Alignment.Center,
            ) { Text(m.name, color = if (on) C.primary else C.muted, fontWeight = FontWeight.SemiBold) }
        }
    }
}

/** Resumen (solo lectura) de los costos y márgenes que se aplican; se editan en "Costos". */
@Composable
private fun ParamsSummary(vm: CalculatorViewModel) {
    val s = vm.s
    fun fm(x: Double) = money(x, s.cur)
    val printer = PRINTERS.firstOrNull { it.id == s.printerId }?.name ?: "Otra / personalizada"
    Column(Modifier.padding(top = 8.dp)) {
        ParamRow("Impresora", printer)
        ParamRow("Depreciación", "${fm(s.depreciation)}/h")
        ParamRow("Luz · boquilla", "${fm(s.electricity)}/h · ${fm(s.nozzleWear)}/h")
        ParamRow("Multiplicador", "${num(s.multiplier)}x")
        ParamRow("Precio mínimo", if (s.minOrder > 0) fm(s.minOrder) else "Sin mínimo")
        ParamRow("Mayorista ($WHOLESALE_FROM+ u.)", "${num(s.wholesaleLow)} % – ${num(s.wholesaleHigh)} %")
    }
}

@Composable
private fun ParamRow(label: String, value: String) {
    Row(Modifier.fillMaxWidth().padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(label, fontSize = 13.sp, color = C.muted, modifier = Modifier.weight(1f))
        Text(value, fontSize = 13.sp, color = C.text, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

// ---------- Resultado ----------

@Composable
private fun ResultCard(vm: CalculatorViewModel, r: CalcResult?) {
    if (r == null) {
        CardBox {
            Column(Modifier.fillMaxWidth().padding(vertical = 12.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                Text("Tu resultado aparecerá aquí", color = C.text, fontWeight = FontWeight.SemiBold)
                Hint("Ingresa los gramos y las horas de la pieza para empezar.", center = true)
            }
        }
        return
    }
    val cur = vm.s.cur
    fun fm(x: Double) = money(x, cur)
    val piece = vm.piece
    val qty = piece.qty
    val units = "$qty ${if (qty == 1) "unidad" else "unidades"}"
    Column(Modifier.fillMaxWidth().padding(top = 4.dp).background(C.primary, RoundedCornerShape(16.dp)).padding(20.dp)) {
        if (!r.wholesale) {
            Text("Precio de venta sugerido", color = Color(0xFFBFDBFE), fontSize = 13.sp)
            Text(fm(r.total), color = Color.White, fontSize = 34.sp, fontWeight = FontWeight.ExtraBold, modifier = Modifier.padding(top = 4.dp))
            Text(if (qty == 1) "por 1 unidad" else "${fm(r.unitPrice)} por unidad · $units", color = C.primarySoft, fontSize = 13.sp, modifier = Modifier.padding(top = 4.dp))
            if (r.minApplied) {
                Text("Se aplicó el precio mínimo (${fm(r.rawTotal)} quedaba bajo el piso)", color = Color.White, fontSize = 12.sp,
                    modifier = Modifier.padding(top = 10.dp).background(Color.White.copy(alpha = 0.18f), RoundedCornerShape(999.dp))
                        .padding(horizontal = 10.dp, vertical = 4.dp))
            }
        } else {
            Text("Pedido mayorista — rango sugerido", color = Color(0xFFBFDBFE), fontSize = 13.sp)
            Text("${fm(r.low)} – ${fm(r.high)}", color = Color.White, fontSize = 30.sp, fontWeight = FontWeight.ExtraBold, modifier = Modifier.padding(top = 4.dp))
            Text("${fm(r.unitLow)} a ${fm(r.unitHigh)} por unidad · $units", color = C.primarySoft, fontSize = 13.sp, modifier = Modifier.padding(top = 4.dp))
        }
    }

    if (r.wholesale) {
        CardBox {
            Row { NumField("Precio final para el cliente (total)", vm.finalPrice, { vm.finalPrice = it }, prefix = cur.symbol, integer = cur.decimals == 0) }
            Hint("El rango es solo una guía: define el total que verá tu cliente en el PDF y en WhatsApp.")
        }
    }

    CardBox {
        Text("Desglose del costo", fontSize = 16.sp, fontWeight = FontWeight.Bold, color = C.text)
        Line("Máquina por unidad", "${num(piece.hours)} h × ${fm(r.machineRate)}/h", fm(r.machineUnit))
        val matDetail = piece.activeMix?.joinToString(" + ") { "${it.material} ${num(it.grams)} g" }
            ?: "${num(piece.grams)} g × ${fm(vm.s.price(piece.material))}/g (${piece.material})"
        Line("Material por unidad", matDetail, fm(r.materialUnit))
        Line("Costo por unidad", null, fm(r.unitCost))
        Line("Costo total ($units)", null, fm(r.totalCost), bold = true)
        if (!r.wholesale) {
            Line("Ganancia estimada", "${num(vm.s.multiplier)}x el costo", fm(r.profit), green = true)
        } else {
            Hint("Desde $WHOLESALE_FROM unidades el rango usa márgenes de ${num(vm.s.wholesaleLow)} % a ${num(vm.s.wholesaleHigh)} % sobre el costo.")
        }
    }
}

// ---------- Enviar presupuesto (se usa en Calcular y en Presupuestos) ----------

@Composable
internal fun SendQuoteCard(vm: CalculatorViewModel, makeQuote: () -> Quote?, onPreview: (() -> Unit)? = null) {
    val context = LocalContext.current
    val focus = LocalFocusManager.current
    var alert by remember { mutableStateOf<String?>(null) }
    val enabled = makeQuote() != null
    CardBox {
        Text("Enviar presupuesto", fontSize = 16.sp, fontWeight = FontWeight.Bold, color = C.text)
        Field("Cliente — opcional") { Input(vm.client, { vm.client = it }, "Ej. María González") }
        Row(Modifier.padding(top = 14.dp).alpha(if (enabled) 1f else 0.45f), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlineBtn("PDF", Modifier.weight(1f), enabled) {
                focus.clearFocus()
                makeQuote()?.let { q -> runCatching { exportPdf(context, q) }.onFailure { alert = it.message ?: it.toString() } }
            }
            OutlineBtn("Copiar texto", Modifier.weight(1.4f), enabled) {
                focus.clearFocus()
                makeQuote()?.let { q ->
                    copyQuote(context, q)
                    // Android 13+ ya muestra su propio aviso al copiar
                    if (Build.VERSION.SDK_INT < 33) Toast.makeText(context, "Presupuesto copiado", Toast.LENGTH_SHORT).show()
                }
            }
        }
        Button(
            onClick = { makeQuote()?.let { if (!sendWhatsApp(context, it)) alert = "¿Tienes WhatsApp instalado?" } },
            enabled = enabled,
            shape = RoundedCornerShape(10.dp),
            colors = ButtonDefaults.buttonColors(containerColor = C.green, disabledContainerColor = C.green.copy(alpha = 0.45f)),
            modifier = Modifier.padding(top = 8.dp).fillMaxWidth().height(46.dp),
        ) { Text("Enviar por WhatsApp", fontWeight = FontWeight.Bold, color = Color.White) }
        if (!enabled) Hint("Define el precio final para el cliente para poder enviarlo.", center = true)
        else Hint("El presupuesto no incluye tus costos ni tu margen.", center = true)
        if (onPreview != null && enabled) {
            LinkText("Ver cómo lo recibe tu cliente", Modifier.align(Alignment.CenterHorizontally), onClick = onPreview)
        }
    }
    alert?.let { msg ->
        AlertDialog(
            onDismissRequest = { alert = null },
            title = { Text("No se pudo completar") },
            text = { Text(msg) },
            confirmButton = { TextButton({ alert = null }) { Text("OK") } },
        )
    }
}

// ---------- Importar ----------

@Composable
private fun ImportCard(vm: CalculatorViewModel) {
    val focus = LocalFocusManager.current
    val pickFile = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) vm.importFile(uri)
    }
    Column(
        Modifier.fillMaxWidth().background(C.card, RoundedCornerShape(16.dp))
            .border(1.dp, C.primary, RoundedCornerShape(16.dp)).padding(16.dp),
    ) {
        Text("Importar tiempos y filamento", fontSize = 16.sp, fontWeight = FontWeight.Bold, color = C.text)
        Hint("Pega un enlace de MakerWorld o abre un .3mf / .gcode laminado (Bambu Studio, OrcaSlicer, PrusaSlicer, Cura).")
        Row(Modifier.padding(top = 10.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Input(vm.link, { vm.link = it }, "https://makerworld.com/…/models/…", Modifier.weight(1f), fontSize = 14,
                keyboard = KeyboardOptions(keyboardType = KeyboardType.Uri, imeAction = ImeAction.Go, autoCorrectEnabled = false),
                actions = KeyboardActions(onGo = { focus.clearFocus(); vm.readLink(vm.link) }))
            Button(
                onClick = { focus.clearFocus(); vm.readLink(vm.link) }, enabled = !vm.busy,
                shape = RoundedCornerShape(10.dp), modifier = Modifier.height(44.dp),
                colors = ButtonDefaults.buttonColors(containerColor = C.primary, disabledContainerColor = C.primary.copy(alpha = 0.45f)),
            ) { Text("Leer", fontWeight = FontWeight.Bold, color = Color.White) }
        }
        OutlineBtn("Abrir archivo .3mf / .gcode", Modifier.fillMaxWidth().padding(top = 8.dp), !vm.busy, height = 44) {
            pickFile.launch(arrayOf("*/*"))
        }

        if (vm.busy) {
            Row(Modifier.padding(top = 12.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                CircularProgressIndicator(Modifier.size(18.dp), color = C.primary, strokeWidth = 2.dp)
                Text(if (vm.loadingUrl != null) "Leyendo MakerWorld…" else "Leyendo archivo…", fontSize = 12.sp, color = C.muted)
            }
        }
        vm.importError?.let { Text(it, color = C.red, fontSize = 13.sp, lineHeight = 18.sp, modifier = Modifier.padding(top = 10.dp)) }

        vm.importResult?.let { res ->
            Column(Modifier.padding(top = 12.dp)) {
                Text(res.name, fontSize = 15.sp, fontWeight = FontWeight.Bold, color = C.text, maxLines = 2, overflow = TextOverflow.Ellipsis)
                val src = when (res.source) {
                    ImportSource.MAKERWORLD -> "Perfiles de MakerWorld"
                    ImportSource.THREE_MF -> "Proyecto .3mf"
                    ImportSource.GCODE -> "G-code"
                }
                Hint("$src · toca uno para usarlo")
                res.options.forEach { o ->
                    val on = o.id == vm.selected
                    Column(
                        Modifier.padding(top = 8.dp).fillMaxWidth().clip(RoundedCornerShape(10.dp))
                            .background(if (on) C.primarySoft else Color.Transparent)
                            .border(1.dp, if (on) C.primary else C.border, RoundedCornerShape(10.dp))
                            .clickable { vm.applyOption(res, o) }.padding(12.dp),
                    ) {
                        Text(o.title, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, color = if (on) C.primary else C.text,
                            maxLines = 2, overflow = TextOverflow.Ellipsis)
                        val types = o.filaments.map { it.type }.filter { it.isNotEmpty() }.distinct()
                        val meta = buildString {
                            append("${fmtTime(o.seconds)} · ${num(o.grams)} g")
                            if (types.isNotEmpty()) append(" · " + types.joinToString(" + "))
                            o.printer?.let { append(" · $it") }
                        }
                        Text(meta, fontSize = 12.sp, color = C.muted, modifier = Modifier.padding(top = 4.dp))
                    }
                }
                vm.notes.forEach { Text("• $it", fontSize = 12.sp, color = C.amber, lineHeight = 17.sp, modifier = Modifier.padding(top = 8.dp)) }
            }
        }
    }
}
