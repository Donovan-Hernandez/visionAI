package com.example.visionai

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import org.json.JSONArray
import org.json.JSONObject

data class Recordatorio(val id: Int, val tarea: String, val momento: Long)
data class Nota(val fecha: String, val texto: String, val resumen: String)

// Datos compartidos entre la pantalla y el servicio
object Datos {
    var transcripcion by mutableStateOf("")
    var enConferencia by mutableStateOf(false)
    var ultimaRespuesta by mutableStateOf("")
    var ultimoTexto by mutableStateOf("")
    var textoActivo = ""
    var preguntaSobreTexto = false
    var recordatorios by mutableStateOf(listOf<Recordatorio>())
    var notas by mutableStateOf(listOf<Nota>())

    private fun prefs(c: Context) = c.getSharedPreferences("datos", Context.MODE_PRIVATE)

    fun cargar(c: Context) {
        val r = JSONArray(prefs(c).getString("recordatorios", "[]"))
        recordatorios = (0 until r.length()).map {
            val o = r.getJSONObject(it)
            Recordatorio(o.getInt("id"), o.getString("tarea"), o.getLong("momento"))
        }.filter { it.momento > System.currentTimeMillis() }
        val n = JSONArray(prefs(c).getString("notas", "[]"))
        notas = (0 until n.length()).map {
            val o = n.getJSONObject(it)
            Nota(o.getString("fecha"), o.getString("texto"), o.getString("resumen"))
        }
    }

    private fun guardar(c: Context) {
        val r = JSONArray()
        recordatorios.forEach { r.put(JSONObject().put("id", it.id).put("tarea", it.tarea).put("momento", it.momento)) }
        val n = JSONArray()
        notas.forEach { n.put(JSONObject().put("fecha", it.fecha).put("texto", it.texto).put("resumen", it.resumen)) }
        prefs(c).edit().putString("recordatorios", r.toString()).putString("notas", n.toString()).apply()
    }

    private fun alarma(c: Context, id: Int, tarea: String, extra: Int): PendingIntent? =
        PendingIntent.getBroadcast(
            c, id, Intent(c, RecordatorioReceiver::class.java).putExtra("tarea", tarea),
            PendingIntent.FLAG_IMMUTABLE or extra
        )

    // Crea la alarma del sistema y la apunta en la lista
    fun programar(c: Context, tarea: String, espera: Long) {
        val id = (System.currentTimeMillis() % 1_000_000).toInt()
        val momento = System.currentTimeMillis() + espera
        val abrir = PendingIntent.getActivity(c, 0, Intent(c, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE)
        val alarmas = c.getSystemService(AlarmManager::class.java)
        val pendiente = alarma(c, id, tarea, PendingIntent.FLAG_UPDATE_CURRENT)!!
        try {
            alarmas.setAlarmClock(AlarmManager.AlarmClockInfo(momento, abrir), pendiente)
        } catch (e: SecurityException) {
            // Si Android no deja alarma exacta, usa una aproximada (puede tardar unos minutos)
            alarmas.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, momento, pendiente)
        }
        recordatorios = recordatorios + Recordatorio(id, tarea, momento)
        guardar(c)
    }

    fun borrarRecordatorio(c: Context, id: Int) {
        alarma(c, id, "", PendingIntent.FLAG_NO_CREATE)?.let {
            c.getSystemService(AlarmManager::class.java).cancel(it)
        }
        recordatorios = recordatorios.filter { it.id != id }
        guardar(c)
    }

    fun agregarNota(c: Context, nota: Nota) {
        notas = listOf(nota) + notas
        guardar(c)
    }

    fun borrarNota(c: Context, nota: Nota) {
        notas = notas - nota
        guardar(c)
    }
}