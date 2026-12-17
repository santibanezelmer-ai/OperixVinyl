package cl.calculadora3d.app

import android.annotation.SuppressLint
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.webkit.JavascriptInterface
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.automirrored.filled.List
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.Menu
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material3.Icon
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.ui.graphics.vector.ImageVector

object C {
    val bg = Color(0xFFF3F4F6)
    val card = Color.White
    val text = Color(0xFF111827)
    val muted = Color(0xFF6B7280)
    val border = Color(0xFFE5E7EB)
    val primary = Color(0xFF1D4ED8)
    val primarySoft = Color(0xFFDBEAFE)
    val green = Color(0xFF16A34A)
    val red = Color(0xFFB91C1C)
    val amber = Color(0xFF92400E)
    val label = Color(0xFF374151)
    val placeholder = Color(0xFF9CA3AF)
}

class MainActivity : ComponentActivity() {
    private val vm: CalculatorViewModel by viewModels()
    private val pvm: PlotterViewModel by viewModels()
    private val nvm: NexoraViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        if (savedInstanceState == null) handleIntent(intent)
        setContent {
            MaterialTheme(colorScheme = lightColorScheme(primary = C.primary, background = C.bg, surface = C.card)) {
                AppRoot(vm, pvm, nvm)
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        handleIntent(intent)
    }

    /** "Compartir → Calculadora 3D" (enlaces o archivos) y "Abrir con" para .3mf / .gcode. */
    private fun handleIntent(intent: Intent?) {
        intent ?: return
        if (intent.action == Intent.ACTION_SEND || intent.action == Intent.ACTION_VIEW) {
            nvm.clearStack()
            vm.open(Tab.CALC)
            vm.choose(Process.PRINT3D) // los archivos .3mf / .gcode son de impresión 3D
        }
        when (intent.action) {
            Intent.ACTION_SEND -> {
                val stream = if (Build.VERSION.SDK_INT >= 33) intent.getParcelableExtra(Intent.EXTRA_STREAM, Uri::class.java)
                else @Suppress("DEPRECATION") intent.getParcelableExtra(Intent.EXTRA_STREAM)
                val text = intent.getStringExtra(Intent.EXTRA_TEXT)
                when {
                    text != null && makerWorldModelUrl(text) != null -> vm.handleSharedText(text)
                    stream != null -> vm.importFile(stream)
                    text != null -> vm.handleSharedText(text)
                }
            }
            Intent.ACTION_VIEW -> intent.data?.let { vm.importFile(it) }
        }
    }
}

// ---------- Raíz: barra inferior y secciones ----------

private fun Tab.icon(): ImageVector = when (this) {
    Tab.HOME -> Icons.Filled.Home
    Tab.CALC -> Icons.Filled.Edit
    Tab.QUOTES -> Icons.AutoMirrored.Filled.Send
    Tab.INVENTORY -> Icons.AutoMirrored.Filled.List
    Tab.MORE -> Icons.Filled.Menu
}

@Composable
fun AppRoot(vm: CalculatorViewModel, pvm: PlotterViewModel, nvm: NexoraViewModel) {
    val focus = LocalFocusManager.current
    val screens = rememberSaveableStateHolder() // conserva el scroll de cada sección
    fun go(t: Tab) {
        focus.clearFocus()
        nvm.clearStack()
        vm.open(t)
    }
    fun openQuote(id: String) { go(Tab.QUOTES); nvm.push(Route.QuoteView(id)) }
    fun quote(p: Process) { vm.choose(p); go(Tab.CALC) }

    // Vive aquí (siempre activo) para no reiniciar el precio final al cambiar de sección
    val r = vm.result
    val wholesaleLow = if (r?.wholesale == true) r.low else null
    LaunchedEffect(wholesaleLow) { vm.syncWholesale(wholesaleLow) }

    // Atrás: cierra editores y pantallas abiertas (cada una lo maneja); desde otra sección vuelve a Inicio
    val editing = pvm.materialDraft != null || pvm.machineDraft != null
    BackHandler(enabled = nvm.stack.isEmpty() && !editing && vm.tab != Tab.HOME) { go(Tab.HOME) }
    val cur = vm.s.cur

    Scaffold(
        containerColor = C.bg,
        bottomBar = { BottomBar(vm.tab, ::go) },
    ) { pad ->
        Box(Modifier.fillMaxSize().padding(pad).consumeWindowInsets(pad).imePadding()) {
            screens.SaveableStateProvider(vm.tab.name) {
                when (vm.tab) {
                    Tab.HOME -> HomeScreen(vm, nvm, ::quote, ::go)
                    Tab.CALC -> CalculateScreen(vm, pvm, nvm, ::openQuote)
                    Tab.QUOTES -> QuotesScreen(vm, nvm)
                    Tab.INVENTORY -> InventoryScreen(nvm, pvm, cur)
                    Tab.MORE -> MoreScreen(nvm)
                }
            }
            // Pantallas abiertas encima de la sección (detalle, formularios, menú Más)
            nvm.stack.lastOrNull()?.let { route ->
                Box(Modifier.fillMaxSize().background(C.bg)) {
                    screens.SaveableStateProvider("route-${nvm.stack.size}-$route") {
                        when (route) {
                            Route.Clients -> ClientsList(nvm)
                            is Route.ClientView -> ClientView(route.id, nvm)
                            is Route.ClientEdit -> ClientEditor(route.id, route.forQuote, nvm)
                            is Route.ClientPick -> ClientPicker(route.quoteId, nvm)
                            Route.Orders -> OrdersList(nvm)
                            is Route.OrderView -> OrderView(route.id, nvm)
                            Route.Reports -> ReportsScreen(vm, nvm)
                            Route.Costs -> BackFrame(nvm::pop) { CostsScreen(vm, pvm) }
                            Route.Business -> BusinessScreen(vm, nvm)
                            Route.Backup -> BackupScreen(vm, pvm, nvm)
                            is Route.QuoteView -> QuoteDetail(route.id, vm, nvm) { go(Tab.CALC) }
                            is Route.StockView -> StockView(route.id, nvm, cur)
                            is Route.StockEdit -> StockEditor(route.id, route.kind, nvm, pvm, cur)
                        }
                    }
                }
            }
            // Editores de catálogo del plotter (se abren desde Cotizar o Costos)
            if (editing) {
                Box(Modifier.fillMaxSize().background(C.bg)) {
                    pvm.materialDraft?.let { MaterialEditor(pvm, it, cur) }
                    pvm.machineDraft?.let { MachineEditor(pvm, it, cur) }
                }
            }
            // La lectura de MakerWorld sigue aunque el usuario cambie de sección
            vm.loadingUrl?.let { url ->
                MakerWorldWebView(url, vm::onMakerWorldMessage) { vm.fail(ImportException("No se pudo abrir MakerWorld.")) }
            }
            ToastHost(nvm, Modifier.align(Alignment.BottomCenter))
        }
    }
    ConfirmHost(nvm)
}

/** Barra "‹ Volver" sobre una pantalla que ya trae su propio scroll (Costos). */
@Composable
private fun BackFrame(onBack: () -> Unit, content: @Composable () -> Unit) {
    BackHandler(onBack = onBack)
    Column(Modifier.fillMaxSize()) {
        Row(Modifier.fillMaxWidth().background(C.card).padding(horizontal = 8.dp, vertical = 4.dp)) {
            Text("‹ Volver", color = C.primary, fontSize = 15.sp, fontWeight = FontWeight.SemiBold,
                modifier = Modifier.clip(RoundedCornerShape(8.dp)).clickable(onClick = onBack).padding(horizontal = 8.dp, vertical = 10.dp))
        }
        Box(Modifier.fillMaxWidth().height(1.dp).background(C.border))
        Box(Modifier.weight(1f)) { content() }
    }
}

@Composable
private fun BottomBar(current: Tab, onSelect: (Tab) -> Unit) {
    Column {
        Box(Modifier.fillMaxWidth().height(1.dp).background(C.border))
        NavigationBar(containerColor = C.card, tonalElevation = 0.dp) {
            Tab.entries.forEach { t ->
                NavigationBarItem(
                    selected = t == current,
                    onClick = { if (t != current) onSelect(t) },
                    icon = { Icon(t.icon(), contentDescription = null) },
                    label = { Text(t.label, fontSize = 11.sp, maxLines = 1, softWrap = false, overflow = TextOverflow.Visible, letterSpacing = (-0.2).sp, fontWeight = if (t == current) FontWeight.SemiBold else FontWeight.Normal) },
                    colors = NavigationBarItemDefaults.colors(
                        selectedIconColor = C.primary, selectedTextColor = C.primary, indicatorColor = C.primarySoft,
                        unselectedIconColor = C.muted, unselectedTextColor = C.muted,
                    ),
                )
            }
        }
    }
}

/** Puente que recibe los perfiles desde el JavaScript de la página. */
class MakerWorldBridge(private val onMessage: (String) -> Unit) {
    private val main = Handler(Looper.getMainLooper())
    private var done = false

