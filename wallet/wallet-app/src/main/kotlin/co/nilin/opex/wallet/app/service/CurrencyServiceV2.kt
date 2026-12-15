package co.nilin.opex.wallet.app.service

import co.nilin.opex.common.OpexError
import co.nilin.opex.wallet.app.dto.CurrenciesDto
import co.nilin.opex.wallet.app.dto.CurrencyDto
import co.nilin.opex.wallet.app.utils.toDto
import co.nilin.opex.wallet.core.inout.*
import co.nilin.opex.wallet.core.model.FetchCurrency
import co.nilin.opex.wallet.core.service.GatewayService
import co.nilin.opex.wallet.core.spi.CurrencyServiceManager
import co.nilin.opex.wallet.core.spi.WalletManager
import org.slf4j.LoggerFactory
import org.springframework.beans.factory.annotation.Qualifier
import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Transactional
import java.util.*
import java.util.stream.Collectors

@Service
class CurrencyServiceV2(
    @Qualifier("newVersion") private val currencyServiceManager: CurrencyServiceManager,
    private val walletManager: WalletManager,
    private val gatewayService: GatewayService,
) {
    private val logger = LoggerFactory.getLogger(CurrencyServiceManager::class.java)

    suspend fun createNewCurrency(request: CurrencyDto, applicator: String): CurrencyDto? {
        val nc = currencyServiceManager.createNewCurrency(
            request.apply {
                uuid = UUID.randomUUID().toString()
                symbol = symbol?.uppercase() ?: throw OpexError.BadRequest.exception()
                this.applicator = applicator
            }.toCommand()
        )?.toDto()
        walletManager.createWalletForSystem(request.symbol!!, request.systemBalance)
        return nc
    }

    suspend fun updateCurrency(request: CurrencyDto, applicator: String): CurrencyDto? {
        currencyServiceManager.fetchCurrency(FetchCurrency(symbol = request.symbol))
            ?: throw OpexError.CurrencyNotFound.exception()
        return currencyServiceManager.updateCurrency(request.apply { this.applicator = applicator }.toCommand())?.toDto()
    }


    @Transactional
    suspend fun addGateway2Currency(request: CurrencyGatewayCommand, applicator: String, adminToken: String): CurrencyGatewayCommand? {
        currencyServiceManager.fetchCurrency(FetchCurrency(symbol = request.currencySymbol))
            ?: throw OpexError.CurrencyNotFound.exception()

//        if (request is OnChainGatewayCommand) {
//            currencyServiceManager.prepareCurrencyToBeACryptoCurrency(request.currencySymbol!!)
//                    ?: throw OpexError.BadRequest.exception()
//        }
        return gatewayService.createGateway(request.apply { this.applicator = applicator }, adminToken)

    }

    suspend fun fetchCurrencyWithGateways(
        currencySymbol: String,
        includeGateways: List<GatewayType>? = null,
    ): CurrencyDto? {
        return currencyServiceManager.fetchCurrency(FetchCurrency(symbol = currencySymbol))
            ?.let { it ->
//                    if (it.isCryptoCurrency == true && includeGateway == true)
                var gateways = gatewayService.fetchGateways(currencySymbol, includeGateways)
                return it.apply {
                    it.depositAllowed =
                        gateways?.stream()?.filter { it.isDepositActive == true }
                            ?.map(CurrencyGatewayCommand::depositAllowed)
                            ?.reduce { t, u -> t ?: false || u ?: false }?.orElseGet { false }
                    it.withdrawAllowed =
                        gateways?.stream()?.filter { it.isWithdrawActive == true }
                            ?.map(CurrencyGatewayCommand::withdrawAllowed)
                            ?.reduce { t, u -> t ?: false || u ?: false }?.orElseGet { false }
                    it.gateways = gateways
                    //It is a stupid field for resolving front-end developers need
                    it.gateways?.forEach { gateway ->
                        when (gateway) {
                            is OnChainGatewayCommand -> {
                                it.availableGatewayType = GatewayType.OnChain.name
                            };
                            is OffChainGatewayCommand -> {
                                it.availableGatewayType = GatewayType.OffChain.name;
                            }
                        }

                    }

                }.toDto()

            } ?: throw OpexError.CurrencyNotFound.exception()
    }

    suspend fun fetchCurrencyGateway(currencyGatewayUUID: String, currencySymbol: String): CurrencyGatewayCommand? {
        currencyServiceManager.fetchCurrency(FetchCurrency(symbol = currencySymbol))
            ?: throw OpexError.CurrencyNotFound.exception()
        return gatewayService.fetchGateway(currencyGatewayUUID, currencySymbol)
    }

    suspend fun deleteGateway(currencyGatewayUUID: String, currencySymbol: String, applicator: String, adminToken: String) {
        currencyServiceManager.fetchCurrency(FetchCurrency(symbol = currencySymbol))
            ?: throw OpexError.CurrencyNotFound.exception()
        gatewayService.deleteGateway(currencyGatewayUUID, currencySymbol, adminToken)
        logger.info("Admin {} deleted gateway {} for currency {}", applicator, currencyGatewayUUID, currencySymbol)
    }

    suspend fun fetchGateways(includes: List<GatewayType>): List<CurrencyGatewayCommand>? {
        return gatewayService.fetchGateways(null, includes)
    }


    suspend fun fetchCurrenciesWithGateways(includeGateways: List<GatewayType>?): CurrenciesDto? {
        var currencies = currencyServiceManager.fetchCurrencies()?.currencies
        var gateways = gatewayService.fetchGateways(includeGateways = includeGateways)?.toList()
        var groupedByGateways = gateways?.groupBy { it.currencySymbol }
        return CurrenciesDto(currencies?.stream()?.map {
            it.apply {
                it.gateways = groupedByGateways?.get(it.symbol)
                it.depositAllowed =
                    groupedByGateways?.get(it.symbol)?.stream()?.filter { g -> g.isDepositActive == true }
                        ?.map(CurrencyGatewayCommand::depositAllowed)?.reduce { t, u -> t ?: false || u ?: false }
                        ?.orElseGet { false }
                it.withdrawAllowed =
                    groupedByGateways?.get(it.symbol)?.stream()?.filter { g -> g.isWithdrawActive == true }
                        ?.map(CurrencyGatewayCommand::withdrawAllowed)?.reduce { t, u -> t ?: false || u ?: false }
                        ?.orElseGet { false }
                it.gateways?.forEach { gateway ->
                    when (gateway) {
                        is OnChainGatewayCommand -> {
                            it.availableGatewayType = GatewayType.OnChain.name;
                        }

                        is OffChainGatewayCommand -> {
                            it.availableGatewayType = GatewayType.OffChain.name;
                        }
                    }

                }

            }
            it.toDto()
        }?.collect(Collectors.toList()))
    }


    suspend fun updateGateway(request: CurrencyGatewayCommand, applicator: String, adminToken: String): CurrencyGatewayCommand? {
        currencyServiceManager.fetchCurrency(FetchCurrency(symbol = request.currencySymbol))
            ?.let {
//                    if (it.isCryptoCurrency == true)
                return gatewayService.updateCryptoGateway(request.apply { this.applicator = applicator }, adminToken)
            } ?: throw OpexError.CurrencyNotFound.exception()
    }

    suspend fun fetchCurrencies(): List<CurrencyData> {
        return currencyServiceManager.fetchAllCurrencies()
    }

    suspend fun fetchCurrencyLocalizations(currency: String): List<CurrencyLocalizationCommand> {
        return currencyServiceManager.fetchCurrencyLocalizations(currency)
    }

    suspend fun saveCurrencyLocalizations(
        currency: String,
        request: List<CurrencyLocalizationCommand>,
        applicator: String
    ): List<CurrencyLocalizationCommand> {
        return currencyServiceManager.saveCurrencyLocalizations(currency, request, applicator);
    }

    suspend fun deleteCurrencyLocalization(id: Long, applicator: String) {
        currencyServiceManager.deleteCurrencyLocalization(id, applicator)
    }

}
