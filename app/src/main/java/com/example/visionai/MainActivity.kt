package com.example.visionai

import android.Manifest
import android.app.DatePickerDialog
import android.app.TimePickerDialog
import android.content.Context
import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import com.example.visionai.ui.theme.VisionAITheme
import com.tom_roush.pdfbox.android.PDFBoxResourceLoader
import com.tom_roush.pdfbox.pdmodel.PDDocument
import com.tom_roush.pdfbox.text.PDFTextStripper
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        requestPermissions(
            arrayOf(Manifest.permission.RECORD_AUDIO, "android.permission.POST_NOTIFICATIONS"), 1
        )
        Datos.cargar(this)
        // Arranca el servicio que atiende el botón de los audífonos
        startForegroundService(Intent(this, EscuchaService::class.java))
        setContent {
            VisionAITheme {
                Surface(modifier = Modifier.fillMaxSize()) { Pantalla() }
            }
        }
    }
}

@Composable
fun Pantalla() {
    var tab by remember { mutableStateOf(0) }
    val nombres = listOf("Asistente", "Conferencia", "Recordatorios", "Notas", "Leer")
    Column(modifier = Modifier.fillMaxSize().statusBarsPadding()) {
        ScrollableTabRow(selectedTabIndex = tab) {
            nombres.forEachIndexed { i, nombre ->
                Tab(selected = tab == i, onClick = { tab = i }, text = { Text(nombre) })
            }
        }
        when (tab) {
            0 -> Asistente()
            1 -> Conferencia()
            2 -> Recordatorios()
            3 -> Notas()
            else -> Leer()
        }
    }
}

@Composable
fun Asistente() {
    val ctx = LocalContext.current
    val ajustes = remember { ctx.getSharedPreferences("ajustes", Context.MODE_PRIVATE) }
    var clave by remember { mutableStateOf(ajustes.getString("clave", "") ?: "") }
    var pregunta by remember { mutableStateOf("") }
    Column(
        modifier = Modifier.padding(16.dp).verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(12.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Image(painterResource(R.drawable.portada), "Portada", Modifier.height(200.dp))
        OutlinedTextField(
            value = clave,
            onValueChange = {
                clave = it.trim()
                ajustes.edit().putString("clave", clave).apply()
            },
            label = { Text("Clave de la IA (solo una vez)") },
            visualTransformation = PasswordVisualTransformation(),
            singleLine = true
        )
        OutlinedTextField(
            value = pregunta,
            onValueChange = { pregunta = it },
            label = { Text("Escribe tu pregunta") }
        )
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Button(onClick = { EscuchaService.instancia?.atender(pregunta) }) { Text("Preguntar") }
            Button(onClick = { EscuchaService.instancia?.avisar() }) { Text("Hablar") }
        }
        Text("Escuché: " + Datos.ultimoTexto)
        Text(Datos.ultimaRespuesta)
    }
}

@Composable
fun Conferencia() {
    Column(modifier = Modifier.padding(16.dp)) {
        Button(
            onClick = { EscuchaService.instancia?.alternarConferencia() },
            modifier = Modifier.fillMaxWidth()
        ) {
            Text(if (Datos.enConferencia) "Terminar y guardar" else "Empezar conferencia")
        }
        Text(
            if (Datos.enConferencia) "Escuchando... el texto aparece cada unos 20 segundos" else "",
            modifier = Modifier.padding(top = 8.dp)
        )
        Text(
            Datos.transcripcion.ifEmpty { "Aquí verás lo que se va diciendo." },
            modifier = Modifier.padding(top = 8.dp).verticalScroll(rememberScrollState())
        )
    }
}

