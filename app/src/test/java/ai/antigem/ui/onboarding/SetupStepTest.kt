package ai.antigem.ui.onboarding

import org.junit.Assert.assertEquals
import org.junit.Test

class SetupStepTest {
    @Test
    fun setupInterruptedOnTheRemovedStepResumesAtCompletion() {
        assertEquals(SetupStep.DONE, restoredSetupStep("SAFETY"))
        assertEquals(SetupStep.DONE, restoredSetupStep("DONE"))
        assertEquals(SetupStep.LOOK, restoredSetupStep("LOOK"))
    }
}
