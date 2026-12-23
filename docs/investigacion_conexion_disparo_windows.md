# Investigación: conexión automática, NFC, Bluetooth, disparo remoto y Windows

Fecha: 2026-12-23. Cámara: Nikon D5600. Solo investigación: nada de esto está implementado ni probado con la cámara real.

Cómo leer las afirmaciones:

- **[C]** confirmado en una fuente (enlaces al final).
- **[I]** deducido, razonable pero sin prueba directa.
- **[?]** desconocido; hay que probarlo con la cámara.

## Resumen

| Función | ¿Se puede? | Esfuerzo | Riesgo principal |
|---|---|---|---|
| Autoconectar al abrir la app | Sí | Pequeño | Hay que encender antes el Wi-Fi en la cámara |
| Disparar desde el celular | Muy probable | Pequeño | Falta confirmar que la D5600 acepta la orden por Wi-Fi desde una app ajena |
| Ver en vivo (live view) y enfocar tocando | Muy probable | Mediano | Fluidez por Wi-Fi desconocida |
| Cambiar ISO, velocidad y apertura | Muy probable | Mediano | El cliente PTP todavía no sabe enviar datos |
| NFC: tocar y abrir la app | Probable | Pequeño | La etiqueta puede estar reservada para SnapBridge |
| Windows, versión básica | Sí | Pequeño | Mientras usa la cámara, el PC se queda sin internet por Wi-Fi |
| Windows, app completa | Sí | Mediano | Reorganizar el código sin dañar la versión Android |
| Bluetooth: encender el Wi-Fi de la cámara | Incierto | Grande | Nadie lo ha confirmado en la D5600; puede romper el emparejamiento con SnapBridge |

**Orden recomendado:** autoconexión, disparo simple, live view, NFC, Windows básico y, al final, Bluetooth como experimento.

## 1. Autoconexión

### Cómo funciona

La app pide a Android una red concreta con `WifiNetworkSpecifier`. La primera vez Android muestra un diálogo y guarda la aprobación. Después:

- **[C]** Si la red tiene contraseña (WPA2), basta con que coincidan el nombre y el tipo de seguridad: Android se conecta **sin diálogo**. Lo comprobamos en el código de Android (`WifiNetworkFactory.java`, rama main).
- **[C]** Si la cámara aún no aparece, Android tampoco muestra el diálogo: escanea unas pocas veces y, si no la encuentra, avisa a la app de que no está disponible.
- **[C]** Si la red es abierta, hay que indicar también el BSSID exacto; si no, pregunta siempre.
- **[C]** "Olvidar" la red borra la aprobación.
- **[?]** Algunos fabricantes modifican este comportamiento.

La D5600 admite red abierta o WPA2 **[C]**. La app ya pide la red por nombre exacto (`CameraWifi.kt`), así que la base está hecha.

### Qué falta

Hoy la conexión empieza solo con el botón. El ajuste `autoReconnect` actúa únicamente cuando se cae una sesión que ya estaba abierta.

1. Ajuste "Conectar al abrir la app".
2. Al abrir, si hay red guardada, pedirla en silencio y repetir mientras la app esté en pantalla.
3. No insistir si el usuario pulsó "Desconectar".
4. Ajuste opcional "Descargar mientras disparo". La app ya recibe el aviso de foto nueva (`ObjectAdded`) y la añade a la galería; faltaría mandarla a la cola de descargas.

### Límites

- La cámara debe tener el Wi-Fi encendido. Solo Bluetooth podría evitar ese paso.
- Con la app cerrada no es fiable: Android permite un escaneo cada 30 minutos **para todas** las apps en segundo plano juntas **[C]**.
- `WifiNetworkSuggestion` no encaja: está pensado para redes con internet **[C]**.
- `CompanionDeviceManager` puede detectar que un aparato está cerca, pero por Bluetooth, así que depende de la sección 4 **[C]**.

### Qué es el "siempre conectado" de SnapBridge

Es un enlace Bluetooth de bajo consumo permanente (*auto link*). Por ahí SnapBridge sincroniza hora y ubicación, y baja copias JPEG de 2 MP **[C]**. Las fotos originales y el control remoto van por Wi-Fi.

## 2. Disparo remoto y live view

### Qué permite Nikon en la D5600

Según la tabla de compatibilidad de SnapBridge **[C]**:

- Foto remota: **sí**, por Wi-Fi.
- Video remoto: **no**.
- Mando por Bluetooth: **no**.

