package com.example.visionai

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent

// Se activa cuando llega la hora de un recordatorio, aunque la app esté cerrada
class RecordatorioReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val tarea = intent.getStringExtra("tarea") ?: "Recordatorio"
        val manager = context.getSystemService(NotificationManager::class.java)
        manager.createNotificationChannel(
            NotificationChannel("recordatorios", "Recordatorios", NotificationManager.IMPORTANCE_HIGH)
        )
        val aviso = Notification.Builder(context, "recordatorios")
            .setContentTitle("Recordatorio")
            .setContentText(tarea)
            .setSmallIcon(android.R.drawable.ic_popup_reminder)
            .setAutoCancel(true)
            .build()
        manager.notify(System.currentTimeMillis().toInt(), aviso)
    }
}