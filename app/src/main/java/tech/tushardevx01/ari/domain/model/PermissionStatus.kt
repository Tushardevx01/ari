package tech.tushardevx01.ari.domain.model

enum class PermissionState(val label: String) {
    NOT_REQUESTED("Not requested"),
    GRANTED("Granted"),
    DENIED("Denied"),
    DISABLED("Disabled"),
}

data class PermissionEntry(
    val title: String,
    val description: String,
    val state: PermissionState,
)
