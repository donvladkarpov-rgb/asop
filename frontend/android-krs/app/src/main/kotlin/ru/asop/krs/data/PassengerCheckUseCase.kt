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
            return mkCheck(taskId, tripId, cardData, "MIFARE", "BLACKLIST", null, null)
        }

        // 2. Если на терминале уже была успешная валидация/оплата этой картой — берём её.
        val matched = payload.payments.find {
            it.cardId.equals(cardData.cardId, ignoreCase = true) && it.result == "OK"
        }
        if (matched != null) {
            return mkCheck(
                taskId, tripId, cardData,
                paymentType = matched.paymentType,
                result = if (matched.paymentType == "BENEFIT" && !isBenefitValid(payload, cardData.entityUuid)) "BENEFIT_EXPIRED" else "OK",
                amount = matched.amount,
                benefitId = matched.benefitId
            )
        }

        // 3. Льготная карта: userId из карты есть в snapshot льгот
        val benefit = cardData.entityUuid?.let { userId ->
            payload.benefitsSnapshot.find { it.userId.equals(userId, ignoreCase = true) }
        }
        if (benefit != null) {
            return mkCheck(taskId, tripId, cardData, "BENEFIT", "OK", null, benefit.benefitId)
        }

        // 4. МИФЕР: остаток поездок на карте
        return if (cardData.tripsLeft > 0) {
            mkCheck(taskId, tripId, cardData, "MIFARE", "OK", null, null)
        } else {
            mkCheck(taskId, tripId, cardData, "MIFARE", "NO_PAYMENT", null, null)
        }
    }

    private fun mkCheck(
        taskId: String,
        tripId: String,
        cardData: Vcm1CardData,
        paymentType: String,
        result: String,
        amount: Double?,
        benefitId: String?
    ): PassengerCheck {
        return PassengerCheck(
            taskId = taskId,
            tripId = tripId,
            cardId = cardData.cardId,
            uid = null,
            maskedPan = null,
            paymentType = paymentType,
            result = result,
            amount = amount,
            benefitId = benefitId,
            latitude = null,
            longitude = null
        )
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

    private fun isBenefitValid(payload: TripPayload, userId: String?): Boolean {
        if (userId == null) return false
        // MVP: льгота валидна, если userId присутствует в snapshot льгот.
        // TODO: проверить срок действия льготы.
        return payload.benefitsSnapshot.any { it.userId.equals(userId, ignoreCase = true) }
    }
}
