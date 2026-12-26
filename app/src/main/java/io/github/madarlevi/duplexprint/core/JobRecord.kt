package io.github.madarlevi.duplexprint.core

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

/** Where a two-pass job stands. */
@Serializable
enum class JobStep {
    @SerialName("fronts") Fronts,
    @SerialName("reload") Reload,
    @SerialName("done") Done,
}

/**
 * The job in progress. Kept on disk with its two prepared PDFs, because Android may stop the app while
 * the user is at the printer between the passes; the second pass must still be there afterwards.
 */
@Serializable
data class JobRecord(
    val documentName: String,
    val pageCount: Int,
    val profile: PrintProfile,
    val step: JobStep = JobStep.Fronts,
    /** Opaque id of the printer the fronts went to, to notice a different one for the backs. */
    val printerId: String? = null,
)
