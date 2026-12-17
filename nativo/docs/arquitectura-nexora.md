# NEXORA — arquitectura de datos (etapa A)

## Situación previa (auditoría)

| Dato | Dónde vivía | Qué pasa ahora |
|---|---|---|
| Costos 3D, moneda y datos del negocio | SharedPreferences `calc3d` → `calc3d.settings.v1` | Se conserva igual (no se migra ni se borra). |
| Catálogo y ajustes del plotter | SharedPreferences `calc3d` → `calc3d.plotter.v1` | Se conserva igual; sigue siendo el catálogo de costos del motor de plotter. |
| Presupuestos, clientes, inventario, órdenes | No existían | Nuevo almacén local `files/nexora/datos.json`. |

Motores de cálculo: `Calc.kt` (3D) y `PlotterCalc.kt` (plotter) no cambian sus fórmulas. `Calc.kt` solo recibe la
moneda MXN en su lista de monedas, porque el motor 3D redondea según los decimales de la moneda activa.

## Decisión: almacén JSON local en lugar de Room

Room exige el plugin KSP y tres dependencias nuevas (cambio de Gradle). El volumen esperado (cientos o pocos miles
de registros) se lee y escribe en milisegundos como un documento. Se eligió:

- Un documento `datos.json` con versión de esquema (`schema`), identificadores UUID y referencias por id
  (presupuesto → cliente, orden → presupuesto y cliente, movimiento → material y orden).
- Escritura atómica: se escribe `datos.json.tmp`, se sincroniza al disco y se renombra; la versión anterior queda en
  `datos.json.bak` y se usa si la principal no se puede leer.
- Migraciones como funciones puras (`migrate`) probadas en la Mac.
- Campos `createdAt` / `updatedAt` en cada entidad para una futura sincronización.

## Entidades

- **Client**: persona o empresa, identificación tributaria, contacto, dirección, notas.
- **QuoteRecord**: número correlativo, cliente (id + nombre copiado), ítems, moneda, copia de los datos del negocio,
  observaciones, estado. Los importes y datos comerciales se copian al emitir: cambiar costos o el negocio después
  no altera el historial.
- **QuoteItem**: un producto calculado por el motor 3D o el de plotter, con su detalle, precio, costo interno
  estimado y los materiales que usará (`MaterialUse`).
- **StockItem**: material en inventario (filamento en gramos, plotter en centímetros de largo). Los rollos de plotter
  comparten id con el material del catálogo de costos.
- **StockMovement**: compra, consumo, ajuste, pérdida, devolución o reversa. El disponible es la suma de movimientos,
  así nada se descuenta dos veces y todo se puede revertir con un movimiento opuesto.
- **WorkOrder**: nace de un presupuesto aceptado; estados, fechas, avances, cobro (separado de entregado) y marca de
  materiales ya descontados.

## Respaldo

Archivo `nexora-respaldo-AAAA-MM-DD.json` con el documento, los ajustes antiguos (3D y plotter) y una suma SHA-256 del
contenido. Antes de restaurar se valida la suma, el esquema y las referencias, y se guarda un respaldo automático del
estado actual en `files/nexora/respaldos/`.

### Dónde quedan los datos

- Datos de gestión: `/data/data/cl.calculadora3d.app.dev/files/nexora/datos.json` (copia anterior en `datos.json.bak`).
- Ajustes 3D y catálogo del plotter: SharedPreferences `calc3d` (claves `calc3d.settings.v1` y `calc3d.plotter.v1`),
  sin cambios de formato respecto a la versión anterior.
- Respaldos automáticos: `files/nexora/respaldos/auto-AAAA-MM-DD.json` (uno por día, se guardan los últimos 10) y
  `antes-de-restaurar-<fecha>.json` antes de cada restauración.
- La primera vez que se abre esta versión se crea `datos.json` vacío y los rollos del catálogo del plotter pasan al
  inventario con un movimiento «Saldo inicial». Nada de lo anterior se borra.

### Cómo recuperar

1. **Desde la app:** Más → Respaldo y restauración → «Elegir archivo de respaldo» (archivo exportado) o tocar un
   respaldo automático. Se muestra el resumen y los avisos; al confirmar se guarda primero una copia del estado actual.
2. **Archivo dañado:** si `datos.json` no se puede leer, la app lo aparta como `datos-ilegible-<fecha>.json`, carga
   `datos.json.bak` y, si tampoco sirve, el respaldo automático más reciente, y lo avisa al abrir.
3. **Con computador (depuración):**
   `adb shell run-as cl.calculadora3d.app.dev cat files/nexora/respaldos/auto-AAAA-MM-DD.json > respaldo.json`
   y luego restaurarlo desde la app.

Un respaldo con suma de verificación incorrecta, esquema más nuevo o referencias rotas se rechaza sin tocar nada.
