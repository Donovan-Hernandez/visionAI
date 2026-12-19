package com.example.visionai

import android.app.AlarmManager
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Intent
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import android.media.MediaRecorder
import android.media.session.MediaSession
import android.media.session.PlaybackState
import android.os.Bundle
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.concurrent.atomic.AtomicInteger
import java.util.Locale
import java.net.HttpURLConnection
import java.net.URL
import org.json.JSONArray
import org.json.JSONObject

// Sigue activo con la pantalla apagada y atiende el botón de los audífonos
class EscuchaService : Service() {

    private lateinit var sesion: MediaSession
    private lateinit var silencio: AudioTrack
    private var voz: TextToSpeech? = null
    private var oido: SpeechRecognizer? = null
    private val reloj = Handler(Looper.getMainLooper())

    // Modo traducción
    private var traduciendo = false
    private var grabadoraActual: MediaRecorder? = null
    private val relojTraduccion = Handler(Looper.getMainLooper())
    private val trozo by lazy { File(cacheDir, "trozo.m4a") }

    companion object {
        // Para que la pantalla pueda hablar con el servicio
        var instancia: EscuchaService? = null
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        instancia = this
        Datos.cargar(this)

        // Notificación fija, obligatoria para un servicio en primer plano
        val canal = NotificationChannel("escucha", "VisionAI", NotificationManager.IMPORTANCE_LOW)
        getSystemService(NotificationManager::class.java).createNotificationChannel(canal)
        val aviso = Notification.Builder(this, "escucha")
            .setContentTitle("VisionAI activa")
            .setSmallIcon(android.R.drawable.ic_btn_speak_now)
            .build()
        startForeground(1, aviso)

        voz = TextToSpeech(this) { resultado ->
            if (resultado == TextToSpeech.SUCCESS) voz?.language = Locale("es", "MX")
            // Cuando termina de hablar en modo traducción, graba el siguiente trozo
            voz?.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
                override fun onStart(utteranceId: String?) {}
                override fun onDone(utteranceId: String?) {
                    if (utteranceId == "traduccion" && traduciendo) reloj.post { grabarTrozo() }
                }
                @Deprecated("Requerido por Android")
                override fun onError(utteranceId: String?) {}
            })
        }

        // Recibe los toques del botón
        sesion = MediaSession(this, "VisionAI")
        sesion.setCallback(object : MediaSession.Callback() {
            override fun onPlay() = avisar()
            override fun onPause() = avisar()
        })
        sesion.setPlaybackState(
            PlaybackState.Builder()
                .setActions(PlaybackState.ACTION_PLAY_PAUSE or PlaybackState.ACTION_PLAY or PlaybackState.ACTION_PAUSE)
                .setState(PlaybackState.STATE_PLAYING, 0, 1f)
                .build()
        )
        sesion.isActive = true

        // Audio en silencio para que Android nos mande el botón a nosotros
        val muestras = ShortArray(8000)
        silencio = AudioTrack.Builder()
            .setAudioAttributes(AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA).build())
            .setAudioFormat(
                AudioFormat.Builder()
                    .setSampleRate(8000)
                    .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                    .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
                    .build()
            )
            .setTransferMode(AudioTrack.MODE_STATIC)
            .setBufferSizeInBytes(muestras.size * 2)
            .build()
        silencio.write(muestras, 0, muestras.size)
        silencio.setLoopPoints(0, muestras.size, -1)
        silencio.play()
    }

    private fun decir(texto: String, id: String = "respuesta") {
        Datos.ultimaRespuesta = texto
        voz?.speak(limpiarParaVoz(texto), TextToSpeech.QUEUE_FLUSH, null, id)
    }

    // Al tocar el botón: avisa y luego escucha
    fun avisar() {
        // Si estaba en conferencia, el botón la termina y la guarda
        if (Datos.enConferencia) {
            terminarConferencia()
            decir("Conferencia terminada, la estoy resumiendo")
            return
        }
        // Si estaba traduciendo, el botón sale del modo traducción
        if (traduciendo) {
            salirDeTraduccion()
            decir("Modo traducción terminado")
            return
        }
        oido?.destroy()
        decir("Te escucho")
        reloj.postDelayed({ escuchar() }, 1800)
    }

    private fun escuchar() {
        oido = SpeechRecognizer.createSpeechRecognizer(this)
        oido?.setRecognitionListener(object : RecognitionListener {
            override fun onResults(results: Bundle?) {
                val frases = results?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
                if (!frases.isNullOrEmpty()) atender(frases[0])
            }
            override fun onError(error: Int) {
                // 7 = no entendió nada, 6 = no oyó que hablaras
                if (error == 7 || error == 6) decir("No te escuché bien, toca el botón e intenta otra vez")
                else decir("Error de voz número $error")
            }
            override fun onReadyForSpeech(params: Bundle?) {}
            override fun onBeginningOfSpeech() {}
            override fun onRmsChanged(rmsdB: Float) {}
            override fun onBufferReceived(buffer: ByteArray?) {}
            override fun onEndOfSpeech() {}
            override fun onPartialResults(partialResults: Bundle?) {}
            override fun onEvent(eventType: Int, params: Bundle?) {}
        })
        val intento = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH)
            .putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
            .putExtra(RecognizerIntent.EXTRA_LANGUAGE, "es-MX")
        oido?.startListening(intento)
    }

    // Decide si es un recordatorio o una pregunta
    fun atender(texto: String) {
        Datos.ultimoTexto = texto
        if (Datos.preguntaSobreTexto) {
            Datos.preguntaSobreTexto = false
            preguntarSobreTexto(Datos.textoActivo, texto)
            return
        }
        val minusculas = texto.lowercase()
        if (texto.lowercase().contains("conferencia")) {
            decir("Escuchando la conferencia. Toca el botón para terminar.")
            reloj.postDelayed({ iniciarConferencia() }, 2500)
            return
        }
        if ((minusculas.contains("modo") && minusculas.contains("traduc")) || minusculas.contains("traductor")) {
            traduciendo = true
            decir("Modo traducción activado. Toca el botón para salir.", "traduccion")
            return
        }
        val numeros = mapOf(
            "un" to 1.0, "una" to 1.0, "dos" to 2.0, "tres" to 3.0, "cuatro" to 4.0,
            "cinco" to 5.0, "seis" to 6.0, "siete" to 7.0, "ocho" to 8.0, "nueve" to 9.0,
            "diez" to 10.0, "quince" to 15.0, "veinte" to 20.0, "treinta" to 30.0,
            "cuarenta" to 40.0, "cincuenta" to 50.0, "sesenta" to 60.0, "media" to 0.5
        )
        // Quita acentos y signos para entender mejor lo que dijiste
        val limpio = java.text.Normalizer.normalize(minusculas, java.text.Normalizer.Form.NFD)
            .replace(Regex("\\p{M}"), "")
            .replace(Regex("[.,;:!?¿¡]"), " ")
        val partes = Regex(
            "(?:recuerd|record|avis)\\w*\\s+(?:que\\s+|de\\s+|para\\s+)?(.+?)\\s+" +
                    "(?:en|dentro de|despues de)\\s+(\\d+|[a-z]+)\\s*(min\\w*|hora\\w*|dia\\w*|semana\\w*)"
        ).find(limpio)
        val cantidad = partes?.groupValues?.get(2)?.let { it.toDoubleOrNull() ?: numeros[it] }
        if (partes == null || cantidad == null) {
            preguntarIA(texto)
            return
        }
        val tarea = if (limpio.length == minusculas.length) {
            minusculas.substring(partes.groups[1]!!.range)
        } else {
            partes.groupValues[1]
        }
        val unidad = partes.groupValues[3]
        val unMinuto = 60_000.0
        val factor = when {
            unidad.startsWith("hora") -> 60 * unMinuto
            unidad.startsWith("d") -> 24 * 60 * unMinuto
            unidad.startsWith("semana") -> 7 * 24 * 60 * unMinuto
            else -> unMinuto
        }
        val espera = (cantidad * factor).toLong()

        // Alarma del sistema: sobrevive aunque cierres la app
        try {
            Datos.programar(this, tarea, espera)
            decir("Listo, te lo recuerdo")
        } catch (e: Exception) {
            decir("No pude guardar el recordatorio: " + e.toString())
        }
    }

    // Manda un mensaje a Groq y devuelve la respuesta (falla si hay error)
    private fun chat(mensaje: String, sistema: String? = null): String {
        val clave = getSharedPreferences("ajustes", MODE_PRIVATE).getString("clave", "") ?: ""
        val conexion = URL("https://api.groq.com/openai/v1/chat/completions")
            .openConnection() as HttpURLConnection
        conexion.requestMethod = "POST"
        conexion.connectTimeout = 15000
        conexion.readTimeout = 30000
        conexion.doOutput = true
        conexion.setRequestProperty("Content-Type", "application/json")
        conexion.setRequestProperty("Authorization", "Bearer $clave")
        val mensajes = JSONArray()
        if (sistema != null) mensajes.put(JSONObject().put("role", "system").put("content", sistema))
        mensajes.put(JSONObject().put("role", "user").put("content", mensaje))
        val cuerpo = JSONObject().put("model", "openai/gpt-oss-20b")
            .put("messages", mensajes)
        conexion.outputStream.use { it.write(cuerpo.toString().toByteArray()) }
        if (conexion.responseCode != 200) throw Exception("error ${conexion.responseCode}")
        return JSONObject(conexion.inputStream.bufferedReader().readText())
            .getJSONArray("choices").getJSONObject(0)
            .getJSONObject("message").getString("content")
    }

    private fun preguntarIA(texto: String) {
        Thread {
            val respuesta = try {
                chat(texto, PROMPT_VOZ)
            } catch (e: Exception) {
                "No pude conectar. Revisa tu internet"
            }
            reloj.post { decir(respuesta) }
        }.start()
    }

    // ---------- Modo traducción ----------

    // Graba 7 segundos de lo que se oye
    private fun grabarTrozo() {
        if (!traduciendo) return
        try {
            @Suppress("DEPRECATION")
            val g = MediaRecorder()
            g.setAudioSource(MediaRecorder.AudioSource.MIC)
            g.setOutputFormat(MediaRecorder.OutputFormat.MPEG_4)
            g.setAudioEncoder(MediaRecorder.AudioEncoder.AAC)
            g.setOutputFile(trozo.absolutePath)
            g.prepare()
            g.start()
            grabadoraActual = g
        } catch (e: Exception) {
            traduciendo = false
            decir("No pude usar el micrófono")
            return
        }
        relojTraduccion.postDelayed({
            detenerGrabadora()
            if (traduciendo) traducirTrozo()
        }, 7000)
    }

    private fun detenerGrabadora() {
        grabadoraActual?.let {
            try { it.stop() } catch (e: Exception) {}
            it.release()
        }
        grabadoraActual = null
    }

    private fun salirDeTraduccion() {
        traduciendo = false
        relojTraduccion.removeCallbacksAndMessages(null)
        detenerGrabadora()
    }

    // Audio -> texto (detecta el idioma solo) -> traducción al español -> voz
    private fun traducirTrozo() {
        Thread {
            try {
                val texto = transcribir()
                if (texto.length < 4) {
                    reloj.post { grabarTrozo() }
                    return@Thread
                }
                val traduccion = chat(
                    "Traduce al español este texto, sin explicaciones. " +
                            "Si ya está en español, responde solo un punto: $texto"
                ).trim()
                reloj.post {
                    if (!traduciendo) return@post
                    if (traduccion.length < 3) grabarTrozo() else decir(traduccion, "traduccion")
                }
            } catch (e: Exception) {
                reloj.post {
                    traduciendo = false
                    decir("No pude traducir. Revisa tu internet")
                }
            }
        }.start()
    }

    // Manda el audio a Whisper (en Groq) y devuelve lo que dijeron
    private fun transcribir(archivo: File = trozo): String {
        val clave = getSharedPreferences("ajustes", MODE_PRIVATE).getString("clave", "") ?: ""
        val limite = "visionai-limite"
        val conexion = URL("https://api.groq.com/openai/v1/audio/transcriptions")
            .openConnection() as HttpURLConnection
        conexion.requestMethod = "POST"
        conexion.connectTimeout = 15000
        conexion.readTimeout = 30000
        conexion.doOutput = true
        conexion.setRequestProperty("Authorization", "Bearer $clave")
        conexion.setRequestProperty("Content-Type", "multipart/form-data; boundary=$limite")
        conexion.outputStream.use { salida ->
            fun campo(nombre: String, valor: String) {
                salida.write(
                    ("--$limite\r\nContent-Disposition: form-data; name=\"$nombre\"\r\n\r\n$valor\r\n")
                        .toByteArray()
                )
            }
            campo("model", "whisper-large-v3-turbo")
            campo("response_format", "text")
            salida.write(
                ("--$limite\r\nContent-Disposition: form-data; name=\"file\"; filename=\"trozo.m4a\"\r\n" +
                        "Content-Type: audio/m4a\r\n\r\n").toByteArray()
            )
            salida.write(archivo.readBytes())
            salida.write("\r\n--$limite--\r\n".toByteArray())
        }
        if (conexion.responseCode != 200) throw Exception("error ${conexion.responseCode}")
        return conexion.inputStream.bufferedReader().readText().trim()
    }

    // Lee en voz alta un texto largo, por partes
    fun leer(texto: String) {
        Datos.ultimaRespuesta = "Leyendo el archivo..."
        texto.chunked(3500).forEachIndexed { i, parte ->
            val modo = if (i == 0) TextToSpeech.QUEUE_FLUSH else TextToSpeech.QUEUE_ADD
            voz?.speak(limpiarParaVoz(parte), modo, null, "lectura$i")
        }
    }

    // Contesta una pregunta usando solo el texto del archivo
    fun preguntarSobreTexto(texto: String, pregunta: String) {
        Datos.ultimoTexto = pregunta
        Datos.ultimaRespuesta = "Pensando..."
        Thread {
            val respuesta = try {
                chat(
                    "Responde en español, en máximo tres oraciones y sin formato, usando solo este texto. " +
                            "Si la respuesta no está en el texto, dilo.\n\nTexto: ${texto.take(12000)}\n\nPregunta: $pregunta"
                )
            } catch (e: Exception) {
                "No pude conectar. Revisa tu internet"
            }
            reloj.post { decir(respuesta) }
        }.start()
    }

    fun detenerLectura() {
        voz?.stop()
    }

    // ---------- Modo conferencia ----------
    private var cuentaConf = 0
    private var archivoActual: File? = null
    private val pendientes = AtomicInteger(0)

    fun alternarConferencia() {
        if (Datos.enConferencia) terminarConferencia() else iniciarConferencia()
    }

    fun iniciarConferencia() {
        if (traduciendo) salirDeTraduccion()
        Datos.transcripcion = ""
        Datos.enConferencia = true
        grabarConferencia()
    }

    // Graba trozos de 15 segundos seguidos, sin parar
    private fun grabarConferencia() {
        if (!Datos.enConferencia) return
        val archivo = File(cacheDir, "conf${cuentaConf++}.m4a")
        try {
            @Suppress("DEPRECATION")
            val g = MediaRecorder()
            g.setAudioSource(MediaRecorder.AudioSource.MIC)
            g.setOutputFormat(MediaRecorder.OutputFormat.MPEG_4)
            g.setAudioEncoder(MediaRecorder.AudioEncoder.AAC)
            g.setOutputFile(archivo.absolutePath)
            g.prepare()
            g.start()
            grabadoraActual = g
            archivoActual = archivo
        } catch (e: Exception) {
            Datos.enConferencia = false
            decir("No pude usar el micrófono")
            return
        }
        relojTraduccion.postDelayed({
            cerrarTrozo()
            grabarConferencia()
        }, 15000)
    }

    // Cierra el trozo y lo manda a transcribir mientras se graba el siguiente
    private fun cerrarTrozo() {
        detenerGrabadora()
        val archivo = archivoActual ?: return
        archivoActual = null
        pendientes.incrementAndGet()
        Thread {
            try {
                val texto = transcribir(archivo)
                if (texto.length > 3) reloj.post { Datos.transcripcion += "$texto " }
            } catch (e: Exception) {
            } finally {
                archivo.delete()
                pendientes.decrementAndGet()
            }
        }.start()
    }

    fun terminarConferencia() {
        Datos.enConferencia = false
        relojTraduccion.removeCallbacksAndMessages(null)
        cerrarTrozo()
        Thread {
            var intentos = 0
            while (pendientes.get() > 0 && intentos < 80) {
                Thread.sleep(500)
                intentos++
            }
            Thread.sleep(700)
            val texto = Datos.transcripcion.trim()
            if (texto.length < 20) {
                reloj.post { decir("No alcancé a oír la conferencia") }
                return@Thread
            }
            val resumen = try {
                chat("Resume en español, en máximo 6 puntos cortos, esta conferencia: ${texto.takeLast(12000)}")
            } catch (e: Exception) {
                "No pude resumirla, pero guardé todo lo que dijeron."
            }
            val fecha = SimpleDateFormat("d MMM yyyy, HH:mm", Locale("es", "MX")).format(Date())
            reloj.post {
                Datos.agregarNota(this, Nota(fecha, texto, resumen))
                decir("Conferencia guardada en Notas")
            }
        }.start()
    }

    override fun onDestroy() {
        instancia = null
        reloj.removeCallbacksAndMessages(null)
        salirDeTraduccion()
        oido?.destroy()
        silencio.release()
        sesion.release()
        voz?.shutdown()
        super.onDestroy()
    }
}