package co.nilin.opex.otp.app.service

import co.nilin.opex.common.OpexError
import co.nilin.opex.otp.app.model.TOTP
import co.nilin.opex.otp.app.model.TOTPQueryResponse
import co.nilin.opex.otp.app.repository.TOTPConfigRepository
import co.nilin.opex.otp.app.repository.TOTPRepository
import dev.samstevens.totp.code.DefaultCodeGenerator
import dev.samstevens.totp.code.HashingAlgorithm
import dev.samstevens.totp.qr.QrData
import dev.samstevens.totp.secret.DefaultSecretGenerator
import dev.samstevens.totp.time.SystemTimeProvider
import org.springframework.stereotype.Service

@Service
class TOTPService(
    private val repository: TOTPRepository,
    private val configRepository: TOTPConfigRepository
) {

    suspend fun setupTOTP(userId: String, label: String? = null): String {
        val config = configRepository.findOne()
        repository.findByUserId(userId)?.let { throw OpexError.TOTPAlreadyRegistered.exception() }
        val secret = generateSecret()
        val uri = generateUri(userId, config.issuer, secret, label)
        repository.save(TOTP(userId, secret, label))
        return uri
    }

    suspend fun verifyAndMarkActivated(userId: String, code: String) {
        val totp = repository.findByUserId(userId) ?: throw OpexError.TOTPNotFound.exception()
        if (totp.isActivated || !totp.isEnabled) throw OpexError.TOTPAlreadyRegistered.exception()
        val step = matchingStep(totp.secret, code) ?: throw OpexError.InvalidTOTPCode.exception()
        if (repository.markActivated(totp.id!!, step) == null) throw OpexError.TOTPAlreadyRegistered.exception()
    }

    suspend fun verifyTOTP(userId: String, code: String): Boolean {
        val totp = repository.findByUserId(userId) ?: throw OpexError.TOTPNotFound.exception()
        if (!totp.isActivated || !totp.isEnabled) throw OpexError.TOTPSetupIncomplete.exception()
        val step = matchingStep(totp.secret, code) ?: return false
        return repository.consumeStep(totp.id!!, step) != null
    }

    suspend fun removeTOTP(userId: String, code: String) {
        val totp = repository.findByUserId(userId) ?: throw OpexError.TOTPNotFound.exception()
        if (totp.isActivated && !verifyTOTP(userId, code)) throw OpexError.InvalidTOTPCode.exception()
        repository.deleteById(totp.id!!)
    }

    suspend fun findTOTP(userId: String, includeUri: Boolean = true): TOTPQueryResponse {
        val totp = repository.findByUserId(userId)
        val generatedUri = totp?.secret
            ?.takeIf { includeUri && it.isNotBlank() }
            ?.let { secret -> generateUri(userId, configRepository.findOne().issuer, secret, totp.label) }
            ?: ""
        return TOTPQueryResponse(
            userId = totp?.userId ?: userId,
            isEnabled = totp?.isEnabled ?: false,
            isActivated = totp?.isActivated ?: false,
            uri = generatedUri,
            label = totp?.label
        )
    }

    private suspend fun generateSecret(): String {
        val config = configRepository.findOne()
        val generator = DefaultSecretGenerator(config.secretChars)
        return generator.generate()
    }

    private fun generateUri(userId: String, issuer: String, secret: String, label: String? = null): String {
        val data = QrData.Builder()
            .label(label ?: userId)
            .secret(secret)
            .issuer(issuer)
            .algorithm(HashingAlgorithm.SHA1)
            .digits(6)
            .period(30)
            .build()
        return data.uri
    }

    private fun matchingStep(secret: String, code: String): Long? {
        val generator = DefaultCodeGenerator(HashingAlgorithm.SHA1, 6)
        val now = SystemTimeProvider().time / 30
        return (now - 1..now + 1).firstOrNull { generator.generate(secret, it) == code.trim() }
    }
}