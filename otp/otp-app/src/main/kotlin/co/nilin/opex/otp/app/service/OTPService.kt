package co.nilin.opex.otp.app.service

import co.nilin.opex.common.OpexError
import co.nilin.opex.common.utils.LoggerDelegate
import co.nilin.opex.otp.app.data.OTPCode
import co.nilin.opex.otp.app.data.OTPReceiver
import co.nilin.opex.otp.app.data.OTPResult
import co.nilin.opex.otp.app.data.OTPResultType
import co.nilin.opex.otp.app.model.OTP
import co.nilin.opex.otp.app.model.OTPConfig
import co.nilin.opex.otp.app.model.OTPType
import co.nilin.opex.otp.app.repository.OTPConfigRepository
import co.nilin.opex.otp.app.repository.OTPRepository
import co.nilin.opex.otp.app.service.message.MessageManager
import kotlinx.coroutines.reactor.awaitSingleOrNull
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder
import org.springframework.stereotype.Service
import java.time.LocalDateTime
import java.util.*
import java.security.SecureRandom

@Service
class OTPService(
    private val repository: OTPRepository,
    private val configRepository: OTPConfigRepository,
    private val messageManager: MessageManager,
    private val encoder: BCryptPasswordEncoder
) {

    private val logger by LoggerDelegate()
    private val random = SecureRandom()

    suspend fun requestOTP(receiver: String, type: OTPType, userId: String, action: String?): String {
        val scope = action ?: "UNSPECIFIED"
        val active = if (scope.startsWith("WITHDRAW_SETTINGS:")) {
            repository.findActiveWithdrawSettingsOtp(userId, type, receiver)
        } else {
            repository.findScoped(userId, type, scope, receiver)
        }
        checkActiveOTP(active)
        val config = getConfig(type)
        val code = generateCode(config.charCount, config.includeAlphabetChars)
        messageManager.sendMessage(config, type, code, receiver)
        storeOTP(receiver, type, code, config, userId, scope)
        return code
    }

    suspend fun requestCompositeOTP(receivers: Set<OTPReceiver>, userId: String, action: String?): String {
        val type = OTPType.COMPOSITE
        val mainConfig = getConfig(type)
        val receiver = receivers.joinToString(",") { it.receiver }
        checkActiveOTP(repository.findActiveComposite(userId, receiver))

        val compositeCode = StringBuilder()
        receivers.forEach {
            val config = getConfig(it.type)
            val code = generateCode(config.charCount, config.includeAlphabetChars)
            messageManager.sendMessage(config, type, code, receiver)
            compositeCode.append(code)
        }

        storeOTP(receiver, type, compositeCode.toString(), mainConfig, userId, action ?: "UNSPECIFIED")
        return compositeCode.toString()
    }

    private suspend fun storeOTP(
        receiver: String,
        type: OTPType,
        code: String,
        config: OTPConfig,
        userId: String,
        action: String
    ): String {
        val expireTime = LocalDateTime.now().plusSeconds(config.expireTimeSeconds.toLong())
        val newOtp = OTP(
            code.encode(),
            receiver,
            userId,
            action,
            UUID.randomUUID().toString(),
            type,
            expireTime,
        )

        logger.debug("OTP generated. tracingCode={}", newOtp.tracingCode)
        return repository.save(newOtp).tracingCode
    }

    private suspend fun checkActiveOTP(otp: OTP?) {
        if (otp == null) return
        if (!otp.isExpired()) throw OpexError.OTPAlreadyRequested.exception()
        repository.markInactive(otp.id!!)
    }

    private suspend fun getConfig(type: OTPType): OTPConfig {
        return configRepository.findById(type).awaitSingleOrNull()?.apply {
            if (!isEnabled)
                throw OpexError.OTPDisabled.exception()
        } ?: throw OpexError.OTPConfigNotFound.exception()
    }

    suspend fun verifyOTP(
        code: String, userId: String, type: OTPType, action: String?, receiver: String?
    ): OTPResult {
        val otp = when {
            action != null && receiver != null -> repository.findScoped(userId, type, action, receiver)
            action == null && receiver == null -> repository.findScoped(userId, type, "UNSPECIFIED", userId)
            else -> null
        }
        val verifyOtpResponse = verifyOtp(code, otp, userId)

        val tracingCode = if (verifyOtpResponse.type == OTPResultType.VALID) otp?.tracingCode else null
        return OTPResult(verifyOtpResponse.result, verifyOtpResponse.type, tracingCode)
    }

    suspend fun verifyCompositeOTP(codes: Set<OTPCode>, userId: String): OTPResult {
        val otp = repository.findActiveComposite(userId)
            ?: return OTPResult(false, OTPResultType.INVALID)

        if (otp.type != OTPType.COMPOSITE)
            throw OpexError.BadRequest.exception()

        val code = reconstructCode(codes)
        val result = verifyOtp(code, otp, userId)

        return if (result.type == OTPResultType.VALID) {
            result.copy(tracingCode = otp.tracingCode)
        } else {
            result.copy(tracingCode = null)
        }
    }

    @Deprecated("Use userId instead")
    suspend fun verifyOTP(code: String, userId: String, tracingCode: String?): OTPResult {
        val otp = tracingCode?.let { repository.findByTracingCode(it) }
            ?: return OTPResult(false, OTPResultType.INVALID)

        val result = verifyOtp(code, otp, userId)
        return if (result.type == OTPResultType.VALID) {
            result.copy(tracingCode = otp.tracingCode)
        } else {
            result.copy(tracingCode = null)
        }
    }

    @Deprecated("Use userId instead")
    suspend fun verifyCompositeOTP(codes: Set<OTPCode>, userId: String, tracingCode: String?): OTPResult {
        val otp = tracingCode?.let { repository.findByTracingCode(it) }
            ?: return OTPResult(false, OTPResultType.INVALID)

        if (otp.type != OTPType.COMPOSITE)
            throw OpexError.BadRequest.exception()

        val code = reconstructCode(codes)
        val result = verifyOtp(code, otp, userId)

        return if (result.type == OTPResultType.VALID) {
            result.copy(tracingCode = otp.tracingCode)
        } else {
            result.copy(tracingCode = null)
        }
    }

    private suspend fun reconstructCode(codes: Set<OTPCode>): String {
        return codes.sortedBy { it.type.compositeOrder }.joinToString("") { it.code }
    }

    private suspend fun verifyOtp(code: String, otp: OTP?, userId: String): OTPResult {
        if (otp == null) {
            logger.warn("OTP not found")
            return OTPResult(false, OTPResultType.INVALID)
        }

        if (otp.userId != userId) {
            logger.warn("OTP userId mismatch: expected=${otp.userId}, actual=$userId")
            return OTPResult(false, OTPResultType.INVALID)
        }

        if (otp.isExpired()) {
            logger.warn("OTP expired. tracingCode=${otp.tracingCode}")
            return OTPResult(false, OTPResultType.EXPIRED)
        }

        if (!encoder.matches(code, otp.code)) {
            logger.warn("OTP incorrect. tracingCode=${otp.tracingCode}")
            return OTPResult(false, OTPResultType.INCORRECT)
        }

        repository.markVerified(otp.id!!) ?: return OTPResult(false, OTPResultType.INVALID)
        logger.info("OTP verified successfully. tracingCode=${otp.tracingCode}")

        return OTPResult(true, OTPResultType.VALID)
    }

    private fun generateCode(length: Int, includeAlpha: Boolean): String {
        val chars = if (includeAlpha) ('A'..'Z') + ('a'..'z') + ('0'..'9') else ('0'..'9').toList()
        return (1..length).map { chars[random.nextInt(chars.size)] }.joinToString("")
    }

    private fun String.encode(): String {
        return encoder.encode(this)
    }
}