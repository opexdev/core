package co.nilin.opex.common

import co.nilin.opex.utility.error.data.ErrorRep
import co.nilin.opex.utility.error.data.OpexException
import org.springframework.http.HttpStatus

enum class OpexError(val code: Int, val message: String?, val status: HttpStatus) : ErrorRep {

    // Code 1000: general
    Error(1000, "Generic error", HttpStatus.INTERNAL_SERVER_ERROR),
    InternalServerError(1001, "Internal server error", HttpStatus.INTERNAL_SERVER_ERROR),
    BadRequest(1002, "Bad request", HttpStatus.BAD_REQUEST),
    UnAuthorized(1003, "Unauthorized", HttpStatus.UNAUTHORIZED),
    Forbidden(1004, "Forbidden", HttpStatus.FORBIDDEN),
    NotFound(1005, "Not found", HttpStatus.NOT_FOUND),
    ServiceUnavailable(1006, null, HttpStatus.SERVICE_UNAVAILABLE),
    InvalidRequestParam(1020, "Parameter '%s' is either missing or invalid", HttpStatus.BAD_REQUEST),
    InvalidRequestBody(1021, "Request body is invalid", HttpStatus.BAD_REQUEST),
    NoRecordFound(1022, "No record found for this service", HttpStatus.NOT_FOUND),
    ServiceDeprecated(1023, "Service deprecated", HttpStatus.SERVICE_UNAVAILABLE),
    RateLimit(1024, null, HttpStatus.TOO_MANY_REQUESTS),
    InvalidSignature(1025, null, HttpStatus.BAD_REQUEST),
    InvalidTime(1026, null, HttpStatus.BAD_REQUEST),


    // code 2000: accountant
    InvalidPair(2001, "%s is not available", HttpStatus.BAD_REQUEST),
    InvalidPairFee(2002, "%s fee is not available", HttpStatus.BAD_REQUEST),
    PairFeeNotFound(2003, "No fee for requested pair found", HttpStatus.NOT_FOUND),
    FeeConfigAlreadyExists(2004, "Fee config already exists", HttpStatus.CONFLICT),
    FeeConfigNotFound(2005, "Fee config not found", HttpStatus.NOT_FOUND),
    WithdrawAmountExceeds(2006, "The requested withdraw amount exceeds your daily limit", HttpStatus.BAD_REQUEST),
    WithdrawLimitConfigNotFound(2007, "Withdraw limit config not found", HttpStatus.NOT_FOUND),
    // code 3000: matching-engine

    // code 4000: matching-gateway
    SubmitOrderForbiddenByAccountant(4001, null, HttpStatus.BAD_REQUEST),
    InvalidOrderType(4002, "Invalid order type", HttpStatus.BAD_REQUEST),
    InvalidQuantity(4003, "Invalid quantity", HttpStatus.BAD_REQUEST),