La ayuda de SnapBridge, que es general para todos los modelos, describe live view, enfoque tocando la pantalla, temporizador de 3, 5 y 10 segundos, y cambios de velocidad, apertura, compensación, ISO y balance de blancos, solo con el dial en P, S, A o M **[C]**.

Tampoco sirve usar el celular como control infrarrojo: una reseña indica que la D5600 no tiene receptor **[I]**. Los controles oficiales son WR-1, WR-R10 y el cable MC-DC2 **[C]**.

### Órdenes PTP

Códigos comprobados en `ptp.h` de libgphoto2 **[C]**. Ese proyecto incluye la D5600 (USB `04b0:043f`) con captura y vista previa, aunque eso describe el cable USB, no el Wi-Fi.

| Orden | Código | Parámetros |
|---|---|---|
| `InitiateCaptureRecInMedia` | `0x9207` | Enfoque: `0xFFFFFFFE` sí, `0xFFFFFFFF` no. Destino: `0` tarjeta, `1` memoria interna |
| `InitiateCaptureRecInSdram` | `0x90C0` | `0xFFFFFFFF` |
| `InitiateCapture` (estándar) | `0x100E` | almacenamiento, formato |
| `AfDrive` | `0x90C1` | ninguno |
| `ChangeCameraMode` | `0x90C2` | `1` controla la app, `0` controla la cámara |
| `GetEvent` / `DeviceReady` | `0x90C7` / `0x90C8` | ninguno |
| `StartLiveView` / `EndLiveView` | `0x9201` / `0x9202` | ninguno |
| `GetLiveViewImg` | `0x9203` | ninguno |
| `ChangeAfArea` | `0x9205` | x, y |

| Propiedad | Código |
|---|---|
| `LiveViewStatus` | `0xD1A2` |
| `LiveViewProhibitCondition` | `0xD1A4` |
| `RecordingMedia` | `0xD10B` |
| `ExposureTime` | `0x500D` (Nikon `0xD100`) |
| `FNumber` | `0x5007` |
| `ExposureIndex` (ISO) | `0x500F` |
| `ExposureBiasCompensation` | `0x5010` |

**Secuencia de disparo** (la que usa libgphoto2 con las réflex Nikon):

1. `ChangeCameraMode(1)`, si la cámara lo ofrece.
2. `0x9207` con enfoque y destino tarjeta. Con live view activo, sin enfoque.
3. Reintentar si responde `DeviceBusy` (`0x2019`) o `InvalidStatus` (`0xA004`).
4. Consultar `DeviceReady` hasta que termine.
5. Esperar `ObjectAdded` (`0x4002`), que la galería ya entiende.

**Secuencia de live view:** `ChangeCameraMode(1)`, poner `RecordingMedia` en `1`, comprobar que `LiveViewProhibitCondition` sea `0`, `StartLiveView`, `DeviceReady` y pedir `GetLiveViewImg` en bucle. Al salir, `EndLiveView` y `ChangeCameraMode(0)`.

Cada imagen trae una cabecera antes del JPEG: digiCamControl usa 384 bytes para la familia D5500/D5600 **[C]**. Es más seguro buscar el inicio del JPEG (`FF D8`), como hace libgphoto2. Resolución y fluidez: **[?]**.

### Qué falta en `PtpIpClient`

- Un botón de disparo simple solo usa órdenes sin datos: encaja en el `transact` actual.
- Live view y ajustes necesitan `SetDevicePropValue`, que **envía** datos. Ese sentido aún no existe en el cliente.
- Live view ocupa el canal de órdenes, así que debe pausarse durante las descargas.

### Dudas

- **[?]** No encontramos prueba de una app ajena disparando una D5600 por Wi-Fi.
- **[?]** Hay un supuesto reporte de qDslrDashboard donde live view funcionaba y el disparo no. No pudimos abrir la página y una segunda búsqueda no lo encontró: tomarlo solo como alerta.

## 3. NFC

- **[C]** La D5600 tiene una etiqueta NFC tipo 3 en el logo N. Según el manual, al tocarla con un Android se abre SnapBridge y empieza el emparejamiento.
- **[C]** SnapBridge registra el tipo `application/com.nikon.snapbridge.cmru`.
- **[I]** La etiqueta contiene la dirección Bluetooth de la cámara, no la contraseña del Wi-Fi.
- **[?]** Tocar la etiqueta, ¿enciende el Wi-Fi de la cámara? No hay evidencia de que lo haga.

**Lo realista:** tocar la cámara, que se abra nuestra app y que arranque la autoconexión de la sección 1. Es un atajo cómodo, no una conexión distinta.

