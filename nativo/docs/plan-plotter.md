# Plan técnico — Cotizador multiproceso (Impresión 3D + Plotter de corte)

Estado: **Etapa 1 (auditoría y diseño). Sin cambios de código todavía; pendiente de autorización.**
Alcance: solo Android (`nativo/android`). iOS no se modifica en esta etapa.

---

## 1. Arquitectura actual (Android)

| Pieza | Archivo | Qué hace |
|---|---|---|
| Motor 3D | `Calc.kt` | `Settings`, `Piece`, `CalcResult`, `calculate()`, `money()`, monedas. Funciones puras, sin Android. |
| Estado | `Models.kt` | `CalculatorViewModel`: datos de la pieza (no se guardan), `Settings` (se guardan), sección activa (`SavedStateHandle`), importación. |
| Persistencia | `Models.kt` | Un JSON en `SharedPreferences("calc3d")`, clave `calc3d.settings.v1`. Mezcla costos 3D y datos del negocio. |
| Presupuesto | `Share.kt` | `Quote(piece, unitPrice, total, client, business)`, `quoteText()`, PDF A4 (`makeQuotePdf`), copiar, WhatsApp. Hoy asume una pieza 3D. |
| UI | `MainActivity.kt` (raíz, barra inferior, componentes), `CalculateScreen.kt`, `QuotesScreen.kt`, `CostsScreen.kt`, `Business.kt` |
| Pruebas | `ImportersTest.kt` (9 pruebas, solo importadores). **No hay pruebas del motor 3D.** |

Motor 3D (no se toca):
`tarifa máquina = depreciación + luz + boquilla` → `máquina = horas × tarifa` → `material = gramos × $/g` →
`costo unidad = máquina + material` → `costo total = × cantidad` →
minorista: `precio = costo × multiplicador`, con precio mínimo; mayorista (≥ 11 u.): rango `costo × (1 + %bajo)` a `costo × (1 + %alto)`.

## 2. Fórmulas verificadas en el Excel "Cotizador de Vinil (2).xlsx"

Leídas celda por celda desde el archivo (8 hojas). Solo se listan las que existen en el Excel.

### Bloque "Corte de Vinil" (hojas *Cotizador de Vinil*, *Hoja2*, *VINIL TEXIL*, *Cartulina*, *Hoja4*)

| Paso | Celda (hoja 1) | Fórmula |
|---|---|---|
| Superficie del rollo | `C15` | `= ancho × largo` (ej. `30*30`, `50*100`, `51*2500`, `30*1100`) |
| Costo por cm² | `C16` | `= Precio / Superficie` (`C14/C15`) |
| Costo del material usado | `C21` | `= (Ancho diseño × Alto diseño) × Costo cm²` |
| Material + corte | `C22` | `= C21 × 3` (vinil) · `× 2` (PVC y cartulina) — **factor fijo escrito en la fórmula** |
| Gastos fijos | `H18` | `= SUM(M. Obra, Luz, Plancha) + SUM(Otro ×3)` — montos fijos **por trabajo** (50 + 20 + 0) |
| G. Fijos + Vinil | `C25` | `= C22 + H18` |
| Ganancia | `C26` | `= C25 × 0,5` (50 % fijo en la fórmula) |
| Subtotal | `C27` | `= C25 + C26` |
| Camisa | `C28` | monto ingresado (la prenda), **se suma sin margen** |
| TOTAL | `C29` | `= C27 + C28` |

Casos del Excel que servirán de prueba de regresión del motor plotter:

| Caso | Rollo | Diseño | Factor | Resultado Excel |
|---|---|---|---|---|
| Vinil 1 | $192, 30×30 | 30×10 | ×3 | material 64 → 192 → +70 = 262 → ganancia 131 → **393** |
| Vinil 2 | $4.200, 50×100 | 30×30 | ×3 | 756 → 2.268 → 2.338 → 1.169 → **3.507** |
| Vinil textil | $90.000, 51×2500 | 20×20 | ×3 | 282,35 → 847,06 → 917,06 → **1.375,59** |
| Cartulina | $300, 21×27 | 1,5×4 | ×2 | 3,17 → 6,35 → 76,35 → **114,52** |

