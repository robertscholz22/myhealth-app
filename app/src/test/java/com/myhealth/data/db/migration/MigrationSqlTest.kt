package com.myhealth.data.db.migration

import com.google.common.truth.Truth.assertThat
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Test
import java.io.File

/**
 * The unit-testable half of the `MIGRATION_5_6` (P14.1) and `MIGRATION_6_7` (P16.1) guarantees.
 *
 * `MyHealthDatabaseTest.migration_5_to_6_…` replays the real upgrade, but it needs a device and
 * there is none on this machine (§0.3). What *can* be checked here, without a device, is the thing
 * that actually breaks a migration: the SQL in `Migrations.kt` drifting away from the schema Room
 * exported. So this test parses the exported schema JSON and compares the statements character
 * for character
 * against the source of the migration — the same comparison `runMigrationsAndValidate` makes at
 * runtime, minus the execution.
 *
 * The source is read rather than executed because a `Migration { db -> … }` lambda has no
 * inspectable statement list; Kotlin's `"…" + "…"` concatenations are flattened first.
 */
class MigrationSqlTest {

    @Test
    fun migration_5_to_6_creates_the_three_strength_tables_with_room_s_own_sql() {
        val entities = exportedEntities(6)
        val sql = flattenedMigrationSource()

        listOf("strength_workout", "strength_workout_exercise", "strength_set_log").forEach { table ->
            assertThat(sql).contains(createSqlOf(entities, table))
            indexSqlOf(entities, table).forEach { assertThat(sql).contains(it) }
        }
    }

    @Test
    fun migration_5_to_6_adds_the_workout_foreign_key_and_its_index_to_planned_session() {
        val entities = exportedEntities(6)
        val plannedSession = createSqlOf(entities, "planned_session")
        val sql = flattenedMigrationSource()

        // Room's exported schema declares the FK …
        assertThat(plannedSession).contains(
            "FOREIGN KEY(`workoutId`) REFERENCES `strength_workout`(`id`) " +
                "ON UPDATE NO ACTION ON DELETE SET NULL",
        )
        assertThat(plannedSession).contains("`structureJson` TEXT")
        assertThat(plannedSession).contains("`workoutId` INTEGER")

        // … and the migration adds exactly that column, with the same reference and the same index
        // name, through `ALTER TABLE` rather than by recreating the table (§6.4 row 6).
        assertThat(sql).contains(
            "ALTER TABLE `planned_session` ADD COLUMN `workoutId` INTEGER " +
                "REFERENCES `strength_workout`(`id`) ON DELETE SET NULL",
        )
        assertThat(sql).contains("ALTER TABLE `planned_session` ADD COLUMN `structureJson` TEXT")
        assertThat(indexSqlOf(entities, "planned_session"))
            .contains("CREATE INDEX IF NOT EXISTS `idx_planned_workout` ON `planned_session` (`workoutId`)")
        assertThat(sql).contains(
            "CREATE INDEX IF NOT EXISTS `idx_planned_workout` ON `planned_session` (`workoutId`)",
        )
        // The fallback was not needed, so the table is never rebuilt.
        assertThat(sql).doesNotContain("planned_session_new")
    }

    @Test
    fun migration_5_to_6_adds_every_new_column_of_profile_and_suggested_session() {
        val entities = exportedEntities(6)
        val sql = flattenedMigrationSource()

        assertThat(createSqlOf(entities, "profile")).contains("`hrZoneBoundsJson` TEXT")
        assertThat(createSqlOf(entities, "profile")).contains("`lactateThresholdHrManual` INTEGER")
        assertThat(createSqlOf(entities, "suggested_session")).contains("`targetPaceSecPerKm` INTEGER")
        assertThat(createSqlOf(entities, "suggested_session")).contains("`workoutTemplateId` TEXT")

        listOf(
            "ALTER TABLE `profile` ADD COLUMN `hrZoneBoundsJson` TEXT",
            "ALTER TABLE `profile` ADD COLUMN `lactateThresholdHrManual` INTEGER",
            "ALTER TABLE `suggested_session` ADD COLUMN `targetPaceSecPerKm` INTEGER",
            "ALTER TABLE `suggested_session` ADD COLUMN `structureJson` TEXT",
            "ALTER TABLE `suggested_session` ADD COLUMN `workoutTemplateId` TEXT",
        ).forEach { assertThat(sql).contains(it) }
    }

