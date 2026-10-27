package ru.asop.krs.data

import ru.asop.krs.data.PaymentInfo
import ru.asop.krs.data.TripPayload
import ru.asop.krs.data.Vcm1CardData

/**
 * Бизнес-логика offline-проверки пассажира в KRS-app.
 * Промпт 020.1: VCM1-only, без DESFire/Микрон.
 */
class PassengerCheckUseCase {

    fun checkVcm1(
        taskId: String,
        tripId: String,
        payload: TripPayload,
        cardData: Vcm1CardData
    ): PassengerCheck {
        // 1. Чёрный список
        if (isBlacklisted(payload, cardData.cardId, null)) {
            return PassengerCheck(
                taskId = taskId,
                tripId = tripId,
                cardId = cardData.cardId,
                uid = null,
                maskedPan = null,
                paymentType = "MIFARE",
                result = "BLACKLIST",
                amount = null,
                benefitId = null,
                latitude = null,
                longitude = null
            )
        }

        // 2. Проверка поездок на карте
        return if (cardData.tripsLeft > 0) {
            PassengerCheck(
                taskId = taskId,
                tripId = tripId,
                cardId = cardData.cardId,
                uid = null,
                maskedPan = null,
                paymentType = "MIFARE",
                result = "OK",
                amount = null,
                benefitId = null,
                latitude = null,
                longitude = null
            )
        } else {
            PassengerCheck(
                taskId = taskId,
                tripId = tripId,
                cardId = cardData.cardId,
                uid = null,
                maskedPan = null,
                paymentType = "MIFARE",
                result = "NO_PAYMENT",
                amount = null,
                benefitId = null,
                latitude = null,
                longitude = null
            )
        }
    }

    fun checkByCardIdOrUid(
        taskId: String,
        tripId: String,
        payload: TripPayload,
        cardId: String?,
        uid: String?,
        maskedPan: String?
    ): PassengerCheck {
        if (isBlacklisted(payload, cardId, uid)) {
            return PassengerCheck(
                taskId = taskId,
                tripId = tripId,
                cardId = cardId,
                uid = uid,
                maskedPan = maskedPan,
                paymentType = "UNKNOWN",
                result = "BLACKLIST",
                amount = null,
                benefitId = null,
                latitude = null,
                longitude = null
            )
        }

        val matched = payload.payments.find {
            (cardId != null && it.cardId.equals(cardId, ignoreCase = true)) ||
            (uid != null && it.uid.equals(uid, ignoreCase = true)) ||
            (maskedPan != null && it.maskedPan.equals(maskedPan, ignoreCase = true))
        }

        return if (matched != null && matched.result == "OK") {
            val benefitOk = if (matched.benefitId != null) {
                isBenefitValid(payload, matched.cardId)
            } else true

            PassengerCheck(
                taskId = taskId,
                tripId = tripId,
                cardId = matched.cardId,
                uid = matched.uid,
                maskedPan = matched.maskedPan,
                paymentType = matched.paymentType,
                result = if (benefitOk) "OK" else "BENEFIT_EXPIRED",
                amount = matched.amount,
                benefitId = matched.benefitId,
                latitude = null,
                longitude = null
            )
        } else {
            PassengerCheck(
                taskId = taskId,
                tripId = tripId,
                cardId = cardId,
                uid = uid,
                maskedPan = maskedPan,
                paymentType = matched?.paymentType ?: "UNKNOWN",
                result = "NO_PAYMENT",
                amount = matched?.amount,
                benefitId = matched?.benefitId,
                latitude = null,
                longitude = null
            )
        }
    }

    private fun isBlacklisted(payload: TripPayload, cardId: String?, uid: String?): Boolean {
        return payload.blacklistsSnapshot.any {
            (cardId != null && it.cardId.equals(cardId, ignoreCase = true)) ||
            (uid != null && it.uid.equals(uid, ignoreCase = true))
        }
    }

    private fun isBenefitValid(payload: TripPayload, cardId: String?): Boolean {
        if (cardId == null) return true
        // MVP: если benefitId есть в payment, считаем льготу валидной.
        // TODO: проверить срок действия льготы из benefitsSnapshot.
        return true
    }
}
