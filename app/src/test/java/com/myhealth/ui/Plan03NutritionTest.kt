package com.myhealth.ui

import androidx.lifecycle.SavedStateHandle
import com.google.common.truth.Truth.assertThat
import com.myhealth.data.db.entity.IngredientEntity
import com.myhealth.data.off.OffClient
import com.myhealth.data.off.OffMapper
import com.myhealth.data.off.OffProductDto
import com.myhealth.data.off.OffThrottle
import com.myhealth.data.repository.FakeMealDao
import com.myhealth.data.repository.FakeMealIngredientDao
import com.myhealth.data.repository.RoomMealRepository
import com.myhealth.data.time.PlatformClock
import com.myhealth.domain.model.AppSettings
import com.myhealth.domain.model.Ingredient
import com.myhealth.domain.model.MacroTotals
import com.myhealth.domain.model.MealLog
import com.myhealth.domain.model.MealLogItem
import com.myhealth.domain.model.MealSlot
import com.myhealth.domain.model.MeasureBasis
import com.myhealth.domain.model.QuantityUnit
import com.myhealth.domain.repository.IngredientRepository
import com.myhealth.domain.repository.MealItemInput
import com.myhealth.domain.repository.MealRepository
import com.myhealth.domain.repository.NutritionRepository
import com.myhealth.domain.repository.QuickAddInput
import com.myhealth.domain.repository.SettingsRepository
import com.myhealth.domain.util.AppError
import com.myhealth.domain.util.Outcome
import com.myhealth.ui.nutrition.AddFoodViewModel
import com.myhealth.ui.nutrition.NutritionUiState
import com.myhealth.ui.nutrition.NutritionViewModel
import com.myhealth.ui.nutrition.SlotSection
import com.myhealth.ui.nutrition.quickChipsFor
import com.myhealth.ui.nutrition.shouldShowMealHeader
import io.ktor.client.HttpClient
import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.respond
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.http.headersOf
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import kotlinx.coroutines.launch
import kotlinx.datetime.TimeZone
import org.junit.After
import org.junit.Before
import org.junit.Test

/** Unit tests for Plan 03: quick add, multi-item basket, slot ops, OFF search, water past-day fix. */
@OptIn(ExperimentalCoroutinesApi::class)
class Plan03NutritionTest {

    private val testDispatcher = StandardTestDispatcher()
    // 2024-10-04T12:00:00Z -> epochDay 20000
    private val clock: PlatformClock = java.time.Clock.fixed(
        java.time.Instant.ofEpochMilli(20_000L * 86_400_000L + 12 * 3_600_000L),
        java.time.ZoneOffset.UTC,
    )

    @Before
    fun setUp() {
        Dispatchers.setMain(testDispatcher)
    }

    @After
    fun tearDown() {
        Dispatchers.resetMain()
    }

    private fun sampleIngredientEntity(id: Long, name: String) = IngredientEntity(
        id = id,
        name = name,
        brand = null,
        barcode = null,
        basis = MeasureBasis.PER_100G,
        pieceGrams = null,
        servingGrams = 50.0,
        servingLabel = "1 scoop",
        kcal = 370.0,
        proteinG = 13.0,
        carbsG = 60.0,
        sugarG = 1.0,
        fatG = 7.0,
        satFatG = 1.2,
        fiberG = 10.0,
        saltG = 0.02,
        sodiumG = 0.008,
        isFavorite = false,
        source = "MANUAL",
        offProductJson = null,
        lastUsedAtMillis = null,
        useCount = 0,
        archived = false,
        createdAtMillis = 0L,
        updatedAtMillis = 0L,
    )

    private fun sampleIngredient(id: Long, name: String) = Ingredient(
        id = id,
        name = name,
        brand = null,
        barcode = null,
        basis = MeasureBasis.PER_100G,
        pieceGrams = null,
        servingGrams = 50.0,
        servingLabel = "1 scoop",
        kcal = 370.0,
        proteinG = 13.0,
        carbsG = 60.0,
        sugarG = 1.0,
        fatG = 7.0,
        satFatG = 1.2,
        fiberG = 10.0,
        saltG = 0.02,
        sodiumG = 0.008,
        isFavorite = false,
        source = "MANUAL",
        offProductJson = null,
        lastUsedAtMillis = null,
        useCount = 0,
        archived = false,
        createdAtMillis = 0L,
        updatedAtMillis = 0L,
    )

    @Test
    fun quickAddLogsWithoutCreatingIngredientAndSumsIntoDay() = runTest {
        val mealDao = FakeMealDao()
        val ingDao = FakeMealIngredientDao()
        val repo = RoomMealRepository(mealDao, ingDao, clock, Dispatchers.Unconfined)

        val res = repo.logQuickAdd(
            day = 20_000L,
            slot = MealSlot.DINNER,
            input = QuickAddInput(name = "Restaurant curry", kcal = 720.0, proteinG = 30.0, carbsG = 85.0, fatG = 28.0),
        )
        assertThat(res).isInstanceOf(Outcome.Ok::class.java)
        assertThat(ingDao.rows.value).isEmpty()

        val logs = repo.observeDay(20_000L).first()
        assertThat(logs).hasSize(1)
        val item = logs.single().items.single()
        assertThat(item.ingredientId).isNull()
        assertThat(item.nameSnapshot).isEqualTo("Restaurant curry")
        assertThat(item.kcal).isWithin(0.01).of(720.0)
        assertThat(item.proteinG).isWithin(0.01).of(30.0)
    }