@Composable
fun Recordatorios() {
    val ctx = LocalContext.current
    val formato = remember { SimpleDateFormat("EEE d MMM, HH:mm", Locale("es", "MX")) }
    val lista = Datos.recordatorios
        .filter { it.momento > System.currentTimeMillis() }
        .sortedBy { it.momento }
    var tarea by remember { mutableStateOf("") }
    var elegido by remember { mutableStateOf(0L) }
    var mensaje by remember { mutableStateOf("") }
    LazyColumn(modifier = Modifier.padding(16.dp)) {
        // Formulario para anotar un recordatorio a mano
        item {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(
                    value = tarea,
                    onValueChange = { tarea = it },
                    label = { Text("¿Qué quieres recordar?") }
                )
                Button(onClick = {
                    val hoy = Calendar.getInstance()
                    DatePickerDialog(ctx, { _, anio, mes, dia ->
                        TimePickerDialog(ctx, { _, hora, minuto ->
                            val c = Calendar.getInstance()
                            c.set(anio, mes, dia, hora, minuto, 0)
                            c.set(Calendar.MILLISECOND, 0)
                            elegido = c.timeInMillis
                        }, hoy.get(Calendar.HOUR_OF_DAY), hoy.get(Calendar.MINUTE), true).show()
                    }, hoy.get(Calendar.YEAR), hoy.get(Calendar.MONTH), hoy.get(Calendar.DAY_OF_MONTH)).show()
                }) {
                    Text(if (elegido == 0L) "Elegir día y hora" else formato.format(Date(elegido)))
                }
                Button(onClick = {
                    val espera = elegido - System.currentTimeMillis()
                    if (tarea.isNotBlank() && elegido > 0 && espera > 0) {
                        mensaje = try {
                            Datos.programar(ctx, tarea.trim(), espera)
                            tarea = ""
                            elegido = 0L
                            "Recordatorio guardado"
                        } catch (e: Exception) {
                            "No se pudo guardar: " + e.toString()
                        }
                    } else {
                        mensaje = "Escribe qué recordar y elige una hora que no haya pasado"
                    }
                }) { Text("Guardar recordatorio") }
                if (mensaje.isNotEmpty()) Text(mensaje)
            }
        }
        if (lista.isEmpty()) item { Text("No tienes recordatorios pendientes.") }
        items(lista) { r ->
            Row(
                modifier = Modifier.fillMaxWidth().padding(vertical = 8.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(r.tarea, fontWeight = FontWeight.Bold)
                    Text(formato.format(Date(r.momento)))
                }
                TextButton(onClick = { Datos.borrarRecordatorio(ctx, r.id) }) { Text("Borrar") }
            }
        }
    }
}

@Composable
fun Notas() {
    val ctx = LocalContext.current
    LazyColumn(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
        if (Datos.notas.isEmpty()) item { Text("Aquí se guardarán tus conferencias.") }
        items(Datos.notas) { nota ->
            var completo by remember { mutableStateOf(false) }
            Column {
                Text(nota.fecha, fontWeight = FontWeight.Bold)
                Text(nota.resumen)
                if (completo) Text(nota.texto, modifier = Modifier.padding(top = 8.dp))
                Row {
                    TextButton(onClick = { completo = !completo }) {
                        Text(if (completo) "Ocultar" else "Ver todo lo que dijeron")
                    }
                    TextButton(onClick = { Datos.borrarNota(ctx, nota) }) { Text("Borrar") }
                }
            }
        }
    }
}

@Composable
fun Leer() {
    val ctx = LocalContext.current
    var texto by remember { mutableStateOf("") }
    var nombre by remember { mutableStateOf("") }
    var pregunta by remember { mutableStateOf("") }
    val elegir = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) {
            nombre = uri.lastPathSegment ?: "archivo"
            val esPdf = ctx.contentResolver.getType(uri) == "application/pdf"
            texto = "Leyendo el archivo..."
            // Se lee en otro hilo porque un PDF grande tarda
            Thread {
                val resultado = try {
                    if (esPdf) {
                        PDFBoxResourceLoader.init(ctx.applicationContext)
                        ctx.contentResolver.openInputStream(uri)?.use { flujo ->
                            val documento = PDDocument.load(flujo)
                            val contenido = PDFTextStripper().getText(documento)
                            documento.close()
                            contenido
                        } ?: ""
                    } else {
                        ctx.contentResolver.openInputStream(uri)?.bufferedReader()?.use { it.readText() } ?: ""
                    }
                } catch (e: Exception) {
                    "No pude abrir el archivo"
                }
                texto = if (resultado.isBlank()) {
                    "No encontré texto. Si el PDF es de imágenes o escaneado, no se puede leer."
                } else resultado
            }.start()
        }
    }
    Column(
        modifier = Modifier.padding(16.dp).verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Button(onClick = { elegir.launch(arrayOf("text/*", "application/pdf")) }) { Text("Elegir archivo (texto o PDF)") }
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Button(
                onClick = { EscuchaService.instancia?.leer(texto) },
                enabled = texto.isNotBlank()
            ) { Text("Leer") }
            Button(onClick = { EscuchaService.instancia?.detenerLectura() }) { Text("Detener") }
        }
        OutlinedTextField(
            value = pregunta,
            onValueChange = { pregunta = it },
            label = { Text("Escribe tu pregunta (o déjalo vacío para hablar)") }
        )
        Button(
            onClick = {
                Datos.textoActivo = texto
                if (pregunta.isNotBlank()) {
                    EscuchaService.instancia?.preguntarSobreTexto(texto, pregunta)
                } else {
                    Datos.preguntaSobreTexto = true
                    EscuchaService.instancia?.avisar()
                }
            },
            enabled = texto.isNotBlank()
        ) { Text("Preguntar sobre el texto") }
        Text(Datos.ultimaRespuesta, fontWeight = FontWeight.Bold)
        Text(nombre, fontWeight = FontWeight.Bold)
        Text(texto.take(3000))
    }
}