    /**
     * P16.1: `exercise_progress` plus the two nullable columns, all added in place. The table's
     * primary key is the catalog id, a `TEXT` key, so the statement Room exports is compared
     * character for character rather than assumed to look like the other `CREATE TABLE`s.
     */
    @Test
    fun migration_6_to_7_adds_the_exercise_progress_table_and_the_two_columns() {
        val entities = exportedEntities(7)
        val sql = flattenedMigrationSource()

        assertThat(sql).contains(createSqlOf(entities, "exercise_progress"))
        assertThat(createSqlOf(entities, "exercise_progress")).contains("PRIMARY KEY(`exerciseId`)")
        assertThat(indexSqlOf(entities, "exercise_progress")).isEmpty()

        assertThat(createSqlOf(entities, "profile")).contains("`availableEquipmentJson` TEXT")
        assertThat(createSqlOf(entities, "strength_set_log")).contains("`feedback` TEXT")
        listOf(
            "ALTER TABLE `profile` ADD COLUMN `availableEquipmentJson` TEXT",
            "ALTER TABLE `strength_set_log` ADD COLUMN `feedback` TEXT",
        ).forEach { assertThat(sql).contains(it) }
        // Additive only: no table is rebuilt on the way to 7.
        assertThat(sql).doesNotContain("exercise_progress_new")
    }

    /**
     * P19 (0.8.0): three additive columns; the two booleans carry a SQL `DEFAULT 1` so every
     * existing goal stays a race and every existing workout stays in the suggestion pool.
     */
    @Test
    fun migration_7_to_8_adds_the_three_p19_columns_with_their_defaults() {
        val entities = exportedEntities(8)
        val sql = flattenedMigrationSource()
        assertThat(createSqlOf(entities, "goal")).contains("`isRace` INTEGER NOT NULL DEFAULT 1")
        assertThat(createSqlOf(entities, "strength_workout")).contains("`useInSuggestions` INTEGER NOT NULL DEFAULT 1")
        assertThat(createSqlOf(entities, "suggested_session")).contains("`workoutId` INTEGER")
        listOf(
            "ALTER TABLE `goal` ADD COLUMN `isRace` INTEGER NOT NULL DEFAULT 1",
            "ALTER TABLE `strength_workout` ADD COLUMN `useInSuggestions` INTEGER NOT NULL DEFAULT 1",
            "ALTER TABLE `suggested_session` ADD COLUMN `workoutId` INTEGER",
        ).forEach { assertThat(sql).contains(it) }
        assertThat(schemaFile(7).readText()).doesNotContain("useInSuggestions")
    }

    /** P24: one additive column; `DEFAULT 1` keeps every existing template a single serving. */
    @Test
    fun migration_8_to_9_adds_meal_template_servings_defaulting_to_one() {
        assertThat(createSqlOf(exportedEntities(9), "meal_template")).contains("`servings` REAL NOT NULL DEFAULT 1")
        assertThat(flattenedMigrationSource())
            .contains("ALTER TABLE `meal_template` ADD COLUMN `servings` REAL NOT NULL DEFAULT 1")
        assertThat(createSqlOf(exportedEntities(8), "meal_template")).doesNotContain("servings")
    }