    @Test
    fun slotOperationsCopyMoveSaveTemplateAndLastLoggedQuantity() = runTest {
        val mealDao = FakeMealDao()
        val ingDao = FakeMealIngredientDao()
        ingDao.upsert(sampleIngredientEntity(1L, "Rolled oats"))
        ingDao.upsert(sampleIngredientEntity(2L, "Blueberries"))
        val repo = RoomMealRepository(mealDao, ingDao, clock, Dispatchers.Unconfined)

        // Log breakfast on day 19_999 and dinner on day 19_999
        repo.logMeal(
            day = 19_999L,
            slot = MealSlot.BREAKFAST,
            items = listOf(MealItemInput(1L, 80.0, QuantityUnit.G), MealItemInput(2L, 100.0, QuantityUnit.G)),
        )
        repo.logQuickAdd(19_999L, MealSlot.BREAKFAST, QuickAddInput("Honey drizzle", 60.0))
        repo.logQuickAdd(19_999L, MealSlot.DINNER, QuickAddInput("Pizza", 900.0))

        // Last logged quantity memory
        assertThat(repo.lastLoggedQuantity(1L)).isEqualTo(80.0 to QuantityUnit.G)

        // Copy only breakfast slot to day 20_000
        val copied = repo.copySlot(19_999L, MealSlot.BREAKFAST, 20_000L, MealSlot.BREAKFAST)
        assertThat((copied as Outcome.Ok).value).isEqualTo(2)
        val todayLogs = repo.observeDay(20_000L).first()
        assertThat(todayLogs.map { it.slot }.distinct()).containsExactly(MealSlot.BREAKFAST)

        // Save breakfast slot as template -> skips 1 quick-add item and keeps 2 ingredient items
        val savedTpl = repo.saveSlotAsTemplate(20_000L, MealSlot.BREAKFAST, "Morning Oats", servings = 1.0)
        val tplRes = (savedTpl as Outcome.Ok).value
        assertThat(tplRes.skippedQuickAddCount).isEqualTo(1)
        val tpl = repo.getTemplate(tplRes.templateId)
        assertThat(tpl!!.items).hasSize(2)

        // Move a meal to LUNCH
        val firstLogId = todayLogs.first().id
        repo.moveMeal(firstLogId, 20_000L, MealSlot.LUNCH)
        assertThat(repo.getLog(firstLogId)!!.slot).isEqualTo(MealSlot.LUNCH)

        // Clear LUNCH leaves BREAKFAST intact
        repo.clearSlot(20_000L, MealSlot.LUNCH)
        val afterClear = repo.observeDay(20_000L).first()
        assertThat(afterClear.none { it.slot == MealSlot.LUNCH }).isTrue()
        assertThat(afterClear.any { it.slot == MealSlot.BREAKFAST }).isTrue()
    }

    @Test
    fun offSearchUsesLocalizedNamesAndRespectsThrottle() = runTest {
        val settings = mockk<SettingsRepository> {
            every { settings } returns flowOf(AppSettings(offUserAgentContact = "test@example.org"))
        }
        val body = """
            {
              "count": 2,
              "products": [
                {
                  "code": "4001",
                  "product_name": "",
                  "product_name_de": "Haferflocken",
                  "brands": "Kölln, Other",
                  "nutriments": {"energy-kcal_100g": 370, "proteins_100g": 13.5}
                },
                {
                  "code": "4002",
                  "product_name": "",
                  "nutriments": {"energy-kcal_100g": 100}
                }
              ]
            }
        """.trimIndent()
        val engine = MockEngine {
            respond(body, HttpStatusCode.OK, headersOf(HttpHeaders.ContentType, "application/json"))
        }
        val client = OffClient(settings, OffThrottle(), HttpClient(engine), baseUrl = "https://off.test", io = Dispatchers.Unconfined)
        val hits = (client.search("haferflocken") as Outcome.Ok).value
        // Blank-name product 4002 is filtered out; 4001 falls back to product_name_de
        assertThat(hits).hasSize(1)
        assertThat(hits.single().name).isEqualTo("Haferflocken")
        assertThat(hits.single().brand).isEqualTo("Kölln")
        assertThat(hits.single().facts.energyKcal.value).isEqualTo(370.0)

        // English fallback also works
        assertThat(OffMapper.bestName(OffProductDto(productNameEn = "Oats"))).isEqualTo("Oats")

        // Empty throttle returns THROTTLED
        val throttled = OffClient(settings, OffThrottle(permitsPerMinute = 0), HttpClient(engine), io = Dispatchers.Unconfined)
            .search("oats")
        assertThat(throttled).isEqualTo(Outcome.Err(AppError.Network(OffClient.THROTTLED, null)))
    }

