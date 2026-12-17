// Sección "Negocio": país, moneda y datos que aparecen en el presupuesto.

package cl.calculadora3d.app

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import java.io.ByteArrayOutputStream

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun BusinessScreen(vm: CalculatorViewModel, nvm: NexoraViewModel) {
    val context = LocalContext.current
    val s = vm.s
    val cur = s.cur
    var previousCurrency by remember { mutableStateOf<String?>(null) }
    var pickCountry by remember { mutableStateOf(false) }
    var pickCurrency by remember { mutableStateOf(false) }
    val country = countryOf(nvm.data.businessCountry)

    val pickLogo = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        uri ?: return@rememberLauncherForActivityResult
        val bytes = context.contentResolver.openInputStream(uri)?.use { it.readBytes() } ?: return@rememberLauncherForActivityResult
        val bmp = BitmapFactory.decodeByteArray(bytes, 0, bytes.size) ?: return@rememberLauncherForActivityResult
        val scale = minOf(1f, 512f / maxOf(bmp.width, bmp.height))
        val small = Bitmap.createScaledBitmap(bmp, (bmp.width * scale).toInt().coerceAtLeast(1), (bmp.height * scale).toInt().coerceAtLeast(1), true)
        val out = ByteArrayOutputStream()
        small.compress(Bitmap.CompressFormat.PNG, 100, out)
        vm.update { it.copy(logo = out.toByteArray()) }
    }

    SubScreen("Negocio y configuración", "Estos datos aparecen en los presupuestos que emites. Quedan guardados en este teléfono.", nvm::pop) {
        CardBox {
            Text("País y moneda", fontSize = 16.sp, fontWeight = FontWeight.Bold, color = C.text)
            Hint("El país define la identificación tributaria; la moneda, en qué se cotiza. Puedes cotizar en USD sin cambiar de país.")
            ListRow("País del negocio: ${country.name}", "Identificación: ${country.taxIdLabel}") { pickCountry = true }
            Box(Modifier.padding(top = 8.dp)) {
                ListRow("Moneda de cotización: ${cur.code}", "${currencyName(cur.code)} · ${money(12345.5, cur)}") { pickCurrency = true }
            }
            Hint("Los presupuestos ya emitidos conservan su moneda original. No hay conversión automática de divisas.")
            previousCurrency?.let { prev ->
                Text(
                    "Cambiaste de $prev a ${cur.code}. Tus costos no se convierten solos: revisa el \$/g de cada material, la depreciación, la luz, el desgaste de boquilla y el precio mínimo.",
                    color = C.amber, fontSize = 12.sp, lineHeight = 17.sp, modifier = Modifier.padding(top = 8.dp),
                )
            }
        }

        CardBox {
            Text("Datos del negocio", fontSize = 16.sp, fontWeight = FontWeight.Bold, color = C.text)
            Field("Nombre del negocio") { Input(s.businessName, { t -> vm.update { it.copy(businessName = t) } }, "Ej. Taller 3D Ñuñoa") }
            Field("${country.taxIdLabel} — opcional") { Input(s.taxId, { t -> vm.update { it.copy(taxId = t) } }, "Número de ${country.taxIdLabel}") }
            Field("Teléfono / WhatsApp — opcional") {
                Input(s.phone, { t -> vm.update { it.copy(phone = t) } }, "Ej. +56 9 1234 5678", keyboard = KeyboardOptions(keyboardType = KeyboardType.Phone))
            }
            Field("Correo — opcional") {
                Input(s.email, { t -> vm.update { it.copy(email = t) } }, "Ej. ventas@taller3d.com", keyboard = KeyboardOptions(keyboardType = KeyboardType.Email))
            }
            Field("Dirección o ciudad — opcional") { Input(s.address, { t -> vm.update { it.copy(address = t) } }, "Ej. Lima, Perú") }

            Text("Logo — aparece en el PDF", fontSize = 13.sp, color = C.label, modifier = Modifier.padding(top = 10.dp, bottom = 6.dp))
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                val logo = s.logo
                val bmp = remember(logo) { logo?.let { BitmapFactory.decodeByteArray(it, 0, it.size) } }
                if (bmp != null) {
                    Image(bmp.asImageBitmap(), null, contentScale = ContentScale.Fit,
                        modifier = Modifier.size(64.dp).clip(RoundedCornerShape(8.dp)).border(1.dp, C.border, RoundedCornerShape(8.dp)))
                }
                OutlineBtn(if (logo == null) "+ Subir logo" else "Cambiar logo") {
                    pickLogo.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
                }
                if (logo != null) Text("Quitar", color = C.muted, modifier = Modifier.clickable { vm.update { it.copy(logo = null) } })
            }
        }

        CardBox {
            Text("Condiciones del presupuesto", fontSize = 16.sp, fontWeight = FontWeight.Bold, color = C.text)
            Row {
                NumField("Validez (días)", if (s.validityDays > 0) s.validityDays.toString() else "", { t ->
                    val v = parseNum(t)
                    vm.update { it.copy(validityDays = if (v.isFinite()) v.toInt().coerceIn(0, 365) else 0) }
                }, unit = "días", placeholder = "Sin plazo", integer = true)
            }
            Hint("Vacío o 0 = el presupuesto no indica fecha de vencimiento.")
            Field("Notas o condiciones — opcional") {
                Input(s.notes, { t -> vm.update { it.copy(notes = t) } },
                    "Ej. 50 % de anticipo. Entrega en 3 días hábiles. Despacho no incluido.", lines = 4)
            }
        }
    }
    if (pickCountry) SearchPicker("País del negocio", ::searchCountries, { it.name }, { "${it.taxIdLabel} · moneda habitual ${it.currency}" },
        { it.code == country.code }, { pickCountry = false }) { c -> pickCountry = false; nvm.setCountry(c.code) }
    if (pickCurrency) SearchPicker("Moneda de cotización", ::searchCurrencies, { "${it.code} · ${currencyName(it.code)}" },
        { (countriesUsing(it.code).ifEmpty { listOf(it.country) }).joinToString(", ") + " · " + money(1234.5, it) }, { it.code == s.currency },
        { pickCurrency = false }) { c ->
        pickCurrency = false
        if (c.code != s.currency) { previousCurrency = s.currency; vm.update { it.copy(currency = c.code) } }
    }
}