    /** Calendar import: two nullable columns, so every existing event stays "made in the app". */
    @Test
    fun migration_9_to_10_adds_the_external_source_of_an_event() {
        val v10 = createSqlOf(exportedEntities(10), "calendar_event")
        assertThat(v10).contains("`externalSource` TEXT")
        assertThat(v10).contains("`externalId` TEXT")
        listOf(
            "ALTER TABLE `calendar_event` ADD COLUMN `externalSource` TEXT",
            "ALTER TABLE `calendar_event` ADD COLUMN `externalId` TEXT",
        ).forEach { assertThat(flattenedMigrationSource()).contains(it) }
        assertThat(createSqlOf(exportedEntities(9), "calendar_event")).doesNotContain("externalSource")
    }

    /** One nullable column: `NULL` keeps every existing event at its type's usual intensity. */
    @Test
    fun migration_10_to_11_adds_the_intensity_of_an_event() {
        assertThat(createSqlOf(exportedEntities(11), "calendar_event")).contains("`intensity` TEXT")
        assertThat(flattenedMigrationSource()).contains("ALTER TABLE `calendar_event` ADD COLUMN `intensity` TEXT")
        assertThat(createSqlOf(exportedEntities(10), "calendar_event")).doesNotContain("`intensity`")
    }

    /**
     * P26: the two new tables are created with exactly the SQL Room exported, and the five video
     * columns are nullable additions (no row changes meaning).
     */
    @Test
    fun migration_11_to_12_creates_the_exercise_tables_and_adds_the_video_columns() {
        val v12 = exportedEntities(12)
        val source = flattenedMigrationSource()
        listOf("user_exercise", "exercise_alias").forEach { table ->
            assertThat(source).contains(createSqlOf(v12, table))
            assertThat(exportedEntities(11)).doesNotContainKey(table)
        }
        listOf(
            "ALTER TABLE `strength_workout` ADD COLUMN `videoUrl` TEXT",
            "ALTER TABLE `strength_workout` ADD COLUMN `videoTitle` TEXT",
            "ALTER TABLE `strength_workout` ADD COLUMN `durationMin` INTEGER",
            "ALTER TABLE `strength_workout` ADD COLUMN `sourceText` TEXT",
            "ALTER TABLE `strength_workout_exercise` ADD COLUMN `sourceLine` TEXT",
        ).forEach { assertThat(source).contains(it) }
        assertThat(createSqlOf(v12, "strength_workout")).contains("`videoUrl` TEXT")
        assertThat(createSqlOf(v12, "strength_workout_exercise")).contains("`sourceLine` TEXT")
    }

    /** P27: both share tables are created with exactly the SQL Room exported, plus the unique share id. */
    @Test
    fun migration_12_to_13_creates_the_share_tables() {
        val v13 = exportedEntities(13)
        val source = flattenedMigrationSource()
        listOf("share_link", "share_config").forEach { table ->
            assertThat(source).contains(createSqlOf(v13, table))
            assertThat(exportedEntities(12)).doesNotContainKey(table)
        }
        assertThat(source).contains(
            "CREATE UNIQUE INDEX IF NOT EXISTS `uq_share_link_share_id` ON `share_link` (`shareId`)",
        )
    }

    /** P28: the three AI tables with exactly the SQL Room exported, plus their indices. */
    @Test
    fun migration_13_to_14_creates_the_ai_tables() {
        val v14 = exportedEntities(14)
        val source = flattenedMigrationSource()
        listOf("ai_config", "ai_link", "ai_change").forEach { table ->
            assertThat(source).contains(createSqlOf(v14, table))
            assertThat(exportedEntities(13)).doesNotContainKey(table)
        }
        assertThat(source).contains("CREATE UNIQUE INDEX IF NOT EXISTS `uq_ai_link_local` ON `ai_link` (`kind`, `localKey`)")
        assertThat(source).contains("CREATE UNIQUE INDEX IF NOT EXISTS `uq_ai_change_op` ON `ai_change` (`opId`)")
        assertThat(source).contains("CREATE INDEX IF NOT EXISTS `idx_ai_change_batch` ON `ai_change` (`batchId`)")
    }

