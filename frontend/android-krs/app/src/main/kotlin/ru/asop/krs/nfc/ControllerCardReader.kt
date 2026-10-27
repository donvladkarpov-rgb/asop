package ru.asop.krs.nfc

import android.nfc.Tag
import android.util.Log
import ru.asop.krs.data.ControllerIdentity
import ru.asop.nfc.Vcm1CardAuth

/**
 * Чтение карты КРС-контролёра (VCM1) для получения identity перед handover.
 * DESFire и российская карта Микрон — отдельные будущие промпты.
 */
class ControllerCardReader {

    companion object {
        const val TAG = "ControllerCardReader"
    }

    fun readControllerCard(tag: Tag, asopKeyMaterial: List<ByteArray>): ControllerIdentity? {
        val keys = Vcm1CardAuth.splitKeyMaterial(asopKeyMaterial)
        return when (val outcome = Vcm1CardAuth.read(tag, keys)) {
            is Vcm1CardAuth.Outcome.Ok -> {
                val identity = outcome.identity
                val entity = identity.entity
                if (entity == null) {
                    Log.w(TAG, "Controller card has no entity")
                    null
                } else {
                    ControllerIdentity(
                        userId = entity.id.toString(),
                        cardId = identity.cardId.toString()
                    )
                }
            }
            is Vcm1CardAuth.Outcome.Failed -> {
                Log.w(TAG, "Controller card read failed: ${outcome.status} ${outcome.details}")
                null
            }
        }
    }
}
