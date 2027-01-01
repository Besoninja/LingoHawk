package app.unilingo.core.domain

import app.unilingo.core.model.LanguageModelInfo
import app.unilingo.core.model.LanguageTag
import kotlinx.coroutines.flow.Flow

/** The languages on this phone. Implementations never log what is translated. */
interface LanguageModelRepository {
    fun models(): Flow<List<LanguageModelInfo>>

    /** Downloads over Wi-Fi only if the user prefers that, unless [allowMetered] says the user agreed to mobile data now. */
    suspend fun download(language: LanguageTag, allowMetered: Boolean = false)

    suspend fun delete(language: LanguageTag)
}