    // code 5000: user-management
    EmailAlreadyVerified(5001, "Email is already verified", HttpStatus.BAD_REQUEST),
    GroupNotFound(5002, "Group not found", HttpStatus.NOT_FOUND),
    OTPAlreadyEnabled(5003, "2FA/OTP already configured", HttpStatus.BAD_REQUEST),
    UserNotFound(5004, "User not found", HttpStatus.NOT_FOUND),
    InvalidOTP(5005, "Invalid OTP", HttpStatus.FORBIDDEN),
    OTPRequired(5006, "OTP Required", HttpStatus.BAD_REQUEST),
    AlreadyInKYC(5007, "KYC flow for this user has executed", HttpStatus.BAD_REQUEST),
    UserKYCBlocked(5008, "User is blocked from KYC", HttpStatus.BAD_REQUEST),
    InvalidPassword(5009, "Password is not valid", HttpStatus.BAD_REQUEST),
    LoginIsLimited(5010, "Your email is not in whitelist", HttpStatus.BAD_REQUEST),
    RegisterIsLimited(5011, "Your email is not in whitelist", HttpStatus.BAD_REQUEST),
    GmailNotFoundInToken(5012, "Email not found in Google token", HttpStatus.NOT_FOUND),
    UserIDNotFoundInToken(5013, "Google user ID (sub) not found in token", HttpStatus.NOT_FOUND),
    InvalidUsername(5014, "Invalid username", HttpStatus.BAD_REQUEST),
    InvalidUserCredentials(5015, "Invalid user credentials", HttpStatus.BAD_REQUEST),
    InvalidRegisterToken(5016, "Invalid register token", HttpStatus.BAD_REQUEST),
    ExpiredOTP(5017, "OTP is expired", HttpStatus.BAD_REQUEST),
    InvalidToken(5018, "Invalid token", HttpStatus.BAD_REQUEST),
    InternalIdGenerateFailed(5019, "Internal id generate failed", HttpStatus.INTERNAL_SERVER_ERROR),
    CaptchaRequired(5020, "Captcha required", HttpStatus.BAD_REQUEST),
    UsernameOrPasswordIsIncorrect(5021, "Username or password is incorrect", HttpStatus.BAD_REQUEST),
    UserAlreadyExists(5022, "User is already registered", HttpStatus.BAD_REQUEST),
    PasswordChangeRequired(5023, "Password must be changed before continuing", HttpStatus.FORBIDDEN),
    PasswordChangeNotRequired(5024, "This user is not required to change their password", HttpStatus.FORBIDDEN),
    TokenOutdated(5025, "Access changed since this token was issued; refresh or renew it", HttpStatus.UNAUTHORIZED),
    TokenNotOutdated(5026, "Token is up to date; renew is only for outdated tokens", HttpStatus.BAD_REQUEST),
    PermissionDenied(5027, "You do not have permission to perform this action", HttpStatus.FORBIDDEN),