    @Test
    fun addFoodBasketLogsAtomicallyAndPrefillsLastUsedQuantity() = runTest(testDispatcher) {
        val mealDao = FakeMealDao()
        val ingDao = FakeMealIngredientDao()
        ingDao.upsert(sampleIngredientEntity(1L, "Rolled oats"))
        ingDao.upsert(sampleIngredientEntity(2L, "Milk"))
        val mealRepo = RoomMealRepository(mealDao, ingDao, clock, testDispatcher)
        val ingRepo = mockk<IngredientRepository>(relaxed = true) {
            every { observeRecent(any()) } returns flowOf(emptyList())
            every { observeFavorites() } returns flowOf(emptyList())
            every { search(any(), any()) } returns flowOf(emptyList())
        }

        val vm = AddFoodViewModel(20_000L, MealSlot.BREAKFAST, mealRepo, ingRepo)
        val oats = sampleIngredient(1L, "Rolled oats")
        val milk = sampleIngredient(2L, "Milk")

        vm.select(oats)
        advanceUntilIdle()
        vm.setQuantity(75.0)
        vm.addToBasket()

        vm.select(milk)
        advanceUntilIdle()
        vm.setQuantity(200.0)
        vm.addToBasket()

        vm.logBasket()
        advanceUntilIdle()

        val logs = mealRepo.observeDay(20_000L).first()
        assertThat(logs).hasSize(1)
        assertThat(logs.single().items).hasSize(2)

        // Next visit: selecting oats prefills last-used 75 g
        val vm2 = AddFoodViewModel(20_001L, MealSlot.BREAKFAST, mealRepo, ingRepo)
        val collectJob = backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { vm2.state.collect {} }
        vm2.select(oats)
        advanceUntilIdle()
        assertThat(vm2.state.value.quantity).isWithin(0.01).of(75.0)
        collectJob.cancel()
    }

    @Test
    fun waterPastDayOmitsTimestampAndHeaderSuppressionWorks() = runTest(testDispatcher) {
        val mealRepo = mockk<MealRepository>(relaxed = true) {
            every { observeDay(any()) } returns flowOf(emptyList())
        }
        val nutritionRepo = mockk<NutritionRepository>(relaxed = true) {
            every { observeTarget(any()) } returns flowOf(null)
            every { observeWaterTotalMl(any()) } returns flowOf(0)
            every { observeWaterLogs(any()) } returns flowOf(emptyList())
            coEvery { addWater(any(), any(), any()) } returns Outcome.Ok(1L)
        }
        val ingRepo = mockk<IngredientRepository>(relaxed = true)

        // Viewing yesterday (19_999 while clock is on 20_000) -> minuteOfDay must be null
        val vm = NutritionViewModel(
            initialDay = 19_999L,
            mealRepo = mealRepo,
            nutritionRepo = nutritionRepo,
            ingredientRepo = ingRepo,
            clock = clock,
            savedState = SavedStateHandle(),
        )
        vm.addWater(250)
        advanceUntilIdle()
        coVerify { nutritionRepo.addWater(19_999L, 250, null) }

        // Duplicate single-item meal header is suppressed
        val singleItem = MealLogItem(1L, 1L, 1L, "Oats", 80.0, QuantityUnit.G, 296.0, 10.0, 48.0, 1.0, 6.0, 1.0, 8.0, 0.0)
        val duplicateLog = MealLog(1L, 20_000L, null, MealSlot.BREAKFAST, "Oats", null, null, listOf(singleItem), 0L, 0L)
        val multiLog = duplicateLog.copy(name = "Porridge", items = listOf(singleItem, singleItem.copy(id = 2L, nameSnapshot = "Milk")))
        assertThat(shouldShowMealHeader(duplicateLog)).isFalse()
        assertThat(shouldShowMealHeader(multiLog)).isTrue()

        // Fraction chips appear when SERVING is active
        val chips = quickChipsFor(sampleIngredient(1L, "Oats"), QuantityUnit.SERVING)
        assertThat(chips.map { it.label }).containsAtLeast("0.5×", "1.5×", "2×")

        // Empty optional slots collapse while filled optional slot stays visible
        val ui = NutritionUiState(
            sections = MealSlot.entries.map { slot ->
                if (slot == MealSlot.PRE_WORKOUT) {
                    SlotSection(slot, listOf(duplicateLog.copy(slot = slot)), MacroTotals.ZERO)
                } else {
                    SlotSection(slot, emptyList(), MacroTotals.ZERO)
                }
            },
        )
        assertThat(ui.visibleSections.map { it.slot }).containsExactly(
            MealSlot.BREAKFAST,
            MealSlot.LUNCH,
            MealSlot.DINNER,
            MealSlot.PRE_WORKOUT,
        )
        assertThat(ui.collapsedOptionalSlots).doesNotContain(MealSlot.PRE_WORKOUT)
        assertThat(ui.collapsedOptionalSlots).contains(MealSlot.MORNING_SNACK)
    }
}