Otras relaciones encontradas:
- **Precio de rollo en dólares** (*VINIL TEXIL*, *Hoja2*): `Precio = USD × tasa` (ej. `225 × 400`).
- **Varios colores en un trabajo** (*Hoja4* `C29`): `(a1×h1 + a2×h2 + … + a5×h5) × Costo cm²`, con un color por fila y un solo costo/cm².
- **PEDIDOS**: lista de precios por tamaño (5 cm = 25, 10 cm = 50, 12 cm = 60) × unidades; es un registro de pedidos, no un cotizador.
- **compas bolsos**: inventario (`Profit = Venta − (Compra + Personalización)`); fuera del alcance.

Problemas del Excel (no se copian):
1. *Hoja2* `C40`: `G. Fijos + Pvc = C14 + H29` usa el **precio del vinil** (`C14`) en vez de `Pvc + Corte` (`C33`). Parece un error de referencia.
2. Factor ×3 / ×2 y ganancia 50 % están **escritos dentro de las fórmulas**, no como parámetros.
3. No existe cantidad de piezas, desperdicio, cálculo por rollo, máquina ni tiempo. **Esas partes del plan son diseño nuevo, no vienen del Excel.**
4. La nota "Luz 600 x mes" (*Cartulina*) no se usa en ninguna fórmula; la luz se cobra fija por trabajo.

## 3. Arquitectura propuesta

Principio: **dos motores puros e independientes**; solo comparten moneda, datos del negocio y el sistema de presupuestos.

```
Calc.kt            (sin cambios)        motor 3D
PlotterCalc.kt     (nuevo, puro Kotlin) modelos + motor plotter + disposición en rollo
PlotterStore.kt    (nuevo)              guardado JSON del plotter (clave propia)
PlotterViewModel.kt(nuevo)              trabajo en curso + catálogos + ajustes plotter
Quote.kt / Share.kt                     presupuesto con tipo de trabajo (3D | Plotter)
CalculateScreen.kt → Cotizar            selector Impresión 3D | Plotter de corte
PlotterScreen.kt   (nuevo)              formulario y resultado del plotter
PlotterCatalogs.kt (nuevo)              crear / editar / eliminar materiales y máquinas
CostsScreen.kt                          categorías separadas por proceso
```

### Modelos del plotter (`PlotterCalc.kt`)
- `PlotterMaterial`: id, nombre, categoría (vinil, vinil textil, PVC, cartulina, otro), marca, color, ancho cm, largo cm, precio, proveedor, fecha de compra (opcional), observaciones, **factor de corte** (por defecto ×3; ×2 en PVC/cartulina, igual que el Excel).
  Calculados: superficie = ancho × largo; $/cm² = precio / superficie; $/m lineal = precio / largo × 100.
- `Plotter`: id, nombre, ancho máximo de material, ancho útil de corte, largo máximo (opcional), margen lateral, costo por hora (opcional), observaciones.
- `PlotterSettings`: gastos de operación por trabajo (luz, plancha, otros), mano de obra por trabajo (y tarifa por hora opcional), margen de ganancia % (50), separación entre diseños y margen del rollo por defecto, precio mínimo (0 = sin mínimo).
- `PlotterJob`: nombre, descripción, máquina, material, color, ancho y alto del diseño, cantidad, desperdicio %, mano de obra, materiales adicionales (lista nombre + monto), tiempo estimado, observaciones, método (superficie | rollo).

### Motor (`plotterCalculate`) — los 8 conceptos, separados
1. **Material consumido**
   - *Superficie*: `ancho × alto × cantidad × $/cm²` (teórico, igual que el Excel).
   - *Rollo*: ancho útil = min(ancho rollo, ancho de corte de la máquina) − 2 × margen;
     piezas por fila = ⌊(ancho útil + sep) / (ancho diseño + sep)⌋ (se prueba también el diseño girado y se elige el que consume menos);
     filas = ⌈cantidad / piezas por fila⌉; largo consumido = filas × alto + (filas − 1) × sep + 2 × margen;
     costo = largo consumido × $/cm lineal (se paga el ancho completo del rollo).
     Se muestra aparte: superficie teórica, superficie consumida y aprovechamiento %.
