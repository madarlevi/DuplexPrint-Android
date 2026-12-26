package io.github.madarlevi.duplexprint.core

/**
 * The printer setup wizard without its screen: a two-sheet test, a question about the result and a corrected
 * setting, repeated until the test passes. With a [source] profile it is the Profile Assistant: it first asks
 * what went wrong, and saves the result as a new personal profile. The source is never changed.
 */
data class SetupFlow(
    val state: CalibrationState,
    val source: ProfileDocument? = null,
    val printer: String = "",
    val stage: Stage = Stage.Start,
    /** The question is about the user's earlier print, not about a test of this wizard. */
    val askingProblem: Boolean = false,
    val round: Int = 0,
) {
    sealed interface Stage {
        data object Start : Stage
        data object Reload : Stage
        data object Question : Stage
        /** An unknown reloading text and a "same side" answer need one more fact. */
        data object Flip : Stage
        data class Result(val title: String, val text: String, val button: String, val succeeded: Boolean) : Stage
    }

    val isAssistant get() = source != null

    val title: String
        get() = when (stage) {
            Stage.Start -> if (isAssistant) "Javítsuk ki a profilt." else "Állítsuk be a nyomtatódat."
            Stage.Reload -> "Most tedd vissza a papírt."
            Stage.Question -> if (askingProblem) "Mi lett rossz?" else "Mi van az 1-es lap hátoldalán?"
            Stage.Flip -> "Még egy kérdés."
            is Stage.Result -> stage.title
        }

    fun askProblem() = copy(stage = Stage.Question, askingProblem = true)
    fun frontsSent() = copy(stage = Stage.Reload, round = round + 1)
    fun backsSent() = copy(stage = Stage.Question, askingProblem = false)

    /** null: something no setting can fix (a jam, a missing sheet). */
    fun answer(observation: BackObservation?): SetupFlow = when {
        observation == null -> copy(
            stage = if (askingProblem) Stage.Result(
                "Ellenőrizzük teszttel.",
                "Ezt nem tudom beállítással kijavítani: elakadás, hiányzó vagy gyűrött lap esetén a nyomtatót kell ellenőrizni. " +
                    "Ha a párosítás vagy az irány is rossz volt, lépj vissza, és válaszd az ahhoz illő képet. A teszttel most is megnézheted, mi a helyzet.",
                "Teszt nyomtatása", false,
            ) else Stage.Result(
                "Kezdjük újra.",
                "Semmi gond, ismételjük meg. Ha elakadt papír, vedd ki. Dobd ki a tesztlapokat, és tegyél be 2 új lapot ugyanabba a tálcába.",
                "Teszt nyomtatása", false,
            ),
        )
        observation == BackObservation.Correct -> copy(
            stage = Stage.Result(if (isAssistant) "Kész, a javítás működik." else "Kész, a nyomtatód be van állítva.", summary(), "Mentés és bezárás", true),
        )
        observation == BackObservation.SameSide && state.flipStack == null -> copy(stage = Stage.Flip)
        else -> correct(observation)
    }

    fun answerFlip(turnedOver: Boolean) = copy(state = state.copy(flipStack = turnedOver)).correct(BackObservation.SameSide)

    private fun correct(observation: BackObservation): SetupFlow {
        val next = state.apply(observation)
        val text = "Megvan, mit kell másképp csinálni:\n\n" + next.describeChangesFrom(state).joinToString("\n") { "•  $it" } +
            "\n\nNézzük meg egy ellenőrző teszttel, hogy most jó-e. " +
            (if (askingProblem) "Tegyél be 2 üres lapot abba a tálcába, amelyikből nyomtatsz."
            else "Dobd ki a mostani tesztlapokat, és tegyél be 2 új lapot ugyanabba a tálcába.") +
            if (round >= 3) "\n\nHa többszöri próbára sem jön ki, a Beállításokban kézzel is megadhatod a sorrendet és a forgatást." else ""
        return copy(state = next, stage = Stage.Result("Javítottam a beállítást.", text, "Ellenőrző teszt nyomtatása", false))
    }

    private fun summary() = "Az 1-es lap hátoldalán egyenesen áll a 2-es: ezzel a nyomtatóval („$printer”) jó a kétoldalas nyomtatás.\n\n" +
        "Ezt jegyzem meg:\n•  Visszatételkor: " + when (state.flipStack) {
            true -> "fordítsd át a köteget, mint egy könyv lapját."
            false -> "ne fordítsd át a köteget: a nyomtatott oldal maradjon felül."
            null -> "a profil eredeti útmutatója szerint."
        } +
        "\n•  Hátoldalak sorrendje: " + (if (state.backOrder == PageOrder.Ascending) "növekvő (2, 4, 6…)." else "fordított (…6, 4, 2).") +
        "\n•  Hátoldalak forgatása: " + (if (state.backRotationDegrees == 180) "180°." else "nincs.") + "\n\n" +
        if (isAssistant) "Új saját profilként mentem, az eredeti profil változatlan marad. A Profilok között be is küldheted a javítást."
        else "A második adag előtt mindig kiírom, hogyan tedd vissza a papírt. A beállítás a saját profiljaid közé is bekerül."

    /** The profile a passed test earned: the printer's own one, or a corrected copy of the source. */
    fun document(library: ProfileLibrary): ProfileDocument {
        check((stage as? Stage.Result)?.succeeded == true)
        if (source == null) {
            val id = "tesztelt-" + CalibrationState.slug(printer)
            val version = (library.personal.firstOrNull { it.id == id }?.version ?: 0) + 1
            return state.toDocument(
                printer, id, version, null, null, "A DuplexPrint nyomtatóbeállító varázsló sikeres tesztje alapján.", library.appVersion,
            )
        }
        val name = source.name.take(139)
        return state.toDocument(
            printer, library.freePersonalId(source.id.take(60).trimEnd('-') + "-javitott"), 1, "$name · javított",
            ProfileReference(source.id, source.version),
            "A(z) „$name” (${source.version}. változat) javítása a Profile Assistanttel.", library.appVersion,
        )
    }
}