    /** P29: two additive columns; `DEFAULT 'GYM'` keeps every existing workout on the fixed steps. */
    @Test
    fun migration_14_to_15_adds_the_weights_and_the_workout_place() {
        val v15 = exportedEntities(15)
        val sql = flattenedMigrationSource()
        assertThat(createSqlOf(v15, "profile")).contains("`equipmentWeightsJson` TEXT")
        assertThat(createSqlOf(v15, "strength_workout")).contains("`place` TEXT NOT NULL DEFAULT 'GYM'")
        listOf(
            "ALTER TABLE `profile` ADD COLUMN `equipmentWeightsJson` TEXT",
            "ALTER TABLE `strength_workout` ADD COLUMN `place` TEXT NOT NULL DEFAULT 'GYM'",
        ).forEach { assertThat(sql).contains(it) }
        assertThat(schemaFile(14).readText()).doesNotContain("equipmentWeightsJson")
    }

    /** P30: the warm-up flag on workout rows and logged sets; rows noted as warm-ups become ones. */
    @Test
    fun migration_15_to_16_adds_the_warm_up_flags() {
        val v16 = exportedEntities(16)
        val sql = flattenedMigrationSource()
        assertThat(createSqlOf(v16, "strength_workout_exercise")).contains("`isWarmup` INTEGER NOT NULL DEFAULT 0")
        assertThat(createSqlOf(v16, "strength_set_log")).contains("`isWarmup` INTEGER NOT NULL DEFAULT 0")
        listOf(
            "ALTER TABLE `strength_workout_exercise` ADD COLUMN `isWarmup` INTEGER NOT NULL DEFAULT 0",
            "ALTER TABLE `strength_set_log` ADD COLUMN `isWarmup` INTEGER NOT NULL DEFAULT 0",
            "UPDATE `strength_workout_exercise` SET `isWarmup` = 1 WHERE `note` LIKE 'warm-up%' ",
        ).forEach { assertThat(sql).contains(it) }
        assertThat(schemaFile(15).readText()).doesNotContain("isWarmup")
    }

    /** Plan 04 (v17): structured supersets, custom rep ranges, and per-session row overrides. */
    @Test
    fun migration_16_to_17_adds_superset_rep_range_and_session_rows() {
        val v17 = exportedEntities(17)
        val sql = flattenedMigrationSource()
        assertThat(createSqlOf(v17, "strength_workout_exercise")).contains("`supersetGroup` TEXT")
        assertThat(createSqlOf(v17, "strength_workout_exercise")).contains("`repMin` INTEGER")
        assertThat(createSqlOf(v17, "strength_workout_exercise")).contains("`repMax` INTEGER")
        assertThat(createSqlOf(v17, "planned_session")).contains("`sessionRowsJson` TEXT")
        listOf(
            "ALTER TABLE `strength_workout_exercise` ADD COLUMN `supersetGroup` TEXT",
            "ALTER TABLE `strength_workout_exercise` ADD COLUMN `repMin` INTEGER",
            "ALTER TABLE `strength_workout_exercise` ADD COLUMN `repMax` INTEGER",
            "ALTER TABLE `planned_session` ADD COLUMN `sessionRowsJson` TEXT",
        ).forEach { assertThat(sql).contains(it) }
        assertThat(schemaFile(16).readText()).doesNotContain("supersetGroup")
    }

