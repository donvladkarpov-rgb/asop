package ru.asop.audit.config

import org.slf4j.LoggerFactory
import org.springframework.dao.DataIntegrityViolationException
import org.springframework.http.HttpStatus
import org.springframework.http.ResponseEntity
import org.springframework.web.bind.annotation.ExceptionHandler
import org.springframework.web.bind.annotation.RestControllerAdvice

@RestControllerAdvice
class ExceptionHandler {
    private val log = LoggerFactory.getLogger(javaClass)

    @ExceptionHandler(IllegalArgumentException::class)
    fun handleIllegalArgument(e: IllegalArgumentException): ResponseEntity<String> {
        log.warn("Bad request: {}", e.message)
        return ResponseEntity.status(HttpStatus.BAD_REQUEST).body(e.message)
    }

    @ExceptionHandler(IllegalStateException::class)
    fun handleIllegalState(e: IllegalStateException): ResponseEntity<String> {
        log.warn("Bad request: {}", e.message)
        return ResponseEntity.status(HttpStatus.BAD_REQUEST).body(e.message)
    }

    @ExceptionHandler(DataIntegrityViolationException::class)
    fun handleDataIntegrity(e: DataIntegrityViolationException): ResponseEntity<String> {
        log.warn("Data integrity violation: {}", e.message)
        val message = when {
            e.message?.contains("uq_audit_service_code", ignoreCase = true) == true ->
                "Служба с таким кодом уже существует"
            e.message?.contains("chk_audit_service_issuer", ignoreCase = true) == true ->
                "Некорректное сочетание типа инициатора и стороны"
            else -> "Ошибка целостности данных"
        }
        return ResponseEntity.status(HttpStatus.BAD_REQUEST).body(message)
    }
}