    // code 6000: wallet
    WalletOwnerNotFound(6001, null, HttpStatus.NOT_FOUND),
    WalletNotFound(6002, null, HttpStatus.NOT_FOUND),
    CurrencyNotFound(6003, null, HttpStatus.NOT_FOUND),
    InvalidCashOutUsage(6004, "Use withdraw services", HttpStatus.BAD_REQUEST),
    WithdrawNotFound(6005, "No matching withdraw request", HttpStatus.NOT_FOUND),
    NOT_EXCHANGEABLE_CURRENCIES(6006, "These two currencies can't be exchanged", HttpStatus.NOT_FOUND),
    CurrencyIsExist(6007, null, HttpStatus.BAD_REQUEST),
    PairIsExist(6008, null, HttpStatus.BAD_REQUEST),
    ForbiddenPair(6009, null, HttpStatus.BAD_REQUEST),
    InvalidRate(6010, null, HttpStatus.BAD_REQUEST),
    PairNotFound(6011, null, HttpStatus.BAD_REQUEST),
    SourceIsEqualDest(6012, null, HttpStatus.BAD_REQUEST),
    AtLeastNeedOneTransitiveSymbol(6013, null, HttpStatus.BAD_REQUEST),
    CurrencyIsDisable(6014, null, HttpStatus.BAD_REQUEST),
    CurrencyIsTransitiveAndDisablingIsImpossible(6015, null, HttpStatus.BAD_REQUEST),
    InvalidReserveNumber(6016, null, HttpStatus.BAD_REQUEST),
    CurrentSystemAssetsAreNotEnough(6017, null, HttpStatus.INTERNAL_SERVER_ERROR),
    NotEnoughBalance(6018, null, HttpStatus.BAD_REQUEST),
    WithdrawNotAllowed(6019, null, HttpStatus.BAD_REQUEST),
    DepositLimitExceeded(6020, "Deposit limit exceeded", HttpStatus.BAD_REQUEST),
    InvalidAmount(6021, "Invalid amount", HttpStatus.BAD_REQUEST),
    WithdrawCannotBeAccepted(6022, "Withdraw cannot be accepted", HttpStatus.BAD_REQUEST),
    InvalidAppliedFee(6023, "Applied fee is bigger than accepted fee", HttpStatus.BAD_REQUEST),
    WithdrawAmountExceedsWalletBalance(6024, "Withdraw amount exceeds wallet balance", HttpStatus.BAD_REQUEST),
    WithdrawAmountLessThanMinimum(6025, "Withdraw amount is less than minimum", HttpStatus.BAD_REQUEST),
    WithdrawCannotBeCanceled(6026, "Withdraw cannot be canceled", HttpStatus.BAD_REQUEST),
    WithdrawCannotBeRejected(6027, "Withdraw cannot be rejected", HttpStatus.BAD_REQUEST),
    WithdrawAmountGreaterThanMaximum(6028, "Withdraw amount is more than maximum", HttpStatus.BAD_REQUEST),
    ImplNotFound(6029, null, HttpStatus.NOT_FOUND),
    InvalidWithdrawStatus(6030, "Withdraw status is invalid", HttpStatus.NOT_FOUND),
    GatewayNotFount(6031, null, HttpStatus.NOT_FOUND),
    GatewayIsExist(6032, null, HttpStatus.NOT_FOUND),
    InvalidDeposit(6033, "Invalid deposit", HttpStatus.BAD_REQUEST),
    TerminalIsExist(6034, "This identifier is exist", HttpStatus.BAD_REQUEST),
    TerminalNotFound(6035, "Object not found", HttpStatus.BAD_REQUEST),
    VoucherNotFound(6036, "Voucher not found", HttpStatus.NOT_FOUND),
    InvalidVoucher(6037, "Invalid Voucher", HttpStatus.BAD_REQUEST),
    PairIsNotAvailable(6038, "Pair is not available", HttpStatus.BAD_REQUEST),
    VoucherGroupNotFound(6039, "Voucher Group not found", HttpStatus.NOT_FOUND),
    VoucherGroupIsInactive(6040, "Voucher Group is inactive", HttpStatus.BAD_REQUEST),
    VoucherAlreadyUsed(6041, "Voucher has already been used", HttpStatus.BAD_REQUEST),
    VoucherExpired(6042, "Voucher has expired", HttpStatus.BAD_REQUEST),
    VoucherSaleDataNotFound(6043, "Voucher sale data not found", HttpStatus.NOT_FOUND),
    VoucherNotForSale(6044, "Voucher not for sale", HttpStatus.BAD_REQUEST),
    VoucherUsageLimitExceeded(6045, "Voucher usage limit exceeded", HttpStatus.BAD_REQUEST),
    InvalidMaximumAmount(6046, "Invalid maximum amount", HttpStatus.BAD_REQUEST),
    InvalidMinimumAmount(6047, "Invalid minimum amount", HttpStatus.BAD_REQUEST),
    WithdrawCannotBeDone(6048, "Withdraw cannot be done", HttpStatus.BAD_REQUEST),
    WithdrawCannotBeRequested(6049, "Withdraw cannot be requested", HttpStatus.BAD_REQUEST),
    OTPCannotBeRequested(6050, "OTP cannot be requested", HttpStatus.BAD_REQUEST),
    WithdrawRequestExpired(6051, "Withdraw request expired", HttpStatus.BAD_REQUEST),
    ForbiddenSwapPair(6052, null, HttpStatus.BAD_REQUEST),
    TerminalLocalizationNotFound(6053, "Terminal localization not found", HttpStatus.NOT_FOUND),
    CurrencyLocalizationNotFound(6054, "Currency localization not found", HttpStatus.NOT_FOUND),
    IdentifierNotFound(6055, "Identifier not found", HttpStatus.NOT_FOUND),
    InvalidWithdrawAddress(
        6056,
        "Destination address does not match the expected format for this network",
        HttpStatus.BAD_REQUEST
    ),
    DuplicateDepositRef(6057, "A deposit with this reference already exists", HttpStatus.BAD_REQUEST),
    SwapAlreadyReversed(6058, "This swap has already been reversed", HttpStatus.BAD_REQUEST),
    CannotReverseReversal(6059, "A swap reversal cannot be reversed", HttpStatus.BAD_REQUEST),


