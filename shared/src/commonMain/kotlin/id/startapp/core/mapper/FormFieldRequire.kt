package id.startapp.core.mapper

/**
 * Thrown by [required] when a form leaves out a field its entity cannot do without.
 *
 * [id.startapp.core.service.BaseCrudService] turns it into a validation error on [field], so it
 * never leaves the service layer. Throwing keeps [BaseEntityMapper.toEntity] free of `Result`.
 */
class MissingFieldException(val field: String) :
    RuntimeException("Missing required field: $field")

/**
 * The value, or a [MissingFieldException] naming the field when it is null.
 *
 * Use only inside `BaseEntityMapper.toEntity`: nothing else catches the exception.
 */
fun <T : Any> T?.required(name: String): T =
    this ?: throw MissingFieldException(name)
