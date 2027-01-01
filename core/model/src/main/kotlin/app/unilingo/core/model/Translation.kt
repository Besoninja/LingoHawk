package app.unilingo.core.model

enum class ModelStatus { NotDownloaded, Downloading, Downloaded, Failed }

data class LanguageModelInfo(
    val language: LanguageTag,
    val status: ModelStatus,
    /** Approximate download size in bytes, if known. */
    val approximateSizeBytes: Long?,
    /** 0..1 when the provider reports progress; null for indeterminate. */
    val progress: Float? = null
)
