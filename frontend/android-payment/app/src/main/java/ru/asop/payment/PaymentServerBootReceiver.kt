package ru.asop.payment

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.util.Log
import ru.asop.payment.core.LocalPaymentServer
import ru.asop.payment.service.PaymentServerService

/**
 * Внешний триггер для подъёма фонового сервера без UI.
 * Дистрибьютор/терминал шлют broadcast вместо старта Activity.
 */
class PaymentServerBootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        Log.i("PaymentBoot", "boot broadcast received")
        LocalPaymentServer.get(context).start()
        PaymentServerService.start(context)
    }
}
