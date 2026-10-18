package ru.asop.payment

import android.app.Activity
import android.os.Bundle
import ru.asop.payment.core.LocalPaymentServer
import ru.asop.payment.service.PaymentServerService

/**
 * Невидимая точка входа для дистрибьютора/терминала.
 * Поднимает фоновый сервер app-payment без показа UI.
 */
class TransparentBootstrapActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        LocalPaymentServer.get(this).start()
        PaymentServerService.start(this)
        finish()
    }
}
