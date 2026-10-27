package ru.asop.krs.nfc

import android.nfc.Tag
import android.util.Log
import ru.asop.krs.data.Vcm1CardData
import ru.asop.nfc.Vcm1CardAuth

/**
 * Чтение пассажирских VCM1-карт в KRS-приложении.
 * DESFire и российская карта Микрон — отдельные будущие промпты.
 */
class PassengerCardReader {

    companion object {
        const val TAG = "PassengerCardReader"
    }

    fun readVcm1(tag: Tag, asopKeyMaterial: List<ByteArray>): Vcm1CardData? {
        val keys = Vcm1CardAuth.splitKeyMaterial(asopKeyMaterial)
        return when (val outcome = Vcm1CardAuth.read(tag, keys)) {
            is Vcm1CardAuth.Outcome.Ok -> {
                val identity = outcome.identity
                Vcm1CardData(
                    cardId = identity.cardId.toString(),
                    entityUuid = identity.entity?.id?.toString(),
                    tripsLeft = identity.tripsLeft,
                    bitmask = identity.bitmask
                )
            }
            is Vcm1CardAuth.Outcome.Failed -> {
                Log.w(TAG, "VCM1 read failed: ${outcome.status} ${outcome.details}")
                null
            }
        }
    }
}
