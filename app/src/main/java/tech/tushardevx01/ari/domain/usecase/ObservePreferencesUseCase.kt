package tech.tushardevx01.ari.domain.usecase

import kotlinx.coroutines.flow.StateFlow
import tech.tushardevx01.ari.domain.model.UserPreferences
import tech.tushardevx01.ari.domain.repository.PreferencesRepository

class ObservePreferencesUseCase(
    private val preferencesRepository: PreferencesRepository,
) {
    operator fun invoke(): StateFlow<UserPreferences> = preferencesRepository.preferences
}
