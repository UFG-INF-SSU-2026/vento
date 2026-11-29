package com.vento.despensa

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat

/** Shows the "time to buy" notification when the user arrives at the market with items running out. */
class Notifier(private val context: Context) {

    fun showShoppingAlert(itemCount: Int, mostUrgent: String?) {
        if (Build.VERSION.SDK_INT >= 33 &&
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) return
        val manager = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        manager.createNotificationChannel(
            NotificationChannel(CHANNEL, "Lista de compras", NotificationManager.IMPORTANCE_DEFAULT))
        val text = if (itemCount == 1) "1 item acabando: $mostUrgent" else "$itemCount itens acabando. Mais urgente: $mostUrgent"
        manager.notify(1, NotificationCompat.Builder(context, CHANNEL)
            .setSmallIcon(R.drawable.ic_launcher)
            .setContentTitle("Você está no mercado")
            .setContentText(text)
            .setAutoCancel(true)
            .build())
    }

    private companion object {
        const val CHANNEL = "compras"
    }
}