    /** Plan 05 (v18): daily wellness, training overrides, gear items, activity sportStatsJson/gearId, goal linkedExerciseId. */
    @Test
    fun migration_17_to_18_creates_wellness_override_gear_and_adds_columns() {
        val v18 = exportedEntities(18)
        val sql = flattenedMigrationSource()
        listOf("daily_wellness", "training_override", "gear_item").forEach { table ->
            assertThat(sql).contains(createSqlOf(v18, table))
            assertThat(exportedEntities(17)).doesNotContainKey(table)
        }
        assertThat(sql).contains(
            "CREATE INDEX IF NOT EXISTS `idx_override_window` ON `training_override` (`startDay`, `endDay`)",
        )
        assertThat(sql).contains(
            "CREATE INDEX IF NOT EXISTS `idx_gear_sport_retired` ON `gear_item` (`sportGroup`, `retired`)",
        )
        listOf(
            "ALTER TABLE `activity_session` ADD COLUMN `sportStatsJson` TEXT",
            "ALTER TABLE `activity_session` ADD COLUMN `gearId` INTEGER",
            "ALTER TABLE `goal` ADD COLUMN `linkedExerciseId` TEXT",
        ).forEach { assertThat(sql).contains(it) }
        assertThat(createSqlOf(v18, "activity_session")).contains("`sportStatsJson` TEXT")
        assertThat(createSqlOf(v18, "activity_session")).contains("`gearId` INTEGER")
        assertThat(createSqlOf(v18, "goal")).contains("`linkedExerciseId` TEXT")
    }

    /** Plan 06 (v19): body_circumference and cycle_daily_log tables. */
    @Test
    fun migration_18_to_19_creates_circumference_and_cycle_daily_log_tables() {
        val v19 = exportedEntities(19)
        val sql = flattenedMigrationSource()
        listOf("body_circumference", "cycle_daily_log").forEach { table ->
            assertThat(sql).contains(createSqlOf(v19, table))
            assertThat(exportedEntities(18)).doesNotContainKey(table)
        }
        assertThat(sql).contains(
            "CREATE INDEX IF NOT EXISTS `idx_body_circ_day` ON `body_circumference` (`day`)",
        )
    }

    /** P32 (v20): no table changes, only the rowing rows' group and dedupe bucket. */
    @Test
    fun migration_19_to_20_moves_rowing_out_of_other() {
        assertThat(Migrations.STEPS.first { it.to == 20 }.statements).containsExactly(
            "UPDATE `activity_session` SET `sportGroup` = 'ROW', " +
                "`dedupeBucket` = 'ROW|' || (`startAtMillis` / 300000) WHERE `sportType` = 'ROWING'",
        )
        assertThat(exportedEntities(20)).isEqualTo(exportedEntities(19))
    }

    /** P33 (v21): goals steer nutrition; four new columns and nothing else. */
    @Test
    fun migration_20_to_21_adds_the_goal_nutrition_columns() {
        val sql = flattenedMigrationSource()
        assertThat(sql).contains("ALTER TABLE `goal` ADD COLUMN `adjustsNutrition` INTEGER NOT NULL DEFAULT 0")
        assertThat(sql).contains("ALTER TABLE `goal` ADD COLUMN `weeklyPaceKg` REAL")
        assertThat(exportedEntities(21).keys).isEqualTo(exportedEntities(20).keys)
        val changed = exportedEntities(21).filter { (table, entity) -> exportedEntities(20)[table] != entity }.keys
        assertThat(changed).containsExactly("goal", "profile", "nutrition_target_snapshot")
    }

    @Test
    fun the_exported_schema_is_version_twenty_one_and_the_older_ones_are_untouched() {
        val latest = Json.parseToJsonElement(schemaFile(21).readText()).jsonObject.getValue("database")
        assertThat(latest.jsonObject.getValue("version").jsonPrimitive.content).isEqualTo("21")
        assertThat(schemaFile(18).readText()).doesNotContain("body_circumference")
        assertThat(schemaFile(17).readText()).doesNotContain("daily_wellness")
        assertThat(schemaFile(16).readText()).doesNotContain("supersetGroup")
        assertThat(schemaFile(15).readText()).doesNotContain("isWarmup")
        assertThat(schemaFile(14).readText()).doesNotContain("`place`")
        assertThat(schemaFile(13).readText()).doesNotContain("ai_link")
        assertThat(schemaFile(12).readText()).doesNotContain("share_link")
        assertThat(schemaFile(11).readText()).doesNotContain("user_exercise")
        (1..20).forEach { assertThat(schemaFile(it).isFile).isTrue() }
        // `strength_*` exists only from v6 on: v5 must not have grown a table retroactively.
        assertThat(schemaFile(5).readText()).doesNotContain("strength_workout")
        // … and `exercise_progress` only from v7 on.
        assertThat(schemaFile(6).readText()).doesNotContain("exercise_progress")
    }

