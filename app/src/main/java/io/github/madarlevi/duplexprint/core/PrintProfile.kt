package io.github.madarlevi.duplexprint.core

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

/** Data the user gave or downloaded breaks a rule. The message is Hungarian and shown as it is. */
class InvalidDataException(message: String, cause: Throwable? = null) : Exception(message, cause)

@Serializable
enum class PageOrder {
    @SerialName("ascending") Ascending,
    @SerialName("descending") Descending;

    val reversed get() = if (this == Ascending) Descending else Ascending
}

/** The four print settings plus their name: format 1, the settings.json profile of the Windows app. */
@Serializable
data class PrintProfile(
    val id: String,
    val name: String,
    val printerModel: String,
    val frontOrder: PageOrder,
    val backOrder: PageOrder,
    val backRotationDegrees: Int,
    val reinsertionInstructions: String,
) {
    fun validate() {
        if (!ProfileValidator.isSafeId(id) || name.isBlank() || name.length > 150 || printerModel.length > 150 ||
            backRotationDegrees !in setOf(0, 180) || reinsertionInstructions.isBlank() || reinsertionInstructions.length > 2500
        ) throw InvalidDataException("Érvénytelen nyomtatóprofil. Ellenőrizd a sorrendet, a forgatást és a visszahelyezési útmutatót.")
    }

    companion object {
        /** The original workflow of the Windows app. */
        val Default = PrintProfile(
            id = "hp-laserjet-4250tn",
            name = "HP LaserJet 4250tn · eredeti sorrend",
            printerModel = "HP LaserJet 4250tn",
            frontOrder = PageOrder.Ascending,
            backOrder = PageOrder.Ascending,
            backRotationDegrees = 0,
            reinsertionInstructions = "Várd meg, amíg az első adag minden lapja kijön. Fordítsd meg a teljes köteget: " +
                "az írás felül legyen, a szöveg a nyomtató hátulja felől legyen olvasható. " +
                "A lapok sorrendjét ne változtasd meg. Helyezd vissza a köteget, majd indítsd a második adagot.",
        )
    }
}

/** Which source pages (1-based) go into each pass; null is the blank back of an unpaired last front. */
data class PagePlan(val fronts: List<Int>, val backs: List<Int?>) {
    companion object {
        fun create(pageCount: Int, profile: PrintProfile): PagePlan {
            require(pageCount >= 1)
            profile.validate()
            val fronts = (1..pageCount step 2).toList()
            val backs = if (pageCount == 1) emptyList() else fronts.map { front -> (front + 1).takeIf { it <= pageCount } }
            return PagePlan(
                if (profile.frontOrder == PageOrder.Descending) fronts.reversed() else fronts,
                if (profile.backOrder == PageOrder.Descending) backs.reversed() else backs,
            )
        }
    }
}
