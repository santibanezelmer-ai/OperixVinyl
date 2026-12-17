# Calculadora 3D: apps nativas

Dos apps sin Expo ni React Native, con las mismas funciones que la versión Expo de la carpeta superior:

| | iOS | Android |
|---|---|---|
| Lenguaje | Swift + SwiftUI | Kotlin + Jetpack Compose |
| Carpeta | `ios/` | `android/` |
| Mínimo | iOS 17 | Android 8 (API 26) |
| Abrir con | Xcode: `ios/Calculadora3D.xcodeproj` | Android Studio: carpeta `android/` |

Las dos tienen la calculadora (pieza, material, máquina, márgenes, minorista y mayorista), la importación desde MakerWorld, .3mf y .gcode, y el presupuesto para el cliente en PDF, como texto para copiar o por WhatsApp. Tu configuración queda guardada en el teléfono.

## Monedas y datos del negocio

En **Tu negocio y moneda** (tarjeta 5 → *Configurar negocio y moneda*) se elige:

- **Moneda:** Chile (CLP), Argentina (ARS), Bolivia (BOB), Brasil (BRL), Colombia (COP), Ecuador (USD), Paraguay (PYG), Perú (PEN), Uruguay (UYU) y Venezuela (VES). Cambia el símbolo, los separadores (`$1.234`, `R$ 1.234,50`, `S/ 1,234.50`), los decimales (CLP, COP y PYG sin decimales) y el nombre del identificador tributario (RUT, CUIT, NIT, CNPJ / CPF, RUC, RIF).
- **Datos del negocio:** nombre, identificador tributario, teléfono, correo, dirección y logo.
- **Condiciones:** validez en días (0 = sin fecha de vencimiento) y notas (anticipo, plazos, despacho…).

Cambiar de moneda **no convierte** los costos: hay que revisar el precio por gramo, la depreciación, la luz, la boquilla y el precio mínimo. Los valores precargados de las impresoras Bambu Lab están en pesos chilenos, así que con otra moneda elegir una impresora solo la marca, sin tocar la depreciación.

Al final del resultado, **Enviar presupuesto** pide el cliente (opcional) y ofrece **PDF**, **Copiar texto** y **WhatsApp**. Ninguno muestra tus costos ni tu margen.

## Dónde está cada cosa

| Qué | iOS (`ios/Calculadora3D/`) | Android (`android/app/src/main/java/cl/calculadora3d/app/`) |
|---|---|---|
| Fórmulas | `Calc.swift` | `Calc.kt` |
| Lectores MakerWorld / .3mf / .gcode | `Importers.swift` (+ `Zip.swift`) | `Importers.kt` (+ `FileImport.kt`) |
| Monedas | `Calc.swift` (`CURRENCIES`) | `Calc.kt` (`CURRENCIES`) |
| Texto del presupuesto y WhatsApp | `Quote.swift` | `Share.kt` |
| PDF del presupuesto | `Share.swift` | `Share.kt` |
| Estado y guardado | `Models.swift` | `Models.kt` |
| Pantalla de la calculadora | `ContentView.swift` | `CalculateScreen.kt` (sección Calcular) |
| Pantalla "Tu negocio" | `BusinessView.swift` | `Business.kt` (Más → Negocio y configuración) |
| Barra inferior y componentes comunes | — (iOS: una sola pantalla) | `MainActivity.kt` |
| Costos y márgenes | dentro de `ContentView.swift` | `CostsScreen.kt` (Más → Costos y máquinas) |
| Vista previa y envío del presupuesto | dentro de `ContentView.swift` | `QuotesScreen.kt` (sección Presupuestos) |
| Lectura de MakerWorld | `MakerWorldWebView.swift` | `MakerWorldWebView` en `MainActivity.kt` |
| Plotter de corte: motor de cálculo (superficie y rollo) | — (solo Android) | `PlotterCalc.kt` |
| Plotter: catálogos, guardado y estado | — | `PlotterStore.kt`, `PlotterViewModel.kt` |
| Plotter: formulario y resultado (Cotizar → Plotter de corte) | — | `PlotterScreen.kt` |
| Plotter: editores de materiales y máquinas | — | `PlotterCatalogs.kt` |
| Gestión NEXORA: modelo de datos (clientes, presupuestos, inventario, órdenes) | — (solo Android) | `NexoraModels.kt` |
| Gestión: reglas (presupuestos, stock, órdenes, reportes) | — | `NexoraLogic.kt` |
| Gestión: JSON, migración y respaldos con verificación | — | `NexoraJson.kt`, `NexoraStore.kt` |
| Gestión: estado y navegación entre pantallas | — | `NexoraViewModel.kt`, `NexoraUi.kt` |
| Países y monedas | — | `Regions.kt` (+ `CURRENCIES` en `Calc.kt`) |
| Inicio, Reportes y menú Más | — | `HomeScreen.kt` |
| Historial y detalle de presupuestos (PDF multiproducto, CSV) | — | `QuotesScreen.kt`, `RecordShare.kt` |
| Clientes / Inventario / Órdenes / Respaldo | — | `ClientsScreen.kt`, `InventoryScreen.kt`, `OrdersScreen.kt`, `BackupScreen.kt` |