    @JavascriptInterface
    fun postMessage(data: String) {
        main.post { if (!done) { done = true; onMessage(data) } }
    }
}

/** WebView invisible: carga la página de MakerWorld como un navegador y extrae los perfiles. */
@SuppressLint("SetJavaScriptEnabled")
@Composable
private fun MakerWorldWebView(url: String, onMessage: (String) -> Unit, onError: () -> Unit) {
    AndroidView(
        modifier = Modifier.size(1.dp).alpha(0f),
        factory = { ctx ->
            WebView(ctx).apply {
                settings.javaScriptEnabled = true
                settings.domStorageEnabled = true
                addJavascriptInterface(MakerWorldBridge(onMessage), "Calc3D")
                webViewClient = object : WebViewClient() {
                    override fun onPageFinished(view: WebView, url: String?) {
                        view.evaluateJavascript(MAKERWORLD_INJECT, null)
                    }

                    override fun onReceivedError(view: WebView, request: WebResourceRequest, error: WebResourceError) {
                        if (request.isForMainFrame) onError()
                    }
                }
                loadUrl(url)
            }
        },
        onRelease = { it.stopLoading(); it.destroy() },
    )
}

// ---------- Componentes ----------

/** Selector de proceso: Impresión 3D | Plotter de corte. */
@Composable
internal fun ProcessSelector(current: Process, onSelect: (Process) -> Unit) {
    Row(Modifier.fillMaxWidth().background(C.border, RoundedCornerShape(12.dp)).padding(3.dp)) {
        Process.entries.forEach { p ->
            val on = p == current
            Box(
                Modifier.weight(1f).clip(RoundedCornerShape(10.dp))
                    .background(if (on) C.card else Color.Transparent)
                    .clickable { if (!on) onSelect(p) }.padding(vertical = 10.dp),
                contentAlignment = Alignment.Center,
            ) { Text(p.label, color = if (on) C.primary else C.muted, fontWeight = FontWeight.SemiBold, fontSize = 14.sp) }
        }
    }
}

/** Contenido de una sección: título, bajada y tarjetas con scroll propio. */
@Composable
internal fun ScreenColumn(title: String, subtitle: String, content: @Composable ColumnScope.() -> Unit) {
    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp, vertical = 20.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Text(title, color = C.text, fontSize = 26.sp, fontWeight = FontWeight.ExtraBold, lineHeight = 31.sp)
        Text(subtitle, color = C.muted, fontSize = 14.sp, lineHeight = 20.sp, modifier = Modifier.padding(bottom = 4.dp))
        content()
        Spacer(Modifier.height(8.dp))
    }
}

