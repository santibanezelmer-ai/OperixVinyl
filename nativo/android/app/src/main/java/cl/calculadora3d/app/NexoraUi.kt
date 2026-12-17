// Componentes compartidos de las pantallas de gestión: sub-pantallas con Atrás, buscador, filtros, insignias de
// estado, estados vacíos, indicadores, confirmaciones y selector de fecha.

package cl.calculadora3d.app

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.DatePicker
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberDatePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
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
import kotlinx.coroutines.delay
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone

fun fmtDay(t: Long?): String = if (t == null) "—" else SimpleDateFormat("dd-MM-yyyy", Locale.US).format(Date(t))
fun fmtDayTime(t: Long): String = SimpleDateFormat("dd-MM-yyyy HH:mm", Locale.US).format(Date(t))

/** Pantalla que se abre encima de una sección: barra con "‹ Volver", título y contenido con scroll. */
@Composable
fun SubScreen(title: String, subtitle: String? = null, onBack: () -> Unit, content: @Composable ColumnScope.() -> Unit) {
    BackHandler(onBack = onBack)
    Column(Modifier.fillMaxSize().background(C.bg)) {
        Row(Modifier.fillMaxWidth().background(C.card).padding(horizontal = 8.dp, vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            Text("‹ Volver", color = C.primary, fontSize = 15.sp, fontWeight = FontWeight.SemiBold,
                modifier = Modifier.clip(RoundedCornerShape(8.dp)).clickable(onClick = onBack).padding(horizontal = 8.dp, vertical = 10.dp))
        }
        Box(Modifier.fillMaxWidth().height(1.dp).background(C.border))
        Column(
            Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp, vertical = 16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text(title, color = C.text, fontSize = 24.sp, fontWeight = FontWeight.ExtraBold, lineHeight = 29.sp)
            if (subtitle != null) Text(subtitle, color = C.muted, fontSize = 14.sp, lineHeight = 20.sp)
            content()
            Spacer(Modifier.height(16.dp))
        }
    }
}

@Composable
fun SearchBox(value: String, onChange: (String) -> Unit, placeholder: String) {
    Row(Modifier.fillMaxWidth().background(C.card, RoundedCornerShape(12.dp)).border(1.dp, C.border, RoundedCornerShape(12.dp))
        .padding(start = 12.dp), verticalAlignment = Alignment.CenterVertically) {
        Text("⌕", color = C.muted, fontSize = 18.sp)
        Input(value, onChange, placeholder, Modifier.weight(1f).padding(start = 4.dp))
        if (value.isNotEmpty()) Text("✕", color = C.muted, modifier = Modifier.clip(CircleShape).clickable { onChange("") }.padding(12.dp))
    }
}

@Composable
fun Chip(text: String, on: Boolean, onClick: () -> Unit) {
    Text(text, fontSize = 13.sp, color = if (on) C.primary else C.text, fontWeight = if (on) FontWeight.SemiBold else FontWeight.Normal, maxLines = 1,
        modifier = Modifier.clip(CircleShape).background(if (on) C.primarySoft else C.card)
            .border(1.dp, if (on) C.primary else C.border, CircleShape).clickable(onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 7.dp))
}

/** Fila de filtros con scroll horizontal. */
@Composable
fun ChipRow(content: @Composable RowScope.() -> Unit) {
    Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp), content = content)
}

@Composable
fun Badge(text: String, color: Color) {
    Text(text, fontSize = 11.sp, fontWeight = FontWeight.Bold, color = color, maxLines = 1,
        modifier = Modifier.background(color.copy(alpha = 0.12f), RoundedCornerShape(999.dp)).padding(horizontal = 8.dp, vertical = 3.dp))
}

fun QuoteStatus.color(): Color = when (this) {
    QuoteStatus.DRAFT -> C.muted; QuoteStatus.SENT -> C.primary; QuoteStatus.ACCEPTED -> C.green
    QuoteStatus.REJECTED -> C.red; QuoteStatus.EXPIRED -> C.amber
}

