package com.voidstack.fitness.onboarding

import com.google.common.truth.Truth.assertThat
import com.voidstack.fitness.data.AppPreferences
import com.voidstack.fitness.data.HealthConnectSettings
import com.voidstack.fitness.data.UserSettingsRepository
import com.voidstack.fitness.database.mapper.UserSettings
import com.voidstack.fitness.domain.model.BmrFormula
import com.voidstack.fitness.healthconnect.FakeHealthConnectGateway
import com.voidstack.fitness.healthconnect.HealthConnectFixtures
import com.voidstack.fitness.healthconnect.HealthConnectPermissions
import com.voidstack.fitness.healthconnect.HealthConnectSdkStatus
import com.voidstack.fitness.testing.FakeSettingsPreferences
import com.voidstack.fitness.testing.FixedClock
import com.voidstack.fitness.testing.MainDispatcherRule
import io.mockk.coEvery
import io.mockk.mockk
import kotlinx.coroutines.test.runTest
import org.junit.Rule
import org.junit.Test

/**
 * The smart-scale import on the About you step: full, partial, empty, denied
 * and unavailable paths, plus the automatic enabling of ongoing sync.
 */
class OnboardingHealthConnectTest {

    @get:Rule
    val main = MainDispatcherRule()

    private val clock = FixedClock(millis = 1_733_011_200_000)

    private fun repo(): UserSettingsRepository {
        val repository = mockk<UserSettingsRepository>()
        coEvery { repository.current() } returns UserSettings.defaults()
        return repository
    }

    private fun viewModel(
        gateway: FakeHealthConnectGateway = FakeHealthConnectGateway(),
        preferences: FakeSettingsPreferences = FakeSettingsPreferences(),
    ) = OnboardingViewModel(repo(), preferences, clock, gateway)

    @Test
    fun `full import fills weight body fat and height and unlocks Katch-McArdle`() = runTest {
        val gateway = FakeHealthConnectGateway().apply {
            weights = listOf(HealthConnectFixtures.weight("w1", 70.4))
            bodyFat = listOf(HealthConnectFixtures.bodyFat("bf1", 18.2))
            heights = listOf(HealthConnectFixtures.height("h1", 178.0))
        }
        val preferences = FakeSettingsPreferences(
            AppPreferences(
                healthConnect = HealthConnectSettings(enabled = false, importScale = false),
            ),
        )
        val viewModel = viewModel(gateway, preferences)
        viewModel.goTo(OnboardingStep.ABOUT_YOU)
        assertThat(viewModel.state.value.healthConnectAvailable).isTrue()

        viewModel.onHealthConnectPermissionsResult(
            setOf(
                HealthConnectPermissions.READ_WEIGHT,
                HealthConnectPermissions.READ_BODY_FAT,
                HealthConnectPermissions.READ_HEIGHT,
            ),
        )

        val state = viewModel.state.value
        assertThat(state.weightInput).isEqualTo("70.4")
        assertThat(state.weightKg!!).isWithin(0.01).of(70.4)
        assertThat(state.bodyFatInput).isEqualTo("18.2")
        assertThat(state.bodyFatPercent!!).isWithin(0.01).of(18.2)
        assertThat(state.heightCmInput).isEqualTo("178")
        assertThat(state.heightFeetInput).isEqualTo("5")
        assertThat(state.heightInchesInput).isEqualTo("10.1")
        assertThat(state.heightCm!!).isWithin(0.05).of(178.0)
        assertThat(state.katchMcArdleUnlocked).isTrue()
        assertThat(state.formula).isEqualTo(BmrFormula.MIFFLIN_ST_JEOR)
        assertThat(state.healthConnectMessage)
            .isEqualTo("Imported 70.4 kg, 18.2% body fat and height 178 cm from Health Connect")
        assertThat(state.healthConnectImporting).isFalse()

        // Connecting in onboarding turns on master sync + smart-scale import so
        // later weigh-ins arrive without a trip to Settings.
        assertThat(preferences.current.healthConnect.enabled).isTrue()
        assertThat(preferences.current.healthConnect.importScale).isTrue()
    }

