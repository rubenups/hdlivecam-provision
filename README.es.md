# HDlivecam Wi-Fi — app de configuración (Android)

App Android **no oficial** con un único trabajo: **meter una cámara HDlivecam / Care reseteada
(plataforma Hemeng / Huiyun) en tu Wi-Fi de casa, 100 % en local**, sin la app del fabricante ni
ninguna cuenta en la nube.

[English version](README.md)

> Sin relación con el fabricante de la cámara ni con la app oficial HDlivecam.

Es la compañera de la integración de Home Assistant
[hdlivecam-ha](https://github.com/rubenups/hdlivecam-ha): esta app mete la cámara en tu red y la
integración te da su vídeo y sus controles en Home Assistant.

## Cómo funciona
Tras un reset de fábrica, la cámara crea su propia Wi-Fi abierta, `Care-AP…`, en `192.168.66.1`. La
app se conecta a esa Wi-Fi, habla el protocolo local de la cámara y le pasa el nombre y la contraseña
de tu Wi-Fi de casa. La cámara deja el modo punto de acceso y entra en tu red.

## Qué manda, y qué NO
Sólo **tres mensajes**: descubrimiento, autenticación y «poner Wi-Fi». **Nunca** formatea la SD,
reinicia la cámara, cambia el texto en pantalla ni manda ninguna otra orden. Sólo habla con la Wi-Fi
de la cámara (`192.168.66.1`) y **nada sale a Internet**. No hace falta ningún código de propietario.

## Instalar
Descarga el APK de [Releases](https://github.com/rubenups/hdlivecam-provision/releases) y ábrelo en el
móvil (permite instalar desde ese origen cuando Android lo pida). Android 7.0 o superior.

## Cómo se usa
1. **Tu Wi-Fi**: escribe el nombre y la contraseña de tu Wi-Fi de casa. Tiene que ser de **2,4 GHz**: la
   cámara no ve las de 5 GHz (si tu router usa el mismo nombre en las dos bandas, puede que no entre:
   dale una red sólo de 2,4 GHz).
2. **Conecta con la cámara**: resetea la cámara (mantén el reset hasta que avise) y pulsa el botón.
   Android preguntará si conectar a `Care-AP…`: acepta.
3. **Progreso**: descubrir → autenticar → enviar Wi-Fi → acuse. Si la cámara lo acepta, `Care-AP…`
   desaparece en ~30 s y la cámara entra en tu red. Ya puedes desinstalar la app.

Si el nombre o la contraseña estaban mal, al cabo de ~1 min `Care-AP…` vuelve a aparecer: reintenta.

> **Si tu router le bloquea Internet a la cámara**, desbloquéala mientras la configuras: una cámara
> recién reseteada necesita salir una vez a Internet para quedarse en tu Wi-Fi (sin eso, se rinde y
> vuelve a `Care-AP…`). Cuando ya esté en tu red puedes volver a bloqueársela: sigue funcionando en
> local.

## Compilar
**Android Studio**: abre esta carpeta, deja que sincronice y dale a Run ▶ en el móvil, o Build → Build
APK(s).

**Línea de comandos** (necesita un JDK 17):
```
./gradlew assembleRelease      # Windows: .\gradlew.bat assembleRelease
```
El APK queda en `app/build/outputs/apk/release/app-release.apk`, firmado con tu clave de depuración.
La primera vez descarga Gradle 8.2 y las dependencias de AndroidX.

## Detalles técnicos
- Kotlin + Jetpack Compose (Material 3), sin librerías de red de terceros (sólo `java.net`).
  minSdk 24, targetSdk 34.
- Android 10+ (API 29+): `ConnectivityManager` + `WifiNetworkSpecifier` (prefijo `Care-AP`, red abierta,
  sin `NET_CAPABILITY_INTERNET`) y `bindProcessToNetwork`, para que los sockets salgan por la Wi-Fi de
  la cámara aunque los datos móviles estén encendidos. Versiones anteriores: `WifiManager`.
- Permisos en tiempo de ejecución: `NEARBY_WIFI_DEVICES` (API 33+) o `ACCESS_FINE_LOCATION` (API < 33).
- En móviles con API 24–25 el icono puede salir genérico (sólo estético).

## Mapa del código (`app/src/main/java/com/hdlivecam/provision/`)
- `CameraProtocol.kt` — construye los tres mensajes byte a byte y lee el anuncio de la cámara.
- `FrameParser.kt` — enmarca lo que llega por TCP (se resincroniza con `23 00`).
- `WifiConnector.kt` — conecta con la Wi-Fi de la cámara y enlaza el proceso a ella.
- `CameraProvisioner.kt` — orquestación: baliza + descubrir + autenticar + poner Wi-Fi + acuse.
- `ProvisionViewModel.kt`, `ui/Screens.kt`, `MainActivity.kt` — las tres pantallas (en español).

## Licencia
[MIT](LICENSE)