    // code 7000: api
    OrderNotFound(7001, "No order found", HttpStatus.NOT_FOUND),
    SymbolNotFound(7002, "No symbol found", HttpStatus.NOT_FOUND),
    InvalidLimitForOrderBook(7003, "Valid limits: [5, 10, 20, 50, 100, 500, 1000, 5000]", HttpStatus.BAD_REQUEST),
    InvalidLimitForRecentTrades(7004, "Valid limits: 1 min - 1000 max", HttpStatus.BAD_REQUEST),
    InvalidPriceChangeDuration(7005, "Valid durations: [24h, 7d, 1M]", HttpStatus.BAD_REQUEST),
    CancelOrderNotAllowed(7006, "Canceling this order is not allowed", HttpStatus.FORBIDDEN),
    InvalidInterval(7007, "Invalid interval", HttpStatus.BAD_REQUEST),
    APIKeyLimitReached(7007, "Reached API key limit. Maximum number of API key is 10", HttpStatus.BAD_REQUEST),

    // code 8000: bc-gateway
    ReservedAddressNotAvailable(8001, "No reserved address available", HttpStatus.BAD_REQUEST),
    DuplicateToken(8002, "Asset already exists", HttpStatus.BAD_REQUEST),
    ChainNotFound(8003, "Chain not found", HttpStatus.NOT_FOUND),
    CurrencyNotFoundBC(8004, "Currency not found", HttpStatus.NOT_FOUND),
    TokenNotFound(8005, "Coin/Token not found", HttpStatus.NOT_FOUND),
    InvalidAddressType(8006, "Address type is invalid", HttpStatus.NOT_FOUND),
    AddressAlreadyAssigned(
        8007,
        "This address is already assigned with the same expiration time",
        HttpStatus.CONFLICT
    ),

    // code 10000: bc-gateway
    InvalidCaptcha(10001, "Captcha is not valid", HttpStatus.BAD_REQUEST),

    // code 11000: market

    // code 12000: otp
    OTPConfigNotFound(12001, "Config for otp type not found", HttpStatus.NOT_FOUND),
    UnableToSendOTP(12002, "Unable to send OTP code to the receiver", HttpStatus.INTERNAL_SERVER_ERROR),
    OTPAlreadyRequested(12003, "OTP code is already requested for the receiver and OTP type", HttpStatus.BAD_REQUEST),
    TOTPNotFound(12004, "TOTP for the requested user not found", HttpStatus.NOT_FOUND),
    InvalidTOTPCode(12005, "TOTP code is invalid", HttpStatus.BAD_REQUEST),
    TOTPSetupIncomplete(12006, "TOTP setup is incomplete", HttpStatus.BAD_REQUEST),
    TOTPAlreadyRegistered(12007, "User already registered for TOTP", HttpStatus.BAD_REQUEST),
    OTPDisabled(12008, "OTP for this receiver type is disabled", HttpStatus.INTERNAL_SERVER_ERROR),
    InvalidOTPType(12009, "Invalid OTP type", HttpStatus.BAD_REQUEST),
    OTPMethodNotEnabled(12010, "The selected OTP method is not enabled", HttpStatus.BAD_REQUEST),
    WithdrawOTPMinimumRequired(12011, "Too few withdrawal OTP methods selected", HttpStatus.BAD_REQUEST),
    WithdrawOTPMaximumExceeded(12012, "Too many withdrawal OTP methods selected", HttpStatus.BAD_REQUEST),
    DuplicateWithdrawOTPMethod(12013, "Withdrawal OTP methods must be distinct", HttpStatus.BAD_REQUEST),
    OTPSettingsConflict(12015, "OTP settings changed. Refresh the settings and retry", HttpStatus.CONFLICT),
    OTPMobileNotSet(12016, "No mobile number is registered for SMS verification", HttpStatus.BAD_REQUEST),
    OTPEmailNotSet(12017, "No email address is registered for email verification", HttpStatus.BAD_REQUEST),
    WithdrawOTPNotConfigured(12018, "Withdrawal OTP methods have not been initialized", HttpStatus.CONFLICT),