/** Tarjeta con título (y bajada opcional). */
@Composable
internal fun SectionCard(title: String, subtitle: String? = null, content: @Composable () -> Unit) {
    CardBox {
        Text(title, fontSize = 16.sp, fontWeight = FontWeight.Bold, color = C.text)
        if (subtitle != null) Text(subtitle, fontSize = 12.sp, color = C.muted, lineHeight = 17.sp, modifier = Modifier.padding(top = 2.dp))
        content()
    }
}

@Composable
internal fun LinkText(text: String, modifier: Modifier = Modifier, onClick: () -> Unit) {
    Text(text, color = C.primary, fontSize = 13.sp, fontWeight = FontWeight.SemiBold,
        modifier = modifier.clip(RoundedCornerShape(6.dp)).clickable(onClick = onClick).padding(vertical = 6.dp))
}

@Composable
internal fun CardBox(content: @Composable ColumnScope.() -> Unit) {
    Column(
        Modifier.fillMaxWidth().background(C.card, RoundedCornerShape(16.dp))
            .border(1.dp, C.border, RoundedCornerShape(16.dp)).padding(16.dp),
    ) { content() }
}

@Composable
internal fun Card(n: Int, title: String, content: @Composable () -> Unit) {
    CardBox {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp),
            modifier = Modifier.padding(bottom = 4.dp)) {
            Box(Modifier.size(24.dp).background(C.primary, CircleShape), contentAlignment = Alignment.Center) {
                Text("$n", color = Color.White, fontSize = 12.sp, fontWeight = FontWeight.Bold)
            }
            Text(title, fontSize = 16.sp, fontWeight = FontWeight.Bold, color = C.text)
        }
        content()
    }
}

@Composable
internal fun Field(label: String, content: @Composable () -> Unit) {
    Column(Modifier.padding(top = 10.dp)) {
        Text(label, fontSize = 13.sp, color = C.label, modifier = Modifier.padding(bottom = 6.dp))
        content()
    }
}

@Composable
internal fun Hint(text: String, center: Boolean = false) {
    Text(text, fontSize = 12.sp, color = C.muted, lineHeight = 17.sp, textAlign = if (center) TextAlign.Center else null,
        modifier = Modifier.padding(top = 8.dp))
}

