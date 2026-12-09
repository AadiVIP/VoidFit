package com.voidstack.fitness.diary

import com.google.common.truth.Truth.assertThat
import com.voidstack.fitness.database.mapper.DiaryEntryModel
import com.voidstack.fitness.database.mapper.UserSettings
import com.voidstack.fitness.diary.model.DiaryDay
import com.voidstack.fitness.domain.calc.DiaryCalculator
import com.voidstack.fitness.domain.model.Nutrients
import com.voidstack.fitness.goals.GoalsProvider
import com.voidstack.fitness.goals.TargetEngine
import com.voidstack.fitness.testing.FixedClock
import com.voidstack.fitness.testing.MainDispatcherRule
import com.voidstack.fitness.tracking.TrackingRepository
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import kotlinx.datetime.LocalDate
import org.junit.Rule
import org.junit.Test

/**
 * Diary date navigation and the time-edit contract.
 *
 * The time picker hands the ViewModel an hour and minute; a value that rolls past
 * midnight must not silently move the entry to another day, because the user is
 * looking at the current one.
 */
class DiaryViewModelTest {

    @get:Rule
    val main = MainDispatcherRule()

    private val clock = FixedClock(millis = 1_733_140_800_000) // 2024-12-02T12:00Z
    private val today = LocalDate(2024, 12, 2)

    private class Harness(
        val vm: DiaryViewModel,
        val repository: DiaryRepository,
        val tracking: TrackingRepository,
    )

    /**
     * Builds a ViewModel whose state actually emits. A bare mock repository would
     * leave the `combine` waiting forever, so each input is a one-element flow.
     * The collector lives in `backgroundScope`, which the test runtime cancels.
     */
    private fun TestScope.harness(): Harness {
        val targets = TargetEngine.targetsFor(UserSettings.defaults(), today)
        val day = DiaryDay(
            date = today,
            targets = targets,
            summary = DiaryCalculator.summarize(targets, emptyList(), 0.0, 0),
            entries = emptyList(),
            meals = emptyList(),
            waterMl = 0,
            exerciseKcal = 0.0,
        )
        val repository = mockk<DiaryRepository>(relaxed = true)
        every { repository.observeDay(any(), any(), any(), any()) } returns flowOf(day)
        val tracking = mockk<TrackingRepository>(relaxed = true)
        every { tracking.startOfDay(any()) } returns 1_000_000L
        every { tracking.observeExercise(any()) } returns flowOf(0.0)
        every { tracking.observeWater(any()) } returns flowOf(0)
        val goals = mockk<GoalsProvider>(relaxed = true)
        every { goals.targets(any()) } returns flowOf(targets)

        val vm = DiaryViewModel(repository, tracking, goals, clock)
        backgroundScope.launch { vm.state.collect {} }
        advanceUntilIdle()
        return Harness(vm, repository, tracking)
    }

    private fun entry(date: LocalDate = today): DiaryEntryModel = DiaryEntryModel(
        id = "e1",
        date = date,
        timestamp = 0,
        meal = "Lunch",
        mealPosition = 1,
        foodId = null,
        foodName = "Soup",
        brand = null,
        quantity = 1.0,
        unit = "serving",
        grams = 250.0,
        servings = 1.0,
        nutrients = Nutrients(caloriesKcal = 200.0),
        isQuickAdd = false,
        source = "CORE",
        notes = null,
        clientRecordId = null,
        createdAt = 0,
        updatedAt = 0,
    )

    @Test
    fun `starts on today and steps one day at a time`() = runTest {
        val vm = harness().vm
        assertThat(vm.date.value).isEqualTo(today)

        vm.nextDay()
        assertThat(vm.date.value).isEqualTo(LocalDate(2024, 12, 3))

        vm.previousDay()
        vm.previousDay()
        assertThat(vm.date.value).isEqualTo(LocalDate(2024, 12, 1))

        vm.today()
        assertThat(vm.date.value).isEqualTo(today)
    }

    @Test
    fun `jumping to an arbitrary date works and does not mutate the clock`() = runTest {
        val vm = harness().vm
        vm.setDate(LocalDate(2023, 1, 15))
        assertThat(vm.date.value).isEqualTo(LocalDate(2023, 1, 15))
        assertThat(clock.today()).isEqualTo(today)
    }

    @Test
    fun `the diary marks today as today and past dates as not`() = runTest {
        val vm = harness().vm
        assertThat(vm.state.value.isToday).isTrue()

        vm.setDate(LocalDate(2024, 11, 30))
        advanceUntilIdle()

        assertThat(vm.state.value.isToday).isFalse()
        assertThat(vm.state.value.date).isEqualTo(LocalDate(2024, 11, 30))
    }

    @Test
    fun `retiming within the day uses the selected hour and minute`() = runTest {
        val harness = harness()

        harness.vm.retimeEntry(entry(), hour = 14, minute = 30)
        advanceUntilIdle()

        coVerify {
            harness.repository.retimeEntry(
                "e1",
                1_000_000L + (14 * 60 + 30) * 60_000L,
                any(),
            )
        }
        assertThat(harness.vm.state.value.message?.text).isEqualTo("Time updated")
    }

    @Test
    fun `out-of-range times are clamped instead of moving to another day`() = runTest {
        val harness = harness()

        harness.vm.retimeEntry(entry(), hour = 25, minute = 90)
        advanceUntilIdle()

        coVerify {
            harness.repository.retimeEntry("e1", 1_000_000L + (23 * 60 + 59) * 60_000L, any())
        }
    }

    @Test
    fun `moving an entry reports the destination meal`() = runTest {
        val harness = harness()

        harness.vm.moveEntry(entry(), "Dinner")
        advanceUntilIdle()

        coVerify { harness.repository.moveEntry("e1", "Dinner", any()) }
        assertThat(harness.vm.state.value.message?.text).isEqualTo("Moved to Dinner")
    }

    @Test
    fun `deleting an entry names it in the confirmation`() = runTest {
        val harness = harness()

        harness.vm.deleteEntry(entry())
        advanceUntilIdle()

        coVerify { harness.repository.deleteEntry("e1") }
        assertThat(harness.vm.state.value.message?.text).isEqualTo("Removed Soup")
    }
}
