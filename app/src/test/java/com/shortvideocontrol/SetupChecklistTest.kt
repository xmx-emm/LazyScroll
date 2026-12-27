package com.shortvideocontrol

import com.shortvideocontrol.util.OnboardingFlow
import com.shortvideocontrol.util.SetupChecklist
import com.shortvideocontrol.util.SetupChecklist.Step
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SetupChecklistTest {

    private fun state(
        gamepad: Boolean = true,
        a11y: Boolean = true,
        overlay: Boolean? = null,
        notification: Boolean? = null,
        battery: Boolean = true,
    ) = SetupChecklist.State(gamepad, a11y, overlay, notification, battery)

    @Test
    fun android14PlusHidesOverlayAndOldAndroidHidesNotification() {
        val modern = SetupChecklist.evaluate(state(overlay = null, notification = true))
        assertEquals(listOf(Step.GAMEPAD, Step.ACCESSIBILITY, Step.NOTIFICATION, Step.BATTERY), modern.items.map { it.step })

        val legacy = SetupChecklist.evaluate(state(overlay = true, notification = null))
        assertEquals(listOf(Step.GAMEPAD, Step.ACCESSIBILITY, Step.OVERLAY, Step.BATTERY), legacy.items.map { it.step })
    }

    @Test
    fun accessibilityIsTheOnlyRequiredStepAndIsSuggestedFirst() {
        val summary = SetupChecklist.evaluate(state(gamepad = false, a11y = false, battery = false))
        assertEquals(listOf(Step.ACCESSIBILITY), summary.items.filter { it.required }.map { it.step })
        assertEquals(Step.ACCESSIBILITY, summary.next)
        assertFalse(summary.canStartControl)
        assertEquals(0, summary.doneCount)
    }

    @Test
    fun optionalGapsDoNotBlockStartingControl() {
        val summary = SetupChecklist.evaluate(state(gamepad = false, battery = false, notification = false))
        assertTrue(summary.canStartControl)
        assertFalse(summary.allDone)
        assertEquals(Step.GAMEPAD, summary.next)
        assertEquals(1, summary.doneCount)
        assertEquals(4, summary.totalCount)
    }

    @Test
    fun autostartIsListedOnlyWhenItsStateIsReadable() {
        assertFalse(SetupChecklist.evaluate(state()).items.any { it.step == Step.AUTOSTART })
        val off = SetupChecklist.evaluate(state().copy(autostartEnabled = false))
        assertEquals(Step.AUTOSTART, off.next)
        assertTrue(off.canStartControl)
        assertTrue(SetupChecklist.evaluate(state().copy(autostartEnabled = true)).allDone)
    }

    @Test
    fun finishedStepsAreHiddenUntilExpanded() {
        val summary = SetupChecklist.evaluate(state(gamepad = false, overlay = true, battery = false))
        assertEquals(listOf(Step.GAMEPAD, Step.BATTERY), summary.visibleItems(expanded = false).map { it.step })
        assertEquals(summary.items, summary.visibleItems(expanded = true))
        assertTrue(SetupChecklist.evaluate(state()).visibleItems(expanded = false).isEmpty())
    }

    @Test
    fun everythingDoneHasNoNextStep() {
        val summary = SetupChecklist.evaluate(state(overlay = true, notification = true))
        assertTrue(summary.allDone)
        assertNull(summary.next)
        assertEquals(summary.totalCount, summary.doneCount)
    }

    @Test
    fun onboardingPagesIncludeOverlayOnlyWhenNeeded() {
        assertTrue(OnboardingFlow.Page.OVERLAY in OnboardingFlow.pages(needsOverlayStep = true))
        assertFalse(OnboardingFlow.Page.OVERLAY in OnboardingFlow.pages(needsOverlayStep = false))
        assertEquals(OnboardingFlow.Page.WELCOME, OnboardingFlow.pages(false).first())
        assertEquals(OnboardingFlow.Page.START, OnboardingFlow.pages(false).last())
    }

    @Test
    fun onboardingAutoShowsOnlyForFreshSetups() {
        assertTrue(OnboardingFlow.shouldAutoShow(onboardingDone = false, accessibilityEnabled = false))
        assertFalse(OnboardingFlow.shouldAutoShow(onboardingDone = true, accessibilityEnabled = false))
        assertFalse(OnboardingFlow.shouldAutoShow(onboardingDone = false, accessibilityEnabled = true))
    }
}
