package tech.tushardevx01.ari.core.result

sealed interface AriResult<out T> {
    data class Success<T>(val data: T) : AriResult<T>
    data class Failure(val reason: String, val cause: Throwable? = null) : AriResult<Nothing>
}