    // ---- reading the two artefacts ----------------------------------------------------------

    /** One entity of the exported schema: its `CREATE TABLE` and its `CREATE INDEX` statements. */
    private data class ExportedEntity(val createSql: String, val indices: List<String>)

    /** `tableName -> entity` of the exported `<version>.json`. */
    private fun exportedEntities(version: Int): Map<String, ExportedEntity> {
        val database =
            Json.parseToJsonElement(schemaFile(version).readText()).jsonObject.getValue("database")
        return database.jsonObject.getValue("entities").jsonArray.associate { entity ->
            val obj = entity.jsonObject
            val table = obj.getValue("tableName").jsonPrimitive.content
            table to ExportedEntity(
                createSql = obj.getValue("createSql").jsonPrimitive.content.replace(TABLE_NAME, table),
                indices = obj["indices"]?.jsonArray.orEmpty().map {
                    it.jsonObject.getValue("createSql").jsonPrimitive.content.replace(TABLE_NAME, table)
                },
            )
        }
    }

    private fun createSqlOf(entities: Map<String, ExportedEntity>, table: String): String =
        entities.getValue(table).createSql

    private fun indexSqlOf(entities: Map<String, ExportedEntity>, table: String): List<String> =
        entities.getValue(table).indices

    @Test
    fun p20_2_the_steps_chain_1_to_21_and_each_platform_migration_runs_exactly_their_sql() {
        assertThat(Migrations.STEPS.map { it.from to it.to }).isEqualTo((1..20).map { it to it + 1 })
        val source = flattenedMigrationSource()
        Migrations.STEPS.flatMap { it.statements }.forEach { assertThat(source).contains(it) }

        // The Android migration replays the statements on the SupportSQLite database it is given.
        val executed = mutableListOf<String>()
        val db = io.mockk.mockk<androidx.sqlite.db.SupportSQLiteDatabase>()
        io.mockk.every { db.execSQL(any<String>()) } answers { executed += firstArg<String>() }
        Migrations.ALL.forEach { it.migrate(db) }
        assertThat(executed).isEqualTo(Migrations.STEPS.flatMap { it.statements })
    }

    /** `Migrations.kt` with Kotlin's `"a" + "b"` string concatenations joined into one literal. */
    private fun flattenedMigrationSource(): String =
        MIGRATION_SOURCE.readText().replace(CONCATENATION, "")

    private fun schemaFile(version: Int): File = File(schemaDir, "$version.json")

    private companion object {
        const val TABLE_NAME = "\${TABLE_NAME}"

        /** `"…" +` followed by whitespace and the next `"` — what Kotlin joins at compile time. */
        val CONCATENATION = Regex("""["]\s*\+\s*["]""")

        /** Resolves a path under `shared/` (P20.2) from either the app module or the project root. */
        fun resolve(suffix: String): File {
            val userDir = File(System.getProperty("user.dir") ?: ".").absoluteFile
            return listOf(File(userDir, "shared/$suffix"), File(userDir.parentFile, "shared/$suffix"))
                .firstOrNull { it.exists() }
                ?: error("Could not locate $suffix from user.dir=$userDir")
        }

        val schemaDir: File = resolve("schemas/com.myhealth.data.db.MyHealthDatabase")
        val MIGRATION_SOURCE: File =
            resolve("src/commonMain/kotlin/com/myhealth/data/db/migration/Migrations.kt")
    }
}