Si cambias una fórmula o un lector, cámbialo en los dos lados. El script que se inyecta en MakerWorld es `MAKERWORLD_INJECT` en ambos `Importers`.

## iOS

Abre `ios/Calculadora3D.xcodeproj` en Xcode, elige un simulador y pulsa **Run ▶**. Para un iPhone físico o para publicar, elige tu *Team* en *Signing & Capabilities* de los targets **Calculadora3D** y **ShareExtension**, y usa **Product > Archive**.

El proyecto usa carpetas sincronizadas (Xcode 16 o superior): cualquier `.swift` que agregues a `ios/Calculadora3D/` entra solo al proyecto.

Pruebas de las fórmulas, las monedas, el texto del presupuesto y los lectores (corren en la Mac, sin simulador):

```bash
nativo/ios/Tests/run.sh
```

**Compartir en iOS:**
- **Enlaces de MakerWorld** (desde la app de MakerWorld, Bambu Handy o Safari): Compartir → *Calculadora 3D*. Lo maneja la extensión `ShareExtension`, que abre la app con `cl.calculadora3d.app://import?text=…`. No necesita App Group.
- **Archivos .3mf y .gcode:** la app aparece en la fila de apps de la hoja de compartir y en *Abrir con* de Archivos, porque declara esos tipos de documento.

## Android

Es una app Kotlin + Jetpack Compose: no usa Expo, React Native, Metro, Node.js ni JavaScript (salvo el pequeño script que lee la página de MakerWorld dentro del WebView).

**Abrir y ejecutar en Android Studio:**

1. En Android Studio: **File → Open…** y elige la carpeta **`calc3d 2/nativo/android`**.
   ⚠️ No abras `calculadora/calc3d/android`: esa es la versión Expo / React Native antigua, que necesita Node y Metro y no sincroniza sin ellos.
2. Si pregunta si confías en el proyecto, pulsa **Trust Project**.
3. Espera a que termine **Gradle Sync** (barra inferior). El proyecto se llama **Calculadora3D** y tiene un módulo **app**.
4. Arriba, en el selector de dispositivos, elige **Pixel 7** (o cualquier emulador o teléfono conectado).
5. La configuración de ejecución **app** aparece sola. Pulsa **Run ▶**: Android Studio compila, instala **Calculadora 3D (dev)** y la abre.

**Java:** Gradle 8.11.1 no funciona con Java 25, que es el que trae Android Studio. El archivo `gradle/gradle-daemon-jvm.properties` (`toolchainVersion=17`) hace que Gradle use un JDK 17 instalado (en esta Mac, Temurin 17), sin configurar nada a mano. Si en otra Mac falla el Sync por la versión de Java, instala un JDK 17 o elige uno en *Settings → Build, Execution, Deployment → Build Tools → Gradle → Gradle JDK*.

Android Studio puede sugerir "Start AGP Upgrade Assistant": no es necesario para compilar ni ejecutar.

Desde la terminal (opcional):

```bash
cd nativo/android && ./gradlew installDebug
```

Pruebas de las fórmulas, las monedas, el texto del presupuesto y los lectores:

```bash
cd nativo/android && ./gradlew testDebugUnitTest   # 34 pruebas: lectores, regresión 3D (calc3d-golden.txt) y plotter
```

La versión de depuración se instala como `cl.calculadora3d.app.dev` ("Calculadora 3D (dev)"), así que puede convivir con la versión publicada. La de publicación usa `cl.calculadora3d.app`. Para generar el AAB: **Build > Generate Signed App Bundle / APK**, o `./gradlew bundleRelease` con tu firma configurada.

**Compartir en Android:** *Compartir → Calculadora 3D* acepta enlaces (texto) y archivos. *Abrir con* también funciona para .3mf y .gcode.

## Limitación (igual que antes)

MakerWorld no tiene una API pública. La app carga la página en un navegador invisible y lee los perfiles; si Bambu cambia su sitio, puede que haya que ajustar `MAKERWORLD_INJECT`.
