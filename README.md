# VisionAI

#### Video Demo: https://youtu.be/OWsvgR43OPE

#### Description:

VisionAI es una aplicación Android que hice para mi Moto G23. Funciona como un asistente de voz que se controla con el botón de los audífonos, incluso con la pantalla bloqueada. La idea es tener ayuda sin mirar ni tocar el teléfono: tocas el botón, oyes "Te escucho", hablas, y la respuesta llega por voz a tus audífonos.

El nombre VisionAI viene de la idea original de añadir una cámara; esa parte no la alcancé a hacer y queda como mejora futura.

### Qué hace

- **Preguntas**: contesta cualquier pregunta, por voz o escribiendo, con respuestas cortas y conversacionales.
- **Recordatorios**: se crean diciendo "recuérdame tomar agua en 10 minutos" (también horas, días y semanas) o con un formulario con fecha y hora. Se ven en una pestaña y llegan como notificación.
- **Modo traducción**: al decir "modo traducción", escucha en cualquier idioma y dice la traducción al español.
- **Modo conferencia**: transcribe lo que se dice, lo muestra en pantalla casi en vivo y al terminar guarda un resumen y el texto completo en la pestaña Notas.
- **Leer archivos**: lee en voz alta archivos de texto y PDF, y permite hacer preguntas sobre su contenido.

### Archivos

- `MainActivity.kt`: la pantalla, hecha con Jetpack Compose. Tiene cinco pestañas (Asistente, Conferencia, Recordatorios, Notas y Leer) y la portada.
- `EscuchaService.kt`: el centro de la app. Es un servicio en primer plano que atiende el botón de los audífonos, reconoce la voz, habla, llama a la IA y contiene el modo traducción y el modo conferencia.
- `Datos.kt`: guarda los recordatorios y las notas en el teléfono y programa o cancela las alarmas. También comparte el estado entre la pantalla y el servicio.
- `RecordatorioReceiver.kt`: recibe la alarma cuando llega la hora y muestra la notificación, aunque la app esté cerrada.
- `Utils.kt`: contiene las instrucciones que se le mandan a la IA y la función `limpiarParaVoz`, que quita asteriscos y listas y convierte símbolos como `=`, `+`, `√` o `²` en palabras para que la voz no los ignore.
- `AndroidManifest.xml`: declara los permisos (micrófono, internet, notificaciones, alarmas y servicio en primer plano), el servicio y el receptor.
- `build.gradle.kts`: dependencias; la librería PDFBox-Android permite extraer el texto de los PDF.
- `portada.png`: la imagen de la pantalla principal.

### Decisiones de diseño

**El botón de los audífonos.** Android solo manda el botón a la app que más recientemente reprodujo audio. Por eso el servicio crea una `MediaSession` y reproduce en bucle un audio en silencio: así el sistema le entrega el botón aunque la pantalla esté apagada.

**IA por internet.** Usé Groq, tanto para los modelos de lenguaje como para Whisper (voz a texto con detección automática del idioma). Elegí un servicio en línea porque un modelo local no cabía en mi teléfono y porque Whisper resuelve el reconocimiento en varios idiomas sin configurar uno por uno. La contrapartida es que esas funciones necesitan internet.

**La clave de la API no está en el código.** El usuario la escribe una sola vez en la app y se guarda en el teléfono (`SharedPreferences`). Así no se sube a GitHub por accidente.

**Voz natural.** Los modelos suelen contestar con listas, asteriscos y fórmulas con símbolos, y el sintetizador de voz los lee mal. Resolví el problema en dos partes: se le pide a la IA que conteste corto y diga las fórmulas con palabras, y `limpiarParaVoz` limpia lo que aún se escape. En pantalla se muestra el texto original.

**Recordatorios que sobreviven.** Usé alarmas del sistema (`AlarmManager`) en lugar de un temporizador dentro de la app, para que funcionen con la app cerrada. Android 14 bloqueó las alarmas exactas, así que agregué el permiso `USE_EXACT_ALARM` y una alarma aproximada como respaldo. Los recordatorios y notas se guardan como JSON en `SharedPreferences`; una base de datos habría sido excesiva para este tamaño.

**Conferencias por trozos.** El audio se graba en trozos de 15 segundos y cada uno se transcribe mientras se graba el siguiente, para que el texto aparezca casi en vivo y no haya que esperar al final.

### Limitaciones

- No hay palabra de activación: hay que tocar el botón.
- Los PDF hechos de fotos no se pueden leer; haría falta OCR.
- Si se reinicia el teléfono, se pierden los recordatorios pendientes.
- Las preguntas, la traducción y los resúmenes necesitan internet.
- Con documentos muy largos, las preguntas solo consideran las primeras 12,000 letras.