fun OrderStatus.color(): Color = when (this) {
    OrderStatus.PENDING -> C.muted; OrderStatus.IN_PRODUCTION -> C.primary; OrderStatus.PAUSED -> C.amber
    OrderStatus.DONE -> C.green; OrderStatus.DELIVERED -> Color(0xFF0F766E); OrderStatus.CANCELLED -> C.red
}

fun stockColor(status: String): Color = when (status) { "Disponible" -> C.green; "Stock bajo" -> C.amber; else -> C.red }

/** Fila tocable de una lista: título, detalle, valor a la derecha e insignia opcional. */
@Composable
fun ListRow(title: String, detail: String?, value: String? = null, badge: (@Composable () -> Unit)? = null, onClick: () -> Unit) {
    Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(C.card).border(1.dp, C.border, RoundedCornerShape(12.dp))
        .clickable(onClick = onClick).padding(14.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(title, color = C.text, fontWeight = FontWeight.SemiBold, fontSize = 15.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            if (!detail.isNullOrBlank()) Text(detail, color = C.muted, fontSize = 12.sp, lineHeight = 17.sp, maxLines = 2, overflow = TextOverflow.Ellipsis,
                modifier = Modifier.padding(top = 2.dp))
        }
        Column(horizontalAlignment = Alignment.End, modifier = Modifier.padding(start = 8.dp)) {
            if (value != null) Text(value, color = C.text, fontWeight = FontWeight.Bold, fontSize = 15.sp)
            if (badge != null) Box(Modifier.padding(top = 4.dp)) { badge() }
        }
    }
}