    @Test
    fun `weight-only partial import leaves body fat empty and Katch locked`() = runTest {
        val gateway = FakeHealthConnectGateway().apply {
            weights = listOf(HealthConnectFixtures.weight("w1", 82.5))
        }
        val preferences = FakeSettingsPreferences()
        val viewModel = viewModel(gateway, preferences)

        viewModel.onHealthConnectPermissionsResult(setOf(HealthConnectPermissions.READ_WEIGHT))

        val state = viewModel.state.value
        assertThat(state.weightInput).isEqualTo("82.5")
        assertThat(state.weightKg!!).isWithin(0.01).of(82.5)
        assertThat(state.bodyFatInput).isEmpty()
        assertThat(state.katchMcArdleUnlocked).isFalse()
        assertThat(state.heightCmInput).isEqualTo("170")
        assertThat(state.healthConnectMessage).isEqualTo("Imported 82.5 kg from Health Connect")
        assertThat(preferences.current.healthConnect.enabled).isTrue()
        assertThat(preferences.current.healthConnect.importScale).isTrue()
    }

    @Test
    fun `empty records show the no-records message and leave drafts alone`() = runTest {
        val gateway = FakeHealthConnectGateway()
        val preferences = FakeSettingsPreferences()
        val viewModel = viewModel(gateway, preferences)

        viewModel.onHealthConnectPermissionsResult(setOf(HealthConnectPermissions.READ_WEIGHT))

        val state = viewModel.state.value
        assertThat(state.healthConnectMessage).isEqualTo("No scale records found yet")
        assertThat(state.weightInput).isEqualTo("70")
        assertThat(state.bodyFatInput).isEmpty()
        assertThat(state.heightCmInput).isEqualTo("170")
        // Permission granted still counts as connected, so sync is enabled.
        assertThat(preferences.current.healthConnect.enabled).isTrue()
        assertThat(preferences.current.healthConnect.importScale).isTrue()
    }

    @Test
    fun `permission denied changes nothing and does not enable sync`() = runTest {
        val gateway = FakeHealthConnectGateway().apply {
            weights = listOf(HealthConnectFixtures.weight("w1", 70.4))
        }
        val preferences = FakeSettingsPreferences()
        val viewModel = viewModel(gateway, preferences)

        viewModel.onHealthConnectPermissionsResult(emptySet())

        val state = viewModel.state.value
        assertThat(state.healthConnectMessage).contains("not granted")
        assertThat(state.weightInput).isEqualTo("70")
        assertThat(state.healthConnectImporting).isFalse()
        assertThat(gateway.readCalls).isEqualTo(0)
        assertThat(preferences.current.healthConnect.enabled).isFalse()
    }

    @Test
    fun `sdk unavailable hides the card and import is a no-op`() = runTest {
        val gateway = FakeHealthConnectGateway().apply {
            status = HealthConnectSdkStatus.UNAVAILABLE
            weights = listOf(HealthConnectFixtures.weight("w1", 70.4))
        }
        val preferences = FakeSettingsPreferences()
        val viewModel = viewModel(gateway, preferences)
        assertThat(viewModel.state.value.healthConnectAvailable).isFalse()

        viewModel.onHealthConnectPermissionsResult(setOf(HealthConnectPermissions.READ_WEIGHT))

        assertThat(viewModel.state.value.weightInput).isEqualTo("70")
        assertThat(viewModel.state.value.healthConnectMessage).isNull()
        assertThat(gateway.readCalls).isEqualTo(0)
        assertThat(preferences.current.healthConnect.enabled).isFalse()
    }

    @Test
    fun `import respects the active independent unit selection`() = runTest {
        val gateway = FakeHealthConnectGateway().apply {
            weights = listOf(HealthConnectFixtures.weight("w1", 70.4))
            bodyFat = listOf(HealthConnectFixtures.bodyFat("bf1", 18.2))
            heights = listOf(HealthConnectFixtures.height("h1", 178.0))
        }
        val preferences = FakeSettingsPreferences()
        val viewModel = viewModel(gateway, preferences)
        // Metric weight (kg) with feet/inches height.
        viewModel.setHeightUnit(HeightUnit.FT_IN)

        viewModel.onHealthConnectPermissionsResult(setOf(HealthConnectPermissions.READ_WEIGHT))

        val state = viewModel.state.value
        assertThat(state.weightInput).isEqualTo("70.4")
        assertThat(state.heightFeetInput).isEqualTo("5")
        assertThat(state.heightInchesInput).isEqualTo("10.1")
        assertThat(state.healthConnectMessage).contains("height 5 ft 10.1 in")
    }
}