Si SnapBridge también está instalado, Android puede preguntar con cuál abrir. Si la etiqueta lleva una marca que la reserva para SnapBridge (AAR), se abrirá esa app, y la nuestra solo podrá leerla si ya está en pantalla **[C]**.

**Alternativa segura:** pegar en la cámara o en la correa una etiqueta NFC propia, grabada para abrir nuestra app.

## 4. Bluetooth

La D5600 tiene Bluetooth 4.1, clásico y de bajo consumo (BLE) **[C]**. SnapBridge lo usa para emparejar, sincronizar hora y ubicación, bajar copias de 2 MP y pasar a Wi-Fi **[C]**.

**Para nosotros solo aporta una cosa importante:** encender el Wi-Fi de la cámara sin tocar sus menús. No sirve para disparar en este modelo.

El protocolo es privado. Varios proyectos lo han descifrado en parte:

| Proyecto | Cámaras que dice haber probado | Qué logra |
|---|---|---|
| [furble](https://github.com/gkoh/furble) | Coolpix B600, Z6III | Disparo en modo mando, que la D5600 no tiene |
| [nsg](https://github.com/hurui200320/nsg) | Z7 II, Z50II, Z8 | Emparejar, GPS y hora |
| [nikongeotag](https://github.com/rjmendez/nikongeotag) | Z7 II | Emparejar, GPS y hora |
| [z-sync](https://github.com/freefrank/z-sync) | Z6III (solo Wi-Fi) | Tiene código para encender el Wi-Fi y leer la clave, sin verificar en ninguna cámara |

- **[?]** Ninguno confirma la D5600. **[I]** Es probable que hable el mismo protocolo, porque usa la misma app.
- **[I]** Emparejar nuestra app podría reemplazar el emparejamiento de SnapBridge.
- Antes de reutilizar código de estos proyectos hay que revisar su licencia.

**Conclusión:** mucho trabajo, resultado incierto. Dejarlo para el final, empezando por una prueba pequeña.

## 5. Versión para Windows

### Qué se reutiliza

Se puede con **Compose for Desktop**, que usa el mismo Kotlin y la misma forma de hacer pantallas. No es recompilar: es un segundo programa que comparte código.

| Parte | Situación |
|---|---|
| `ptp/` (protocolo de la cámara) | Sirve tal cual |
| Tema y componentes visuales | Sirven tal cual |
| Pantallas, `CameraManager`, cola de descargas | Sirven con adaptaciones pequeñas |
| Cámara 3D, guardado, fotos locales, metadatos, Wi-Fi, servicio | Hay que rehacerlas para Windows |

Estimación: alrededor de dos tercios del código, calculado leyendo los archivos, sin compilar.

### Wi-Fi en Windows

- **Forma simple:** el usuario se une a la red de la cámara desde Windows y la app se conecta a `192.168.1.1:15740`.
- **Forma automática:** `netsh wlan add profile` y `netsh wlan connect` **[C]**. Windows 11 24H2 exige permiso de ubicación para listar redes **[C]**.
- **[I]** Mientras está en la red de la cámara, el PC no tiene internet, salvo con cable de red o un segundo adaptador.
- **Ojo con `192.168.1.1`:** muchos routers usan esa misma dirección. Si el PC está a la vez por cable, hay que atar la conexión al adaptador Wi-Fi. `PtpIpClient` ya acepta un `SocketFactory`, así que no hay que cambiarlo.

### Instalador

- Genera `.msi` o `.exe` con Java incluido, así que el otro PC no necesita instalar nada **[C]**.
- Debe compilarse en Windows: este PC o GitHub Actions con `windows-latest` **[C]**.
- **[I]** Compose Multiplatform 1.7.3 debería ser la versión que corresponde a la nuestra; se confirma al compilar.
- **[I]** Sin firma digital, Windows mostrará un aviso al instalar.

### Otras rutas descartadas

- **Subsistema de Android para Windows:** Microsoft terminó el soporte el 5 de marzo de 2025 **[C]**.
- **Emulador de Android:** su Wi-Fi es virtual y no puede unirse a la cámara **[I]**.
- **Cable USB:** exige otra capa de comunicación. Demasiado trabajo para lo que aporta.

**Alternativa gratis que ya existe:** [digiCamControl](https://digicamcontrol.com/cameras) incluye la D5600 en su lista y controla la cámara por USB **[C]**. NX Tether de Nikon no la soporta **[C]**.

### Pasos

1. Módulo `:desktop` mínimo: conectar, ver miniaturas y descargar, con el Wi-Fi puesto a mano.
2. Mover las pantallas comunes a un módulo `:shared`.
3. Wi-Fi automático e instalador en GitHub Actions.
4. Opcional: cámara 3D y video dentro de la app.

`CLAUDE.md` describe hoy un proyecto solo Android; habría que actualizarlo.

## 6. Pruebas pendientes con la cámara

1. **Lista de órdenes.** Registrar en Diagnóstico `operationsSupported` completo en hexadecimal (hoy solo se registra cuántas son). Buscar `0x9207`, `0x90C0`, `0x90C2`, `0x90C7`, `0x90C8`, `0x9201`, `0x9202`, `0x9203`.
2. **Disparo.** `0x9207` con enfoque y destino tarjeta. Si falla, `ChangeCameraMode(1)` y repetir; después, `0x90C0`.
3. **Live view.** Una sola imagen primero; luego medir cuántas por segundo.
4. **Autoconexión.** Abrir la app con la red ya aprobada y ver si aparece el diálogo.
5. **NFC.** Leer la etiqueta con una app como NFC Tools y anotar tipo, contenido y si hay un AAR. Ver también si el toque enciende el Wi-Fi.
6. **Bluetooth.** Con nRF Connect, ver si la cámara anuncia el servicio `0000de00-3dd4-4255-8d62-6dc7b9bd5561` encendida, en reposo y apagada.

La prueba 1 decide si vale la pena seguir con el disparo, y no arriesga nada: solo lee.

## Fuentes

**Nikon**
- [Funciones de SnapBridge por cámara](https://nikonimglib.com/snbr/onlinehelp/en/compatible_cameras_44.html)
- [Fotografía remota con live view](https://nikonimglib.com/snbr/onlinehelp/en/remote_photography_with_live_view_17.html)
- [Descarga automática y auto link](https://nikonimglib.com/snbr/onlinehelp/en/downloading_pictures_as_they_are_taken_10.html)
- [Emparejamiento por NFC](https://nikonimglib.com/snbr/onlinehelp/en/07_appendix_01.html)
- [Manual de la D5600 (PDF)](https://download.nikonimglib.com/archive3/J7u3b009znQG03OkuJp979kO8896/D5600UM_EU(En)04.pdf)
- [NX Tether: cámaras compatibles](https://nikonimglib.com/nx_tether/onlinehelp/en/01_what_nx_tether_can_do_for_you_1.html)

**Protocolo**
- [libgphoto2 `ptp.h`](https://raw.githubusercontent.com/gphoto/libgphoto2/master/camlibs/ptp2/ptp.h) y [`library.c`](https://raw.githubusercontent.com/gphoto/libgphoto2/master/camlibs/ptp2/library.c)
- [digiCamControl](https://github.com/dukus/digiCamControl)
- [Manifiesto de SnapBridge (tipo NFC)](https://raw.githubusercontent.com/MXWF0/SnapBridge-Enhanced/HEAD/workspace/apktool/AndroidManifest.xml)
- [Reseña de la D5600 (sin infrarrojo)](https://www.imaging-resource.com/PRODS/nikon-d5600/nikon-d5600A.HTM)

**Android**
- [Conexión a una red concreta](https://developer.android.com/develop/connectivity/wifi/wifi-bootstrap)
- [`WifiNetworkFactory.java`](https://android.googlesource.com/platform/packages/modules/Wifi/+/refs/heads/main/service/java/com/android/server/wifi/WifiNetworkFactory.java)
- [Sugerencias de red](https://developer.android.com/develop/connectivity/wifi/wifi-suggest)
- [Límites de escaneo Wi-Fi](https://developer.android.com/develop/connectivity/wifi/wifi-scan)
- [NFC y AAR](https://developer.android.com/develop/connectivity/nfc/nfc)
- [Dispositivos complementarios](https://developer.android.com/develop/connectivity/bluetooth/companion-device-pairing)

**Windows**
- [Instaladores con Compose](https://kotlinlang.org/docs/multiplatform/compose-native-distribution.html)
- [Compatibilidad de Compose Multiplatform](https://kotlinlang.org/docs/multiplatform/compose-compatibility-and-versioning.html)
- [`netsh wlan`](https://learn.microsoft.com/en-us/windows-server/administration/windows-commands/netsh-wlan)
- [Permiso de ubicación para Wi-Fi](https://learn.microsoft.com/en-us/windows/win32/nativewifi/wi-fi-access-location-changes)
- [Fin del subsistema de Android](https://learn.microsoft.com/en-us/answers/a/8045691)