    //code 13000 profile
    UserIdAlreadyExists(13001, "User with this id or email is already registered", HttpStatus.BAD_REQUEST),
    InvalidLinkedAccount(13002, "Irrelevant account", HttpStatus.BAD_REQUEST),
    AccountNotFound(13003, " Account not found", HttpStatus.BAD_REQUEST),
    DuplicateAccount(13004, " Duplicate account", HttpStatus.BAD_REQUEST),
    InvalidIban(13005, " Invalid iban number", HttpStatus.BAD_REQUEST),
    InvalidCard(13006, " Invalid card number", HttpStatus.BAD_REQUEST),
    ShahkarVerificationFailed(13007, "Shahkar Verification Failed", HttpStatus.BAD_REQUEST),
    ProfileApprovalRequestAlreadyExists(13008, "Request Already Exists", HttpStatus.BAD_REQUEST),
    ProfileNotfound(13009, "Profile not found", HttpStatus.NOT_FOUND),
    EmailAlreadyExists(13010, "Email already exists", HttpStatus.BAD_REQUEST),
    MobileAlreadyExists(13011, "Mobile already exists", HttpStatus.BAD_REQUEST),
    InvalidEmail(13012, "Invalid email", HttpStatus.BAD_REQUEST),
    InvalidMobile(13013, "Invalid mobile", HttpStatus.BAD_REQUEST),
    MobileAlreadySet(13014, "Mobile already set", HttpStatus.BAD_REQUEST),
    EmailAlreadySet(13015, "Email already set", HttpStatus.BAD_REQUEST),
    ProfileAlreadyCompleted(13016, "Profile already completed", HttpStatus.BAD_REQUEST),
    FirstNameIsNotSimilarEnough(13017, "The first name is not similar enough.", HttpStatus.BAD_REQUEST),
    LastNameIsNotSimilarEnough(13018, "The last name is not similar enough.", HttpStatus.BAD_REQUEST),
    ShahkarInquiryError(13019, "Shahkar inquiry error", HttpStatus.SERVICE_UNAVAILABLE),
    ComparativeInquiryError(13020, "Comparative inquiry error", HttpStatus.SERVICE_UNAVAILABLE),
    ProfileApprovalRequestNotfound(13021, "Profile approval request not found", HttpStatus.NOT_FOUND),
    InvalidProfileApprovalRequestStatus(13022, "Invalid profile approval request status", HttpStatus.BAD_REQUEST),
    InvalidBirthDate(13023, "Invalid birthdate", HttpStatus.BAD_REQUEST),
    InvalidNationalCode(13024, "Invalid national code", HttpStatus.BAD_REQUEST),
    InvalidMobileNumber(13025, "Invalid mobile number", HttpStatus.BAD_REQUEST),
    IdentityInfoNotFound(13026, "Identity info not found", HttpStatus.NOT_FOUND),
    CardOwnershipMismatch(13027, "Card does not belong to the provided data", HttpStatus.BAD_REQUEST),
    IbanOwnershipMismatch(13028, "Iban does not belong to the provided data", HttpStatus.BAD_REQUEST),
    CardOwnershipInquiryError(13029, " Card ownership inquiry error", HttpStatus.SERVICE_UNAVAILABLE),
    IbanOwnershipInquiryError(13030, " Iban ownership inquiry error", HttpStatus.SERVICE_UNAVAILABLE),
    CardNotActive(13031, "Card not active", HttpStatus.BAD_REQUEST),
    CardIsExpired(13032, "Card is expired", HttpStatus.BAD_REQUEST),
    CardAccountNumberNotValid(13033, "Card account number not valid", HttpStatus.BAD_REQUEST),
    CardRegisteredAsLost(13034, "Card registered as lost", HttpStatus.CONFLICT),
    CardRegisteredAsStolen(13035, "Card registered as stolen", HttpStatus.CONFLICT),
    CardSourceBankNotActive(13036, "Card source bank not active", HttpStatus.SERVICE_UNAVAILABLE),
    CardBlackListed(13037, "Card blacklisted", HttpStatus.FORBIDDEN),
    IbanNotFound(13038, "IBAN not found", HttpStatus.NOT_FOUND),
    IbanOwnerNotFound(13039, "IBAN owner not found", HttpStatus.NOT_FOUND),
    IbanIsRequired(13040, "IBAN is required", HttpStatus.BAD_REQUEST),
    IbanInfoInquiryError(13041, "IBAN info inquiry failed", HttpStatus.INTERNAL_SERVER_ERROR),
    CardRequired(13042, "Card is required", HttpStatus.BAD_REQUEST),
    CardTypeNotSupported(13043, "Card type not supported", HttpStatus.BAD_REQUEST),
    IbanBlackListed(13044, "IBAN is blacklisted", HttpStatus.FORBIDDEN),
    CardIbanInfoInquiryError(13045, "Card-IBAN info inquiry failed", HttpStatus.INTERNAL_SERVER_ERROR),
    BankAccountAlreadyExist(13046, "Bank account already exist", HttpStatus.BAD_REQUEST),
    BankAccountNotFound(13047, "Bank account not found", HttpStatus.NOT_FOUND),
    AddressBookNotFound(13048, "Address book not found", HttpStatus.NOT_FOUND),
    InvalidProfileData(13049, "Invalid profile data", HttpStatus.BAD_REQUEST),
    NationalCodeAlreadyExists(13050, "National code already belongs to another profile", HttpStatus.CONFLICT),
    CompanyAlreadyRegistered(13051, "Company is already registered", HttpStatus.CONFLICT),
    CompanyIdentifiersMismatch(
        13052,
        "Registration number and national id belong to different companies",
        HttpStatus.CONFLICT
    ),
    BankAccountApprovalRequestNotFound(
        13053,
        "Bank account approval request not found",
        HttpStatus.NOT_FOUND
    ),
    InvalidBankAccountApprovalRequestStatus(
        13054,
        "Invalid bank account approval request status",
        HttpStatus.BAD_REQUEST
    ),
    BankAccountApprovalRequestAlreadyExists(
        13055,
        "Bank account approval request already exists",
        HttpStatus.BAD_REQUEST
    ),
    BankAccountVerificationNotConfigured(
        13056,
        "Bank account verification is not configured",
        HttpStatus.SERVICE_UNAVAILABLE
    ),
    BankAccountInquiryNotApplicable(
        13057,
        "Bank account cannot be verified for this profile",
        HttpStatus.BAD_REQUEST
    ),
    InquiryServiceUnavailable(
        13058,
        "Identity inquiry service is unavailable",
        HttpStatus.SERVICE_UNAVAILABLE
    ),
    NotANaturalProfile(
        13059,
        "This operation is only available for a natural person profile",
        HttpStatus.BAD_REQUEST
    ),
    ProfileAlreadyApproved(
        13060,
        "Profile is already approved",
        HttpStatus.BAD_REQUEST
    ),

