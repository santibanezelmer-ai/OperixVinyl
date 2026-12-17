// Respaldo y restauración locales: el archivo se guarda donde el usuario elija (Descargas, una memoria, otra app de
// archivos) con el selector de Android. Antes de restaurar se valida y se guarda una copia del estado actual.

package cl.calculadora3d.app

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

@Composable
fun BackupScreen(vm: CalculatorViewModel, pvm: PlotterViewModel, nvm: NexoraViewModel) {
    val ctx = LocalContext.current
    var pending by remember { mutableStateOf<BackupCheck?>(null) }

    val export = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/json")) { uri ->
        uri ?: return@rememberLauncherForActivityResult
        runCatching {
            ctx.contentResolver.openOutputStream(uri, "wt")!!.use { it.write(nvm.store.backupText(nvm.data, nvm.now()).toByteArray()) }
        }.onSuccess { nvm.toast = "Respaldo guardado" }.onFailure { nvm.toast = "No se pudo guardar: ${it.message}" }
    }
    val import = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        uri ?: return@rememberLauncherForActivityResult
        val text = runCatching { ctx.contentResolver.openInputStream(uri)!!.use { it.readBytes().toString(Charsets.UTF_8) } }.getOrNull()
        pending = if (text == null) BackupCheck(null, listOf("No se pudo leer el archivo."), emptyList()) else checkBackup(text)
    }

    fun restore(c: BackupContent) {
        val safety = nvm.store.safetyBackup(nvm.data, nvm.now())
        nvm.store.writeLegacy(c.legacy)
        nvm.replaceAll(c.data)
        nvm.clearStack()
        vm.reloadSettings()
        pvm.reload()
        nvm.toast = "Datos restaurados. Copia del estado anterior: ${safety.name}"
    }

    SubScreen("Respaldo y restauración", "Tus datos viven solo en este teléfono. Exporta un respaldo para recuperarlos si cambias de equipo.", nvm::pop) {
        SectionCard("Exportar respaldo", "Incluye clientes, presupuestos, inventario, órdenes, costos, catálogos y datos del negocio.") {
            PrimaryBtn("Exportar respaldo", Modifier.padding(top = 10.dp).fillMaxWidth()) {
                export.launch("nexora-respaldo-${NexoraStore.day(nvm.now())}.json")
            }
            Hint("Elige dónde guardarlo (Descargas, memoria USB o la app de archivos que uses). Lleva una suma de verificación para detectar daños.")
        }
        SectionCard("Restaurar respaldo", "Reemplaza los datos actuales por los del archivo, después de validarlo.") {
            OutlineBtn("Elegir archivo de respaldo", Modifier.padding(top = 10.dp).fillMaxWidth()) { import.launch(arrayOf("application/json", "*/*")) }
            Hint("Antes de restaurar se guarda automáticamente una copia del estado actual.")
        }
        SectionCard("Respaldos automáticos", "Uno por día (se guardan los últimos 10) dentro de la app: ${nvm.store.backupsDir.path}") {
            val files = nvm.store.backups()
            if (files.isEmpty()) Hint("Todavía no hay respaldos automáticos.")
            files.forEach { f ->
                ListRow(f.name, "${fmtDayTime(f.lastModified())} · ${f.length() / 1024 + 1} KB") { pending = checkBackup(f.readText()) }
            }
        }
        SectionCard("Exportar presupuestos") {
            OutlineBtn("Exportar CSV para planillas", Modifier.padding(top = 10.dp).fillMaxWidth()) { exportQuotesCsv(ctx, nvm.data, nvm.now()) }
        }
    }

    pending?.let { chk ->
        val c = chk.content
        AlertDialog(
            onDismissRequest = { pending = null },
            title = { Text(if (chk.ok) "¿Restaurar este respaldo?" else "No se puede restaurar") },
            text = {
                Column {
                    chk.errors.forEach { Text("✕ $it", color = C.red, fontSize = 14.sp) }
                    if (c != null) {
                        Text("Creado: ${fmtDayTime(c.createdAt)}", fontWeight = FontWeight.SemiBold)
                        Text("${c.data.clients.size} clientes · ${c.data.quotes.size} presupuestos · ${c.data.orders.size} órdenes · ${c.data.stock.size} materiales")
                        Text("Costos 3D: ${if (c.legacy.settings3d != null) "incluidos" else "no incluidos"} · catálogo plotter: ${if (c.legacy.plotter != null) "incluido" else "no incluido"}")
                    }
                    chk.warnings.forEach { Text("⚠ $it", color = C.amber, fontSize = 13.sp) }
                    if (chk.ok) Text("Los datos actuales se reemplazan (queda una copia de seguridad).", color = C.muted, fontSize = 13.sp, modifier = Modifier.padding(top = 8.dp))
                }
            },
            confirmButton = {
                if (chk.ok) TextButton({ pending = null; restore(c!!) }) { Text("Restaurar", color = C.red, fontWeight = FontWeight.Bold) }
                else TextButton({ pending = null }) { Text("Entendido") }
            },
            dismissButton = { if (chk.ok) TextButton({ pending = null }) { Text("Cancelar") } },
        )
    }
}