2. **Desperdicio**: `material × desperdicio %` (fallas, pruebas, depilado). En método rollo cubre solo fallas, porque el sobrante del rollo ya está en el punto 1.
3. **Cargo de corte**: `(material + desperdicio) × (factor − 1)` — es el "×3" del Excel, mostrado como línea propia en vez de esconderlo en el costo.
4. **Materiales adicionales**: suma, **sin margen** (como la "Camisa" del Excel).
5. **Mano de obra**: monto por trabajo (+ tarifa/h × tiempo si se configura).
6. **Gastos de operación**: luz + plancha + otros por trabajo (+ costo/h de la máquina × tiempo si se configura).
7. **Costo total** = 1 + 2 + 4 + 5 + 6 (costo real, sin el cargo de corte).
8. **Ganancia** = (1 + 2 + 3 + 5 + 6) × margen %. **Precio de venta** = 1 + 2 + 3 + 5 + 6 + ganancia + 4, con precio mínimo opcional.

Con factor 3, margen 50 %, sin desperdicio ni adicionales, esto reproduce exactamente los casos del Excel (393 · 3.507 · 1.375,59 · 114,52).

### Persistencia
- Nueva clave `calc3d.plotter.v1` (catálogos + ajustes del plotter). La clave `calc3d.settings.v1` del 3D **no cambia de formato**; moneda y datos del negocio siguen allí y los usan ambos procesos.

### Navegación
- Barra inferior: **Cotizar** · Presupuestos · Costos · Negocio.
- Cotizar: selector Impresión 3D | Plotter de corte (se recuerda la elección). Cada uno con su formulario y su motor.
- Presupuestos: muestra el presupuesto del proceso elegido, con su tipo de trabajo visible.
- Costos: selector 3D | Plotter arriba. 3D: Materiales 3D, Impresoras 3D, luz/boquilla, márgenes 3D (lo actual). Plotter: Materiales de plotter, Plotters de corte, Gastos generales, Mano de obra, Márgenes y multiplicadores.

### Presupuesto
- `Quote` pasa a tener un tipo de trabajo y una lista de líneas de detalle. El 3D genera **exactamente el mismo texto y PDF** que hoy (se comprueba con una prueba que compara el texto antes y después).
- Plotter: producto, dimensiones (cm), cantidad, material y color, precio unitario y total. Nunca costos, cargo de corte, desperdicio ni margen.

## 4. Plan de trabajo (después de la autorización)

1. **Congelar el 3D**: pruebas que guardan los resultados actuales de `calculate()` (minorista, mínimo, mayorista, mezcla, varias monedas) y el texto del presupuesto, ejecutadas **antes** de tocar nada.
2. Motor plotter + pruebas (casos del Excel, método rollo, giro, márgenes, cantidad, desperdicio, adicionales, mínimo).
3. Persistencia y `PlotterViewModel`.
4. Cotizar con selector y formulario de plotter.
5. Costos por categorías y catálogos (crear / editar / eliminar).
6. Presupuesto por tipo de trabajo (texto, PDF, WhatsApp).
7. Compilar, pruebas, emulador Pixel 7 API 34, comparar 3D antes/después, subir a `main`.

Sin cambios en Gradle, Kotlin, AGP ni dependencias. Sin APK de distribución. iOS sin cambios.

## 5. Decisiones pendientes

1. **Factor ×3**: propuesta = "cargo de corte" configurable por material (por defecto ×3 vinil, ×2 PVC/cartulina), en una línea aparte del costo.
2. **Materiales adicionales sin margen** (como la Camisa del Excel), o con margen.
3. **Medidas de las Silhouette (Cameo 4, 5, 5 Plus)**: no aparecen en el Excel. Propuesta = verificarlas en las fichas oficiales del fabricante y dejarlas editables; si no se pueden verificar, se crean solo con el nombre y los campos vacíos.
4. **Precio en dólares × tasa** (usado en el Excel): no incluido por ahora; el precio del material se ingresa en la moneda configurada.
5. **Varios colores en un trabajo** (*Hoja4*): no incluido en esta etapa (un material y un color por cotización); se puede agregar después.
