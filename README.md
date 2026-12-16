# Calculadora 3D (Android + iOS)

> **Versión nativa (sin Expo):** está en [`nativo/`](nativo/README.md): Swift/SwiftUI para iOS y Kotlin/Jetpack Compose para Android. Lo que sigue describe la versión Expo original.

App de Expo (React Native + TypeScript) que replica la calculadora de costos de impresión 3D de lab3dchile.com/calculadora:

- Pieza: gramos, horas y cantidad; material PLA / PETG / TPU con $/g editable.
- Máquina: modelos Bambu Lab con su depreciación precargada, o una personalizada. En la configuración avanzada están la electricidad y el desgaste de boquilla.
- Precio: de 1 a 10 unidades, costo × multiplicador, con un precio mínimo por pedido. Desde 11 unidades, un rango mayorista según los márgenes bajo y alto, y tú defines el precio final.
- Cotización en PDF, con nombre y logo de tu negocio, y envío por WhatsApp. Ninguno de los dos muestra tus costos ni tu margen.
- Diferencia con la web: los costos, márgenes, nombre y logo quedan guardados en el teléfono.

## Estructura
- `App.tsx`: pantalla y componentes
- `src/calc.ts`: fórmulas puras (verificadas contra el sitio)
- `src/share.ts`: PDF (expo-print + expo-sharing) y WhatsApp

## Importar tiempos y filamento
Arriba de la calculadora está la tarjeta **Importar**, con tres formas de traer los datos:
- **Enlace de MakerWorld**: pégalo y toca *Leer*. La app carga la página en un WebView invisible y lee los perfiles de impresión: tiempo, gramos, materiales y la impresora para la que se hizo cada perfil. Si el enlace trae `#profileId-…`, se elige ese perfil.
- **Archivo .3mf o .gcode laminado** de Bambu Studio, OrcaSlicer, PrusaSlicer o Cura. En un .3mf de varias placas puedes elegir una placa o el total. El .3mf tiene que estar *laminado*; un proyecto sin laminar no trae tiempos.
- **Compartir → Calculadora 3D** desde la app de MakerWorld, Bambu Handy, el navegador o Archivos.

Si el modelo combina materiales (por ejemplo PLA + TPU), el costo usa el $/g de cada uno. Los materiales que no están en la lista (ABS, ASA…) se cobran con el $/g del material principal, y la app lo avisa.

**Limitación:** MakerWorld no tiene una API pública. La app lee los datos de la propia página; si Bambu cambia su sitio, puede que haya que ajustar `MAKERWORLD_INJECT` en `src/importers.ts`. MakerWorld bloquea las conexiones desde servidores, por eso la lectura se hace en el teléfono.

Pruebas de los lectores: `npx tsx scripts/test-importers.ts`

### Compartir en iOS (Share Extension)
Para la extensión de compartir, el App ID y la extensión necesitan el App Group `group.cl.calculadora3d.app` en tu cuenta de Apple Developer. Actívalo en Xcode, en *Signing & Capabilities* de los targets **Calculadora3D** y **expo-sharing-extension**. Si cambias el bundle id, cambia también `appGroupId` en `app.json` y corre `npx expo prebuild --clean`.

## Requisitos
- Node.js 20 o superior, y VS Code para editar el código (App.tsx, src/).
- **Android:** Android Studio, con el SDK y un emulador o un teléfono con depuración USB.
- **iOS:** una Mac con Xcode y CocoaPods (`brew install cocoapods`). iOS no se puede compilar en Windows ni en Linux.

## Primer arranque
```bash
npm install
```

### Android (Android Studio)
1. En Android Studio: **File > Open** y elige la carpeta `android/`. Espera a que termine Gradle Sync.
2. En una terminal de VS Code, en la raíz del proyecto, deja corriendo el servidor JS: `npx expo start --dev-client`
3. Pulsa **Run ▶** en Android Studio (emulador o teléfono).
   Alternativa en una sola línea desde VS Code: `npx expo run:android`

APK o AAB para publicar: en Android Studio usa **Build > Generate Signed App Bundle / APK**, o en la terminal `cd android && ./gradlew bundleRelease`.

### iOS (Mac)
1. `cd ios && pod install && cd ..`
2. Desde VS Code: `npx expo run:ios` (abre el simulador). Para un iPhone físico: `npx expo run:ios --device`
3. Para firmar y publicar: abre `ios/Calculadora3D.xcworkspace` en Xcode (el .xcworkspace, no el .xcodeproj), elige tu Team en *Signing & Capabilities* y usa **Product > Archive**.

## Ojo con las carpetas nativas
`android/` e `ios/` ya vienen generadas y se pueden editar a mano. Si agregas otra librería nativa o cambias `app.json`, ejecuta `npx expo prebuild`. Ese comando regenera los cambios de configuración, pero **sobrescribe ediciones manuales** en esas carpetas, así que guarda tus cambios en git antes.

## Extensiones recomendadas para VS Code
Expo Tools, ESLint, Prettier y React Native Tools.