    //Storage 14000
    BucketNotFound(14001, "Bucket not found", HttpStatus.NOT_FOUND),
    UploadFailed(14002, "Upload failed", HttpStatus.BAD_REQUEST),
    DownloadFailed(14003, "Download failed", HttpStatus.BAD_REQUEST),
    DeleteFailed(14004, "Delete failed", HttpStatus.BAD_REQUEST),

    //code 15000 support
    TicketNotFound(15001, "Ticket not found", HttpStatus.NOT_FOUND),
    TicketAlreadyClosed(15002, "Ticket is already closed", HttpStatus.BAD_REQUEST),
    InvalidAttachmentFormat(15007, "Invalid attachment format", HttpStatus.BAD_REQUEST),
    TooManyAttachments(15008, "Too many attachments on this ticket", HttpStatus.BAD_REQUEST),
    InvalidTicketSubject(15009, "Invalid ticket subject code", HttpStatus.BAD_REQUEST),
    TicketNotClosedForRating(15010, "Ticket must be closed before it can be rated", HttpStatus.BAD_REQUEST),
    TicketAlreadyRated(15011, "Ticket has already been rated", HttpStatus.BAD_REQUEST),
    InvalidRating(15012, "Rating must be between 1 and 5", HttpStatus.BAD_REQUEST),
    EmptyMessage(15013, "Message must contain text or at least one attachment", HttpStatus.BAD_REQUEST),
    TooManyOpenTickets(
        15014,
        "You have too many open tickets, close one before opening a new one",
        HttpStatus.BAD_REQUEST
    ),
    TooManyConsecutiveMessages(
        15015,
        "Too many messages sent without an admin reply, please wait for a response",
        HttpStatus.BAD_REQUEST
    ),

