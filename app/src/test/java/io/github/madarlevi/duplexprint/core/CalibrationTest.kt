package io.github.madarlevi.duplexprint.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** The same expectations as PrinterSetupTests of the Windows app. */
class CalibrationTest {
    private val start = CalibrationState.Initial

    @Test fun `page plan pairs sheets, pads an odd last front and follows both orders`() {
        val profile = PrintProfile.Default
        assertEquals(PagePlan(listOf(1), emptyList()), PagePlan.create(1, profile))
        assertEquals(PagePlan(listOf(1), listOf(2)), PagePlan.create(2, profile))
        assertEquals(PagePlan(listOf(1, 3, 5), listOf(2, 4, null)), PagePlan.create(5, profile))
        assertEquals(PagePlan(listOf(5, 3, 1), listOf(null, 4, 2)),
            PagePlan.create(5, profile.copy(frontOrder = PageOrder.Descending, backOrder = PageOrder.Descending)))
    }

    @Test fun `every answer changes exactly what it should`() {
        assertEquals(start, start.apply(BackObservation.Correct))
        assertEquals(start.copy(backRotationDegrees = 180), start.apply(BackObservation.UpsideDown))
        assertEquals(start, start.apply(BackObservation.UpsideDown).apply(BackObservation.UpsideDown))
        assertEquals(start.copy(backOrder = PageOrder.Descending), start.apply(BackObservation.WrongSheet))
        assertEquals(start.copy(backOrder = PageOrder.Descending, backRotationDegrees = 180), start.apply(BackObservation.WrongSheetUpsideDown))
        val same = start.apply(BackObservation.SameSide)
        assertEquals(CalibrationState(false, PageOrder.Descending, 0), same)
        assertEquals(CalibrationState.KEEP_INSTRUCTIONS, same.instructions)
        assertTrue("180°" in start.apply(BackObservation.UpsideDown).describeChangesFrom(start).single())
        assertEquals(2, same.describeChangesFrom(start).size)
    }

    @Test fun `a saved profile reopens where it left off, a hand-written one does not`() {
        val state = CalibrationState(false, PageOrder.Descending, 180)
        assertEquals(state, CalibrationState.from(state.toProfile("HP ő & printer")))
        assertEquals(start, CalibrationState.from(PrintProfile.Default))
        val long = state.toProfile("x".repeat(400))
        assertTrue(long.name.length <= 150 && long.printerModel.length == 150)
        assertEquals("hp-laserjet-4250-iroda", CalibrationState.slug("HP LaserJet 4250 (Iroda)"))
        assertEquals("epson-uveghaz", CalibrationState.slug("Épson Üvegház"))
        assertEquals("nyomtato", CalibrationState.slug("???"))
    }

    @Test fun `wizard corrects, checks again and only then has a profile to save`() = withLibrary { library ->
        var flow = SetupFlow(start, printer = "Mock B").frontsSent().backsSent().answer(BackObservation.UpsideDown)
        assertTrue("180°" in (flow.stage as SetupFlow.Stage.Result).text)
        assertEquals(false, (flow.stage as SetupFlow.Stage.Result).succeeded)
        flow = flow.frontsSent().backsSent().answer(BackObservation.Correct)
        assertEquals(2, flow.round)
        val document = library.savePersonal(flow.document(library))
        assertEquals("tesztelt-mock-b", document.id)
        assertEquals(180, document.settings.backRotationDegrees)
        assertEquals(ModelStatus.Verified, document.bestStatus)
        assertEquals("a repeated setup raises the version", 2, flow.document(library).version)
    }

    @Test fun `something else repeats the test without changing the setting`() {
        val flow = SetupFlow(start).frontsSent().backsSent().answer(null)
        assertEquals(start, flow.state)
        assertEquals(false, (flow.stage as SetupFlow.Stage.Result).succeeded)
    }

    @Test fun `assistant keeps the profile's own text until a test shows it must change`() = withLibrary { library ->
        val source = sample("kozossegi", 3)
        val asked = SetupFlow(CalibrationState.forAssistant(source.toPrintProfile()), source, "Mock").askProblem()
        assertNull(asked.state.flipStack)
        assertEquals(source.settings.reinsertionInstructions, asked.answer(BackObservation.UpsideDown).state.instructions)
        val flip = asked.answer(BackObservation.SameSide)
        assertEquals(SetupFlow.Stage.Flip, flip.stage)
        val fixed = flip.answerFlip(turnedOver = true)
        assertEquals(CalibrationState.KEEP_INSTRUCTIONS, fixed.state.instructions)
        val saved = fixed.frontsSent().backsSent().answer(BackObservation.Correct).document(library)
        assertEquals("kozossegi-javitott", saved.id)
        assertEquals(ProfileReference("kozossegi", 3), saved.basedOn)
    }
}
