package co.nilin.opex.bcgateway.ports.postgres.impl

import co.nilin.opex.bcgateway.core.model.AddressAssignmentFilter
import co.nilin.opex.bcgateway.core.model.AddressAssignmentRecord
import co.nilin.opex.bcgateway.core.model.InternalAddress
import co.nilin.opex.bcgateway.core.model.AddressStatus
import co.nilin.opex.bcgateway.core.model.AddressType
import co.nilin.opex.bcgateway.core.model.AssignedAddress
import co.nilin.opex.bcgateway.core.spi.AssignedAddressHandler
import co.nilin.opex.bcgateway.core.spi.ChainLoader
import co.nilin.opex.bcgateway.core.utils.LoggerDelegate
import co.nilin.opex.bcgateway.ports.postgres.dao.AddressTypeRepository
import co.nilin.opex.bcgateway.ports.postgres.dao.AssignedAddressChainRepository
import co.nilin.opex.bcgateway.ports.postgres.dao.AssignedAddressRepository
import co.nilin.opex.bcgateway.ports.postgres.model.AssignedAddressModel
import co.nilin.opex.bcgateway.ports.postgres.util.toRecord
import co.nilin.opex.common.OpexError
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.reactive.awaitFirst
import kotlinx.coroutines.reactive.awaitFirstOrNull
import org.slf4j.Logger
import org.springframework.beans.factory.annotation.Value
import org.springframework.dao.DataIntegrityViolationException
import org.springframework.stereotype.Service
import java.time.Instant
import java.time.LocalDateTime
import java.time.ZoneId

