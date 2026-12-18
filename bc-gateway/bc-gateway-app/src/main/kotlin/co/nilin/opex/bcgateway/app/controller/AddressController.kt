package co.nilin.opex.bcgateway.app.controller

import co.nilin.opex.bcgateway.core.api.AssignAddressService
import co.nilin.opex.bcgateway.core.model.InternalAddress
import co.nilin.opex.bcgateway.core.model.AddressStatus
import co.nilin.opex.bcgateway.core.model.AssignedAddress
import co.nilin.opex.bcgateway.core.model.ReservedAddress
import co.nilin.opex.bcgateway.core.spi.AddressTypeHandler
import co.nilin.opex.bcgateway.core.spi.ReservedAddressHandler
import co.nilin.opex.common.OpexError
import kotlinx.coroutines.reactive.awaitSingle
import kotlinx.coroutines.reactor.awaitSingleOrNull
import org.springframework.http.codec.multipart.FilePart
import org.springframework.security.core.annotation.CurrentSecurityContext
import org.springframework.security.core.context.SecurityContext
import org.springframework.web.bind.annotation.*
import reactor.core.publisher.Mono
import java.io.File
import java.nio.charset.StandardCharsets

@RestController
@RequestMapping("/v1/address")
class AddressController(
    private val assignAddressService: AssignAddressService,
    private val reservedAddressHandler: ReservedAddressHandler,
    private val addressTypeHandler: AddressTypeHandler,
) {
    data class AssignAddressRequest(val uuid: String, val currency: String, val gatewayUuid: String)
    data class AssignAddressResponse(val addresses: List<AssignedAddress>)
    data class AddressHolderResponse(
        val uuid: String?,
        val currentStatus: AddressStatus?
    )

    @PostMapping("/assign")
    suspend fun assignAddress(
        @RequestBody assignAddressRequest: AssignAddressRequest,
        @CurrentSecurityContext securityContext: SecurityContext?
    ): AssignAddressResponse {
        if (!(securityContext == null || securityContext.authentication.name == assignAddressRequest.uuid))
            throw OpexError.Forbidden.exception()
        val assignedAddress = assignAddressService.assignAddress(
            assignAddressRequest.uuid,
            assignAddressRequest.currency,
            assignAddressRequest.gatewayUuid
        )

        return AssignAddressResponse(assignedAddress);
        //        stream().map { it ->
//            it.apply {
//                this.expTime = this.expTime?.atZone(ZoneId.systemDefault())?.withZoneSameInstant(ZoneId.of("Asia/Tehran"))?.toLocalDateTime()
//                this.assignedDate = this.assignedDate?.atZone(ZoneId.systemDefault())?.withZoneSameInstant(ZoneId.of("Asia/Tehran"))?.toLocalDateTime()
//                this.revokedDate = this.revokedDate?.atZone(ZoneId.systemDefault())?.withZoneSameInstant(ZoneId.of("Asia/Tehran"))?.toLocalDateTime()
//            }
//        }.collect(Collectors.toList()))
    }

    @GetMapping("/{address}/internal-holder")
    suspend fun findInternalHolder(
        @PathVariable address: String,
        @RequestParam chain: String,
        @RequestParam(required = false) memo: String?
    ): InternalAddress = assignAddressService.findInternalHolder(address, chain, memo)

    @GetMapping("/{address}/holder")
    suspend fun getAddressHolder(
        @PathVariable address: String,
        @RequestParam(required = false) memo: String?,
        @RequestParam(required = false) time: Long?
    ): AddressHolderResponse {
        val (holderUuid, currentStatus) = assignAddressService.findHolder(address, memo, time)
        return AddressHolderResponse(
            uuid = holderUuid,
            currentStatus = currentStatus
        )
    }

    /**
     * (address, regex, address_type)
     */
    @PutMapping
    suspend fun putAddresses(
        @RequestPart("file") file: Mono<FilePart>,
        @CurrentSecurityContext securityContext: SecurityContext
    ) {
        val f = File("reserved.csv")
        file.awaitSingle().transferTo(f).awaitSingleOrNull() ?: OpexError.BadRequest.exception("Invalid File")
        val csv = f.readLines(StandardCharsets.UTF_8)
        val addressTypes = addressTypeHandler.fetchAll().associateBy { it.type }
        val items = csv.map {
            val columns = it.split(",")
            if (columns.size != 3) throw OpexError.BadRequest.exception("Invalid CSV File")
            val at = addressTypes[columns[2]] ?: throw OpexError.BadRequest.exception("Invalid Address Type")
            ReservedAddress(columns[0], columns[1], at, securityContext.authentication.name)
        }
        // Do nothing in case of duplication (Or any constraint issue)
        runCatching { reservedAddressHandler.addReservedAddress(items) }
    }


}
