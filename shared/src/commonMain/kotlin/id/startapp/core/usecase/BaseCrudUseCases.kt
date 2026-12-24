package id.startapp.core.usecase

import id.startapp.domain.types.Result
import id.startapp.infrastructure.pagination.PaginatedApiResponse

// Generic repository contract — implemented by infrastructure adapters
interface CrudRepository<E> {
    suspend fun findById(id: String): Result<E>
    suspend fun findAll(
        page: Int,
        limit: Int,
        sortBy: String,
        sortDesc: Boolean,
        filters: Map<String, String>,
    ): Result<PaginatedApiResponse<E>>

    /**
     * Sending the same create again with the same [idempotencyKey] lets a server that supports the
     * key answer with the first result instead of making a second record.
     */
    suspend fun create(entity: E, idempotencyKey: String? = null): Result<E>
    suspend fun update(id: String, entity: E): Result<E>
    suspend fun delete(id: String): Result<Unit>

    /** [findById] straight from the source. A repository that caches overrides this. */
    suspend fun findFreshById(id: String): Result<E> = findById(id)

    /** [findAll] straight from the source. A repository that caches overrides this. */
    suspend fun findAllFresh(
        page: Int,
        limit: Int,
        sortBy: String,
        sortDesc: Boolean,
        filters: Map<String, String>,
    ): Result<PaginatedApiResponse<E>> = findAll(page, limit, sortBy, sortDesc, filters)
}

// Container that bundles all use cases for an entity type
data class CrudUseCases<E>(
    val getById: GetByIdUseCase<E>,
    val getAll: GetAllUseCase<E>,
    val create: CreateUseCase<E>,
    val update: UpdateUseCase<E>,
    val delete: DeleteUseCase<E>,
)

class GetByIdUseCase<E>(private val repository: CrudRepository<E>) {
    suspend operator fun invoke(id: String): Result<E> = repository.findById(id)

    /** Skips any cache: for data that is about to be edited. */
    suspend fun fresh(id: String): Result<E> = repository.findFreshById(id)
}

class GetAllUseCase<E>(private val repository: CrudRepository<E>) {
    suspend operator fun invoke(
        page: Int = 1,
        limit: Int = 20,
        sortBy: String = "created_at",
        sortDesc: Boolean = true,
        filters: Map<String, String> = emptyMap(),
    ): Result<PaginatedApiResponse<E>> = repository.findAll(page, limit, sortBy, sortDesc, filters)

    /** Skips any cache: for a refresh the user asked for. */
    suspend fun fresh(
        page: Int = 1,
        limit: Int = 20,
        sortBy: String = "created_at",
        sortDesc: Boolean = true,
        filters: Map<String, String> = emptyMap(),
    ): Result<PaginatedApiResponse<E>> = repository.findAllFresh(page, limit, sortBy, sortDesc, filters)
}

class CreateUseCase<E>(private val repository: CrudRepository<E>) {
    suspend operator fun invoke(entity: E, idempotencyKey: String? = null): Result<E> =
        repository.create(entity, idempotencyKey)
}

class UpdateUseCase<E>(private val repository: CrudRepository<E>) {
    suspend operator fun invoke(id: String, entity: E): Result<E> = repository.update(id, entity)
}

class DeleteUseCase<E>(private val repository: CrudRepository<E>) {
    suspend operator fun invoke(id: String): Result<Unit> = repository.delete(id)
}

fun <E> CrudRepository<E>.toUseCases(): CrudUseCases<E> = CrudUseCases(
    getById = GetByIdUseCase(this),
    getAll = GetAllUseCase(this),
    create = CreateUseCase(this),
    update = UpdateUseCase(this),
    delete = DeleteUseCase(this),
)