@Service
class AssignedAddressHandlerImpl(
    val assignedAddressRepository: AssignedAddressRepository,
    val addressTypeRepository: AddressTypeRepository,
    val assignedAddressChainRepository: AssignedAddressChainRepository,
    val chainLoader: ChainLoader
) : AssignedAddressHandler {
    @Value("\${app.address.life-time}")
    private var addressLifeTime: Long? = null

    private val logger: Logger by LoggerDelegate()

    override suspend fun fetchAssignedAddresses(user: String, addressTypes: List<AddressType>): List<AssignedAddress> {
        if (addressTypes.isEmpty()) return emptyList()
        val addressTypeMap = addressTypeRepository.findAll().map { aam ->
            AddressType(aam.id!!, aam.type, aam.addressRegex, aam.memoRegex, aam.applicator)
        }.collectMap { it.id }.awaitFirst()
        return assignedAddressRepository.findByUuidAndAddressTypeAndStatus(
            user, addressTypes.map(AddressType::id), AddressStatus.Assigned
        ).map { model ->
            model.toDto(addressTypeMap).apply { id = model.id }
        }.filter { it.expTime?.let { it > LocalDateTime.now() } ?: true }.toList()
    }

    override suspend fun persist(assignedAddress: AssignedAddress) {

        logger.info("going to save new address .............")
        assignedAddressRepository.save(
            AssignedAddressModel(
                assignedAddress.id ?: null,
                assignedAddress.uuid,
                assignedAddress.address,
                assignedAddress.memo,
                assignedAddress.type.id,
                assignedAddress.expTime ,
                assignedAddress.id?.let { assignedAddress.assignedDate } ?: LocalDateTime.now(),
                null,
                assignedAddress.status,
                assignedAddress.applicator
            )
        ).awaitFirstOrNull()
    }


    override suspend fun revoke(assignedAddress: AssignedAddress) {

        assignedAddressRepository.save(
            AssignedAddressModel(
                assignedAddress.id,
                assignedAddress.uuid,
                assignedAddress.address,
                assignedAddress.memo,
                assignedAddress.type.id,
                assignedAddress.expTime,
                assignedAddress.assignedDate,
                assignedAddress.revokedDate,
                assignedAddress.status,
                assignedAddress.applicator
            )
        ).awaitFirst()

    }

    override suspend fun findUuid(address: String, memo: String?): String? {
        return assignedAddressRepository.findByAddressAndMemoAndStatus(address, memo, AddressStatus.Assigned)
            .awaitFirstOrNull()?.uuid
    }

    override suspend fun fetchExpiredAssignedAddresses(): List<AssignedAddress>? {
        val now = LocalDateTime.now()
        val addressTypeMap = addressTypeRepository.findAll().map { aam ->
            AddressType(aam.id!!, aam.type, aam.addressRegex, aam.memoRegex, aam.applicator)
        }.collectMap { it.id }.awaitFirst()
        //for having significant margin : (minus(5 mints)
        return assignedAddressRepository.findPotentialExpAddress(
            (now.minusSeconds(addressLifeTime!!)).minusMinutes(5),
            now,
            AddressStatus.Assigned
        )?.filter {
            it.expTime != null
        }?.map {
            it.toDto(addressTypeMap).apply { id = it.id }
        }?.toList()
    }

    override suspend fun findInternalHolder(address: String, chain: String, memo: String?): InternalAddress =
        assignedAddressRepository.findInternalHolder(address, chain, memo, LocalDateTime.now()).awaitFirst()

    override suspend fun findHolder(address: String, memo: String?, at: LocalDateTime?): Pair<String?, AddressStatus?> {

        if (at == null) {
            val current = assignedAddressRepository
                .findByAddressAndMemoAndStatus(address, memo, AddressStatus.Assigned)
                .awaitFirstOrNull()
            return Pair(current?.uuid, current?.status)
        }
        val atModel = assignedAddressRepository.findHolderAt(address, memo, at).awaitFirstOrNull()
        return Pair(atModel?.uuid, atModel?.status)
    }

    override suspend fun persistAssignment(assignedAddress: AssignedAddress): AddressAssignmentRecord {
        val saved = try {
            assignedAddressRepository.save(
                AssignedAddressModel(
                    null,
                    assignedAddress.uuid,
                    assignedAddress.address,
                    assignedAddress.memo,
                    assignedAddress.type.id,
                    assignedAddress.expTime,
                    assignedAddress.assignedDate ?: LocalDateTime.now(),
                    null,
                    assignedAddress.status,
                    assignedAddress.applicator
                )
            ).awaitFirstOrNull() ?: throw OpexError.BadRequest.exception("Failed to save address assignment")
        } catch (e: DataIntegrityViolationException) {
            logger.warn("Duplicate assignment for ${assignedAddress.address} at ${assignedAddress.expTime}")
            throw OpexError.AddressAlreadyAssigned.exception()
        }
        return saved.toRecord(addressTypes())
    }

    override suspend fun search(filter: AddressAssignmentFilter): List<AddressAssignmentRecord> {
        val addressTypeMap = addressTypes()
        return assignedAddressRepository.searchAssignments(
            uuid = filter.uuid,
            address = filter.address,
            memo = filter.memo,
            status = filter.status,
            addressTypeId = filter.addressTypeId,
            chain = filter.chain,
            assignedFrom = filter.assignedFrom?.toLocalDateTime(),
            assignedTo = filter.assignedTo?.toLocalDateTime(),
            limit = filter.limit,
            offset = filter.offset
        ).map { it.toRecord(addressTypeMap) }.toList()
    }

    override suspend fun count(filter: AddressAssignmentFilter): Long {
        return assignedAddressRepository.countAssignments(
            uuid = filter.uuid,
            address = filter.address,
            memo = filter.memo,
            status = filter.status,
            addressTypeId = filter.addressTypeId,
            chain = filter.chain,
            assignedFrom = filter.assignedFrom?.toLocalDateTime(),
            assignedTo = filter.assignedTo?.toLocalDateTime()
        ).awaitFirstOrNull() ?: 0
    }

    override suspend fun findRecordById(id: Long): AddressAssignmentRecord? {
        val model = assignedAddressRepository.findById(id).awaitFirstOrNull() ?: return null
        return model.toRecord(addressTypes())
    }

    override suspend fun revokeById(id: Long, revokedAt: LocalDateTime, applicator: String): AddressAssignmentRecord {
        val model = assignedAddressRepository.findById(id).awaitFirstOrNull()
            ?: throw OpexError.IdentifierNotFound.exception()
        val revoked = assignedAddressRepository.save(
            model.copy(status = AddressStatus.Revoked, revokedDate = revokedAt, applicator = applicator)
        ).awaitFirstOrNull() ?: throw OpexError.BadRequest.exception("Failed to revoke assignment $id")
        return revoked.toRecord(addressTypes())
    }

    private suspend fun addressTypes(): Map<Long, AddressType> {
        return addressTypeRepository.findAll()
            .map { AddressType(it.id!!, it.type, it.addressRegex, it.memoRegex, it.applicator) }
            .collectMap { it.id }
            .awaitFirst()
    }

    private fun Long.toLocalDateTime(): LocalDateTime =
        LocalDateTime.ofInstant(Instant.ofEpochMilli(this), ZoneId.systemDefault())

    private suspend fun AssignedAddressModel.toDto(addressTypeMap: MutableMap<Long, AddressType>): AssignedAddress {
        return AssignedAddress(
            this.uuid,
            this.address,
            this.memo,
            addressTypeMap.getValue(this.addressTypeId),
            assignedAddressChainRepository.findByAssignedAddress(this.id!!).map { cm ->
                chainLoader.fetchChainInfo(cm.chain)
            }.toList().toMutableList(),
            this.expTime,
            this.assignedDate,
            this.revokedDate,
            this.status,
            null,
            applicator = this.applicator
        )
    }
}