    //code 16000 price-management
    RateConfigNotFound(16001, "Rate config not found", HttpStatus.NOT_FOUND),
    PriceNotFound(16002, "No price found for this symbol", HttpStatus.NOT_FOUND),
    InvalidTimeRange(16003, "startTime must be before endTime", HttpStatus.BAD_REQUEST),
    StrategyRequired(16004, "strategy is required when priceMode is AUTO", HttpStatus.BAD_REQUEST),
    InvalidMargin(16005, "margin must be between 0 and 1 when priceMode is AUTO", HttpStatus.BAD_REQUEST),
    PriceNotAllowedForAutoMode(16006, "price can only be set when priceMode is MANUAL", HttpStatus.BAD_REQUEST),
    ProvidersRequired(16007, "at least one provider must be selected", HttpStatus.BAD_REQUEST),
    StrategyNotAllowedForManualMode(16008, "strategy is not used when priceMode is MANUAL", HttpStatus.BAD_REQUEST),
    MarginNotAllowedForManualMode(16009, "margin is not used when priceMode is MANUAL", HttpStatus.BAD_REQUEST),

    //Referral
    InvalidReferralCommissionShare(
        17001,
        "Referral commission share must be one of the valid steps",
        HttpStatus.BAD_REQUEST
    ),
    TooManyReferralCodes(17002, "You have reached the maximum number of referral codes", HttpStatus.FORBIDDEN),
    DuplicateReferralCommissionShare(
        17003,
        "You already have a referral code with this commission share",
        HttpStatus.BAD_REQUEST
    ),
    ReferralCodeGenerationFailed(17004, "Unable to generate a unique referral code", HttpStatus.INTERNAL_SERVER_ERROR),
    ReferralCodeNotFound(17005, "Referral code not found", HttpStatus.NOT_FOUND),
    CannotReferSelf(17006, "Can't assign a referral code to its own owner", HttpStatus.BAD_REQUEST),
    UserAlreadyReferred(17007, "User has already been referred", HttpStatus.BAD_REQUEST),
    CyclicReferral(17008, "Referrer can't be a child of the referent", HttpStatus.BAD_REQUEST),
    MissingReferenceQueryParam(17009, "One of (uuid, code) parameters must be provided", HttpStatus.BAD_REQUEST),
    InvalidTradeOrder(17010, "Order is not correct", HttpStatus.BAD_REQUEST),
    RewardClaimSaveFailed(17011, "Failed to save reward claim", HttpStatus.BAD_REQUEST),
    RewardClaimNotFound(17012, "Reward claim not found", HttpStatus.NOT_FOUND),
    RewardClaimUpdateFailed(17013, "Failed to update reward claim", HttpStatus.BAD_REQUEST),
    RewardClaimDetailSaveFailed(17014, "Failed to save reward claim detail", HttpStatus.BAD_REQUEST),
    RewardClaimCheckoutErrorSaveFailed(17015, "Failed to save reward claim checkout error", HttpStatus.BAD_REQUEST),
    RewardClaimCheckoutDetailsNotFound(17016, "Reward claim checkout details not found", HttpStatus.NOT_FOUND),
    RewardClaimNotRetryable(17017, "Only failed reward claims can be retried", HttpStatus.BAD_REQUEST),
    RewardConfigCreateFailed(17018, "Failed to create reward config", HttpStatus.BAD_REQUEST),
    RewardConfigNotFound(17019, "Reward config not found", HttpStatus.NOT_FOUND),
    RewardConfigUpdateFailed(17020, "Failed to update reward config", HttpStatus.BAD_REQUEST),
    ;

    override fun code() = this.code

    override fun message() = this.message

    override fun status() = this.status

    override fun errorName() = this.name

    fun exception(message: String? = null): OpexException {
        return OpexException(this, message = message)
    }

    fun messageFormattedException(vararg params: Any): OpexException {
        return OpexException(this, String.format(message!!, params))
    }

    companion object {
        fun findByCode(code: Int?): OpexError? {
            code ?: return null
            return values().find { it.code == code }
        }
    }

}