@Composable
fun EmptyState(title: String, text: String, action: String? = null, onAction: () -> Unit = {}) {
    CardBox {
        Column(Modifier.fillMaxWidth().padding(vertical = 14.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            Text(title, color = C.text, fontWeight = FontWeight.SemiBold, fontSize = 15.sp)
            Hint(text, center = true)
            if (action != null) OutlineBtn(action, Modifier.padding(top = 12.dp), height = 42, onClick = onAction)
        }
    }
}

@Composable
fun PrimaryBtn(text: String, modifier: Modifier = Modifier.fillMaxWidth(), color: Color = C.primary, enabled: Boolean = true, onClick: () -> Unit) {
    Button(onClick = onClick, enabled = enabled, shape = RoundedCornerShape(10.dp),
        colors = ButtonDefaults.buttonColors(containerColor = color, disabledContainerColor = color.copy(alpha = 0.4f)),
        modifier = modifier.heightIn(min = 46.dp)) { Text(text, fontWeight = FontWeight.Bold, color = Color.White, maxLines = 1, overflow = TextOverflow.Ellipsis) }
}

/** Indicador del panel: cifra grande con etiqueta y detalle. */
@Composable
fun RowScope.Kpi(label: String, value: String, detail: String? = null, color: Color = C.text, onClick: (() -> Unit)? = null) {
    Column(Modifier.weight(1f).clip(RoundedCornerShape(14.dp)).background(C.card).border(1.dp, C.border, RoundedCornerShape(14.dp))
        .let { if (onClick != null) it.clickable(onClick = onClick) else it }.padding(12.dp)) {
        Text(label, color = C.muted, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
        Text(value, color = color, fontSize = 20.sp, fontWeight = FontWeight.ExtraBold, maxLines = 1, overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(top = 2.dp))
        if (detail != null) Text(detail, color = C.muted, fontSize = 11.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

/** Barra de proporción (stock disponible, distribución 3D / plotter). */
@Composable
fun Bar(fraction: Float, color: Color, modifier: Modifier = Modifier) {
    Box(modifier.fillMaxWidth().height(8.dp).clip(CircleShape).background(C.border)) {
        Box(Modifier.fillMaxWidth(fraction.coerceIn(0f, 1f)).height(8.dp).clip(CircleShape).background(color))
    }
}

/** Dato en dos columnas: etiqueta y valor. */
@Composable
fun InfoRow(label: String, value: String) {
    Row(Modifier.fillMaxWidth().padding(vertical = 5.dp)) {
        Text(label, color = C.muted, fontSize = 13.sp, modifier = Modifier.width(130.dp))
        Text(value, color = C.text, fontSize = 14.sp, modifier = Modifier.weight(1f))
    }
}

@Composable
fun LabeledInput(label: String, value: String, onChange: (String) -> Unit, placeholder: String = "", type: KeyboardType = KeyboardType.Text, lines: Int = 1) {
    Field(label) { Input(value, onChange, placeholder, keyboard = KeyboardOptions(keyboardType = type), lines = lines) }
}

/** Diálogo de confirmación pendiente del ViewModel. */
@Composable
fun ConfirmHost(nvm: NexoraViewModel) {
    val c = nvm.confirm ?: return
    AlertDialog(
        onDismissRequest = { nvm.confirm = null },
        title = { Text(c.title) },
        text = { Column(verticalArrangement = Arrangement.spacedBy(6.dp)) { c.lines.forEach { Text(it, fontSize = 14.sp) } } },
        confirmButton = { TextButton({ nvm.confirm = null; c.onYes() }) { Text(c.yes, color = if (c.danger) C.red else C.primary, fontWeight = FontWeight.Bold) } },
        dismissButton = { TextButton({ nvm.confirm = null }) { Text("Cancelar") } },
    )
}

/** Aviso breve abajo de la pantalla; desaparece solo. */
@Composable
fun ToastHost(nvm: NexoraViewModel, modifier: Modifier) {
    val msg = nvm.toast ?: return
    LaunchedEffect(msg) { delay(3500); if (nvm.toast == msg) nvm.toast = null }
    Box(modifier.padding(16.dp).fillMaxWidth().background(Color(0xFF1F2937), RoundedCornerShape(12.dp))
        .clickable { nvm.toast = null }.padding(horizontal = 16.dp, vertical = 12.dp)) {
        Text(msg, color = Color.White, fontSize = 14.sp, lineHeight = 19.sp)
    }
}

/** Selector de fecha (Material 3). Devuelve medianoche local del día elegido. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DateDialog(initial: Long?, onDismiss: () -> Unit, onPick: (Long?) -> Unit) {
    val utc = initial?.let { val off = TimeZone.getDefault().getOffset(it); it + off }
    val state = rememberDatePickerState(initialSelectedDateMillis = utc)
    DatePickerDialog(
        onDismissRequest = onDismiss,
        confirmButton = {
            TextButton({
                onPick(state.selectedDateMillis?.let { u -> u - TimeZone.getDefault().getOffset(u) })
            }) { Text("Aceptar") }
        },
        dismissButton = { TextButton(onDismiss) { Text("Cancelar") } },
    ) { DatePicker(state) }
}

/** Lista con buscador dentro de un diálogo (países, monedas). */
@Composable
fun <T> SearchPicker(title: String, search: (String) -> List<T>, label: (T) -> String, detail: (T) -> String, selected: (T) -> Boolean,
                     onDismiss: () -> Unit, onPick: (T) -> Unit) {
    var q by remember { mutableStateOf("") }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            Column {
                SearchBox(q, { q = it }, "Buscar")
                Column(Modifier.padding(top = 8.dp).heightIn(max = 360.dp).verticalScroll(rememberScrollState())) {
                    val list = search(q)
                    if (list.isEmpty()) Hint("Sin resultados.")
                    list.forEach { x ->
                        Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(8.dp)).background(if (selected(x)) C.primarySoft else Color.Transparent)
                            .clickable { onPick(x) }.padding(horizontal = 8.dp, vertical = 10.dp)) {
                            Column {
                                Text(label(x), color = C.text, fontWeight = if (selected(x)) FontWeight.Bold else FontWeight.Normal)
                                Text(detail(x), color = C.muted, fontSize = 12.sp)
                            }
                        }
                    }
                }
            }
        },
        confirmButton = { TextButton(onDismiss) { Text("Cerrar") } },
    )
}