@Composable
internal fun Input(
    value: String,
    onChange: (String) -> Unit,
    placeholder: String,
    modifier: Modifier = Modifier.fillMaxWidth(),
    fontSize: Int = 15,
    keyboard: KeyboardOptions = KeyboardOptions.Default,
    actions: KeyboardActions = KeyboardActions.Default,
    lines: Int = 1,
) {
    BasicTextField(
        value, onChange, singleLine = lines == 1, minLines = lines,
        textStyle = TextStyle(fontSize = fontSize.sp, color = C.text),
        cursorBrush = SolidColor(C.primary),
        keyboardOptions = keyboard, keyboardActions = actions,
        modifier = modifier,
        decorationBox = { inner ->
            Box(Modifier.heightIn(min = 44.dp).border(1.dp, C.border, RoundedCornerShape(10.dp))
                .padding(horizontal = 12.dp, vertical = if (lines > 1) 10.dp else 0.dp),
                contentAlignment = if (lines > 1) Alignment.TopStart else Alignment.CenterStart) {
                if (value.isEmpty()) Text(placeholder, color = C.placeholder, fontSize = fontSize.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                inner()
            }
        },
    )
}

/** Campo numérico ligado a un texto (datos de la pieza). */
@Composable
internal fun RowScope.NumField(
    label: String,
    value: String,
    onChange: (String) -> Unit,
    prefix: String? = null,
    unit: String? = null,
    placeholder: String = "",
    integer: Boolean = false,
) {
    Column(Modifier.weight(1f).padding(top = 10.dp)) {
        Text(label, fontSize = 13.sp, color = C.label, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(bottom = 6.dp))
        BasicTextField(
            value, onChange, singleLine = true,
            textStyle = TextStyle(fontSize = 15.sp, color = C.text),
            cursorBrush = SolidColor(C.primary),
            keyboardOptions = KeyboardOptions(keyboardType = if (integer) KeyboardType.Number else KeyboardType.Decimal),
            decorationBox = { inner ->
                Row(Modifier.height(44.dp).border(1.dp, C.border, RoundedCornerShape(10.dp)).padding(horizontal = 10.dp),
                    verticalAlignment = Alignment.CenterVertically) {
                    if (prefix != null) Text(prefix, color = C.muted, fontSize = 14.sp, modifier = Modifier.padding(end = 2.dp))
                    Box(Modifier.weight(1f)) {
                        if (value.isEmpty()) Text(placeholder, color = C.placeholder, fontSize = 15.sp)
                        inner()
                    }
                    if (unit != null) Text(unit, color = C.muted, fontSize = 14.sp, modifier = Modifier.padding(start = 2.dp))
                }
            },
        )
    }
}

/** Campo numérico ligado a un número guardado. Mantiene el texto mientras se escribe ("3," no se pierde). */
@Composable
internal fun RowScope.SettingField(label: String, value: Double, onChange: (Double) -> Unit, prefix: String? = null, unit: String? = null) {
    var text by remember { mutableStateOf(num(value)) }
    LaunchedEffect(value) {
        val current = parseNum(text)
        if ((if (current.isFinite()) current else 0.0) != value) text = num(value)
    }
    NumField(label, text, { t ->
        text = t
        val v = parseNum(t)
        onChange(if (v.isFinite()) v else 0.0)
    }, prefix = prefix, unit = unit)
}

@Composable
internal fun Line(label: String, detail: String?, value: String, bold: Boolean = false, green: Boolean = false) {
    Column {
        if (bold) Box(Modifier.padding(top = 4.dp).fillMaxWidth().height(1.dp).background(C.text))
        Row(Modifier.padding(vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(label, fontSize = 14.sp, color = C.text, fontWeight = if (bold) FontWeight.Bold else FontWeight.Normal)
                if (detail != null) Text(detail, fontSize = 12.sp, color = C.muted, modifier = Modifier.padding(top = 2.dp))
            }
            Text(value, fontSize = if (bold) 17.sp else 15.sp, fontWeight = if (bold) FontWeight.Bold else FontWeight.SemiBold,
                color = if (green) C.green else C.text)
        }
        if (!bold) Box(Modifier.fillMaxWidth().height(1.dp).background(C.border))
    }
}

@Composable
internal fun OutlineBtn(text: String, modifier: Modifier = Modifier, enabled: Boolean = true, height: Int = 46, onClick: () -> Unit) {
    OutlinedButton(
        onClick = onClick, enabled = enabled, modifier = modifier.height(height.dp),
        shape = RoundedCornerShape(10.dp), border = BorderStroke(1.dp, C.primary.copy(alpha = if (enabled) 1f else 0.45f)),
    ) { Text(text, color = C.primary.copy(alpha = if (enabled) 1f else 0.45f), fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis) }
}
