import XCTest

/// Simulator walkthrough run by `.github/workflows/ios.yml` (P21). Screenshots go to the directory
/// in `SCREENSHOT_DIR` (set via `TEST_RUNNER_SCREENSHOT_DIR`) and into the result bundle; the
/// accessibility tree of each step is written next to them for review on Linux.
final class LaunchTests: XCTestCase {

    override func setUp() {
        continueAfterFailure = false
    }

    private func capture(_ app: XCUIApplication, _ name: String) {
        let screenshot = XCUIScreen.main.screenshot()
        let attachment = XCTAttachment(screenshot: screenshot)
        attachment.name = name
        attachment.lifetime = .keepAlways
        add(attachment)
        if let dir = ProcessInfo.processInfo.environment["SCREENSHOT_DIR"] {
            let base = URL(fileURLWithPath: dir)
            try? screenshot.pngRepresentation.write(to: base.appendingPathComponent("\(name).png"))
            try? app.debugDescription.write(
                to: base.appendingPathComponent("\(name).txt"), atomically: true, encoding: .utf8)
        }
    }

    /// Waits for an element, capturing the screen under [name] either way.
    private func expect(_ element: XCUIElement, _ app: XCUIApplication, _ name: String, timeout: TimeInterval = 30) {
        let found = element.waitForExistence(timeout: timeout)
        capture(app, name)
        XCTAssertTrue(found, "\(name): \(element) did not appear")
    }

    private func label(containing text: String, in app: XCUIApplication) -> XCUIElement {
        app.staticTexts.matching(NSPredicate(format: "label CONTAINS %@", text)).firstMatch
    }

    /// A text field by its label; Compose appends the supporting text ("Height, Height must be …").
    private func field(_ label: String, in app: XCUIApplication) -> XCUIElement {
        app.textViews.matching(NSPredicate(format: "label BEGINSWITH %@", label)).firstMatch
    }

    /// The three onboarding steps with fixed answers, ending on Today.
    private func completeOnboarding(_ app: XCUIApplication) {
        field("Name", in: app).tap()
        app.typeText("Alex")
        // The birth date field opens a date picker; switch it to text input.
        app.windows.firstMatch.coordinate(withNormalizedOffset: CGVector(dx: 0.5, dy: 363.0 / 874.0)).tap()
        expect(app.buttons["Switch to text input mode"], app, "02_date_picker")
        app.buttons["Switch to text input mode"].tap()
        let dateField = app.textViews.matching(NSPredicate(format: "label CONTAINS 'Date'")).firstMatch
        expect(dateField, app, "03_date_input")
        dateField.tap()
        app.typeText("01151992")
        capture(app, "04_date_typed")
        app.buttons["OK"].tap()
        expect(app.buttons["Next"], app, "05_step1_filled")
        app.buttons["Next"].tap()

        expect(app.staticTexts["Step 2 of 3: Body & goals"], app, "06_step2")
        field("Height", in: app).tap()
        app.typeText("175")
        field("Current weight", in: app).tap()
        app.typeText("72")
        capture(app, "07_step2_filled")
        // A tap outside the field closes the keyboard (there is no back key on an iPhone).
        app.staticTexts["Step 2 of 3: Body & goals"].tap()
        sleep(1)
        capture(app, "07b_keyboard_closed")
        XCTAssertFalse(app.keyboards.firstMatch.exists, "the keyboard stayed open after a tap outside")
        app.buttons["Next"].tap()

        expect(app.staticTexts["Step 3 of 3: Preferences"], app, "08_step3")
        app.buttons["Finish"].tap()
    }

    /// Fresh install → onboarding → Today, the main tabs, and a relaunch that skips onboarding
    /// (profile, settings and the nutrition target persisted in the iOS database and DataStore).
    func testOnboardingToTodayAndRelaunch() {
        let app = XCUIApplication()
        app.launch()
        expect(app.staticTexts["Step 1 of 3: About you"], app, "01_onboarding", timeout: 90)
        completeOnboarding(app)

        expect(label(containing: "kcal left", in: app), app, "09_today", timeout: 60)
        for tab in ["Nutrition", "Training", "Health", "Calendar"] {
            let button = app.buttons.matching(NSPredicate(format: "label BEGINSWITH %@", tab)).firstMatch
            XCTAssertTrue(button.waitForExistence(timeout: 10), "tab \(tab) not found")
            button.tap()
            sleep(2)
            capture(app, "10_tab_\(tab.lowercased())")
        }

        app.terminate()
        app.launch()
        expect(label(containing: "kcal left", in: app), app, "11_relaunch_today", timeout: 60)
        XCTAssertFalse(app.staticTexts["Step 1 of 3: About you"].exists, "onboarding shown again after relaunch")
    }

    private func tab(_ name: String, in app: XCUIApplication) -> XCUIElement {
        app.buttons.matching(NSPredicate(format: "label BEGINSWITH %@", name)).firstMatch
    }

    /// Taps a More-screen entry, scrolling down to it when needed.
    private func openEntry(_ name: String, in app: XCUIApplication, until opened: XCUIElement? = nil) {
        let entry = app.staticTexts[name]
        _ = entry.waitForExistence(timeout: 5)
        // More may still be scrolled from the last visit: look downwards first, then upwards.
        var swipes = 0
        while !onScreen(entry, in: app) && swipes < 12 {
            if swipes < 6 { app.swipeUp() } else { app.swipeDown() }
            swipes += 1
        }
        // A tap during the pop transition is swallowed: settle first, and tap once more if the
        // screen did not open.
        sleep(1)
        entry.tap()
        if let opened = opened, !opened.waitForExistence(timeout: 10), onScreen(entry, in: app) {
            entry.tap()
        }
    }

    /// On screen between the top bar and the tab bar. `isHittable` itself fails the test when
    /// XCUITest cannot work it out while a list still scrolls, so the frame decides instead.
    private func onScreen(_ element: XCUIElement, in app: XCUIApplication) -> Bool {
        guard element.exists else { return false }
        let frame = element.frame
        let tab = app.buttons["Calendar"].firstMatch
        let bottom = tab.exists ? tab.frame.minY : app.frame.maxY
        return !frame.isEmpty && frame.minY >= 130 && frame.maxY <= bottom
    }

    /// Answers HealthKit's permission sheet: "Turn On All", then "Allow".
    private func allowHealthAccess(_ app: XCUIApplication, _ name: String) {
        let turnOnAll = app.descendants(matching: .any)["Turn On All"].firstMatch
        expect(turnOnAll, app, name, timeout: 60)
        turnOnAll.tap()
        let allow = app.buttons["UIA.Health.Allow.Button"].firstMatch
        XCTAssertTrue(allow.waitForExistence(timeout: 10), "\(name): no Allow button")
        capture(app, "\(name)_all_on")
        allow.tap()
    }

    /// P22.1: the seeder fills Apple Health, the Integrations screen connects it, the shared sync
    /// pulls workouts, daily totals, sleep and weight into the app.
    func testSyncAppleHealth() {
        let app = XCUIApplication()
        // Connect the way a phone did before 0.17 added HRV to the sheet: that update stopped every
        // existing iPhone from syncing, because only a fully answered sheet counted as connected.
        // The pair goes first, or the argument domain would read -seedHealthKit as a key's value.
        app.launchArguments = ["-healthKitReadWithout", "HKQuantityTypeIdentifierHeartRateVariabilitySDNN", "-seedHealthKit"]
        app.launch()
        allowHealthAccess(app, "20_seeder_sheet")
        if app.staticTexts["Step 1 of 3: About you"].waitForExistence(timeout: 30) {
            completeOnboarding(app)
        }
        expect(label(containing: "kcal left", in: app), app, "21_today_before_sync", timeout: 60)

        tagged("today_settings_button", in: app).tap()
        openEntry("Apple Health", in: app, until: app.buttons["Connect Apple Health"].firstMatch)
        let connect = app.buttons["Connect Apple Health"]
        expect(connect, app, "22_integrations")
        XCTAssertTrue(label(containing: "not connected to Apple Health yet", in: app).exists)
        connect.tap()
        allowHealthAccess(app, "23_read_sheet")
        expect(label(containing: "Access to Apple Health has been requested", in: app), app, "24_connected")

        // Connecting starts a sync; every channel then shows its time instead of "Never synced".
        for channel in ["Workouts", "Daily activity", "Sleep", "Body measurements"] {
            let done = app.staticTexts.matching(
                NSPredicate(format: "label BEGINSWITH %@ AND NOT (label CONTAINS 'Never')", "\(channel): ")).firstMatch
            XCTAssertTrue(done.waitForExistence(timeout: 180), "\(channel) did not sync")
        }
        XCTAssertFalse(label(containing: "Last error", in: app).exists, "a sync channel reported an error")
        XCTAssertTrue(label(containing: "can read more from Apple Health", in: app).exists,
                      "the type left off the sheet is not offered again")
        capture(app, "25_synced")
        app.swipeUp()
        capture(app, "26_synced_backfill")

        app.buttons["Back"].tap()
        app.buttons["Back"].tap()
        tab("Training", in: app).tap()
        let activitiesSegment = app.buttons["Activities"].firstMatch
        expect(activitiesSegment, app, "26b_training", timeout: 10)
        activitiesSegment.tap()
        let runRow = label(containing: "Run Outdoor", in: app)
        expect(runRow, app, "27_activities", timeout: 30)
        // The sport filter chips only list sports that have sessions.
        XCTAssertTrue(app.descendants(matching: .any).matching(NSPredicate(format: "label CONTAINS 'Soccer'")).firstMatch.exists,
                      "no soccer session synced")
        XCTAssertTrue(label(containing: "Apple Health", in: app).exists, "source badge does not say Apple Health")
        label(containing: "Run Outdoor", in: app).tap()
        sleep(3)
        capture(app, "28_activity_detail")
        app.swipeUp()
        sleep(1)
        capture(app, "29_activity_detail_hr")
        app.buttons["Back"].tap()

        tab("Health", in: app).tap()
        sleep(5)
        capture(app, "30_load_recovery")

        tab("Today", in: app).tap()
        sleep(3)
        capture(app, "31_today_after_sync")
        tab("Calendar", in: app).tap()
        sleep(3)
        capture(app, "32_calendar_after_sync")
    }

    private func photoTiles(_ app: XCUIApplication) -> XCUIElementQuery {
        app.descendants(matching: .image).matching(NSPredicate(format: "label BEGINSWITH 'Photo'"))
    }

    /// Picks the photo at [index] in the system photo picker once its grid has settled. The
    /// tiles report as not hittable, so the tap goes to their centre.
    private func pickPhoto(_ index: Int, _ app: XCUIApplication, _ name: String) {
        let photo = photoTiles(app).element(boundBy: index)
        expect(photo, app, name, timeout: 30)
        sleep(3)
        photo.coordinate(withNormalizedOffset: CGVector(dx: 0.5, dy: 0.5)).tap()
    }

    /// The two test photos are the newest in the library, but they were added within the same
    /// minute, so their order is not fixed: tries the first and the second tile until [done]
    /// appears. "From photo" is only tapped while the picker is closed.
    private func pickTestPhoto(_ fromPhoto: XCUIElement, until done: XCUIElement, _ app: XCUIApplication, _ name: String) {
        for index in 0..<2 {
            if !photoTiles(app).firstMatch.exists { fromPhoto.tap() }
            pickPhoto(index, app, "\(name)_\(index)")
            if done.waitForExistence(timeout: 45) { return }
            capture(app, "\(name)_\(index)_miss")
            let retry = app.buttons["Retry"].firstMatch
            if retry.exists { retry.tap() }
        }
    }

    /// P22.3: the simulator has no camera, so the scan screen offers "From photo"; Vision reads
    /// the nutrition label test image into "Check the scan", and the barcode test image is looked
    /// up on Open Food Facts.
    func testScanFromPhoto() {
        let app = XCUIApplication()
        app.launch()
        if app.staticTexts["Step 1 of 3: About you"].waitForExistence(timeout: 30) {
            completeOnboarding(app)
        }
        expect(label(containing: "kcal left", in: app), app, "40_today", timeout: 60)
        tab("Nutrition", in: app).tap()
        // The meal slots sit below the target and water cards.
        let add = app.buttons["+ Add"].firstMatch
        var swipes = 0
        while !(add.exists && add.isHittable) && swipes < 4 {
            app.swipeUp()
            swipes += 1
        }
        expect(add, app, "41_nutrition")
        // A tap while the list is still settling after a swipe is swallowed (seen on 0.10.2: the
        // list had moved 2.7 pt between the two captures and the screen never opened).
        let recents = app.staticTexts["Recents"].firstMatch
        for _ in 0..<3 {
            sleep(1)
            add.tap()
            if recents.waitForExistence(timeout: 5) { break }
        }
        // "Scan" is the last tab of a scrolling tab row.
        expect(recents, app, "42_add_food")
        let scanTab = app.descendants(matching: .any)["Scan"].firstMatch
        var tabSwipes = 0
        while !(scanTab.exists && scanTab.isHittable) && tabSwipes < 3 {
            app.staticTexts["Favorites"].firstMatch.swipeLeft()
            tabSwipes += 1
        }
        expect(scanTab, app, "42b_scan_tab")
        scanTab.tap()

        let fromPhoto = app.buttons.matching(NSPredicate(format: "label CONTAINS 'From photo'")).firstMatch
        expect(fromPhoto, app, "43_scan_no_camera")
        XCTAssertTrue(label(containing: "No camera", in: app).exists, "the no-camera state is not shown")
        pickTestPhoto(fromPhoto, until: app.staticTexts["Check the scan"], app, "44_photo_picker")
        expect(app.staticTexts["Check the scan"], app, "45_ocr_review", timeout: 5)
        // The recognised values sit in text fields, which expose them as `value`.
        let energy = app.textViews.matching(NSPredicate(format: "value == '373'")).firstMatch
        XCTAssertTrue(energy.exists, "the energy value was not recognised")
        // Salt sits after its values in Vision's output; it must not take "100%" from the
        // ingredients line.
        let salt = app.textViews.matching(NSPredicate(format: "value == '0.02'")).firstMatch
        XCTAssertTrue(salt.exists, "salt was not read from its own row")
        app.swipeUp()
        capture(app, "46_ocr_review_values")
        app.buttons["Back"].firstMatch.tap()

        // Barcode mode: the second photo carries an EAN-13.
        let barcode = app.descendants(matching: .any)["Barcode"].firstMatch
        expect(barcode, app, "47_scan_again")
        barcode.tap()
        let code = app.descendants(matching: .any).matching(
            NSPredicate(format: "label CONTAINS %@ OR value CONTAINS %@", "3017620422003", "3017620422003")).firstMatch
        pickTestPhoto(fromPhoto, until: code, app, "48_photo_picker_barcode")
        expect(code, app, "49_barcode_result", timeout: 5)
        app.swipeUp()
        capture(app, "50_barcode_result_values")
    }

    /// An element of the system file picker whose label contains [text].
    private func pickerItem(_ text: String, in app: XCUIApplication) -> XCUIElement {
        app.descendants(matching: .any).matching(NSPredicate(format: "label CONTAINS %@", text)).firstMatch
    }

    /// Opens [file] in the Files picker: straight from Recents, or via Browse › On My iPhone.
    private func pickFile(_ file: String, _ app: XCUIApplication, _ name: String) {
        let item = pickerItem(file, in: app)
        if !item.waitForExistence(timeout: 10) {
            capture(app, "\(name)_recents")
            let browse = app.buttons["Browse"].firstMatch
            if browse.exists { browse.tap() }
            let onPhone = pickerItem("On My iPhone", in: app)
            if onPhone.waitForExistence(timeout: 10) { onPhone.tap() }
        }
        expect(item, app, name, timeout: 20)
        item.tap()
    }

    /// P22.2: a FIT file imported from Files, then a backup exported to Files and imported back.
    /// CI puts `run_5k.fit` into Files › On My iPhone before the tests run.
    func testUsesFilesForImportAndBackup() {
        let app = XCUIApplication()
        app.launch()
        if app.staticTexts["Step 1 of 3: About you"].waitForExistence(timeout: 30) {
            completeOnboarding(app)
        }
        expect(label(containing: "kcal left", in: app), app, "60_today", timeout: 60)

        tagged("today_settings_button", in: app).tap()
        openEntry("Import", in: app, until: app.buttons["Choose file"].firstMatch)
        let choose = app.buttons["Choose file"].firstMatch
        expect(choose, app, "61_import")
        choose.tap()
        pickFile("run_5k", app, "62_file_picker")
        let imported = app.staticTexts.matching(
            NSPredicate(format: "label == 'Import finished' OR label == 'Already imported'")).firstMatch
        expect(imported, app, "63_fit_imported", timeout: 60)
        app.buttons["Back"].firstMatch.tap()

        openEntry("Backup", in: app, until: app.buttons["Export backup"].firstMatch)
        let export = app.buttons["Export backup"].firstMatch
        expect(export, app, "64_backup")
        export.tap()
        // The "save to Files" sheet: keep its proposed place and confirm.
        let save = app.buttons.matching(NSPredicate(format: "label IN {'Save', 'Move', 'Done'}")).firstMatch
        expect(save, app, "65_export_sheet", timeout: 30)
        save.tap()
        expect(app.staticTexts["Export finished"], app, "66_exported", timeout: 30)
        // The Files sheet is still sliding away when "Export finished" shows: a tap then hits the
        // sheet, not the app. Since the 0.17 redesign the Backup page is also longer, so the import
        // button sits below the fold and a tap right after a swipe lands while the list still moves.
        _ = save.waitForNonExistence(timeout: 15)

        let restore = app.buttons["Import backup"].firstMatch
        var swipes = 0
        while !onScreen(restore, in: app) && swipes < 4 {
            app.swipeUp()
            swipes += 1
        }
        let picked = pickerItem("myhealth-backup", in: app)
        let recents = app.buttons["Browse"].firstMatch
        for _ in 0..<2 {
            sleep(1) // let the scroll settle before tapping
            restore.tap()
            if picked.waitForExistence(timeout: 10) || recents.exists { break }
        }
        pickFile("myhealth-backup", app, "67_backup_picker")
        expect(app.staticTexts["Import finished"], app, "68_backup_imported", timeout: 60)
        app.swipeUp()
        capture(app, "69_backup_imported_counts")
    }

    /// P26.8: a link parked by the share extension (simulated with the Debug launch hook) opens
    /// "New video workout" filled in; a pasted list is matched against the exercise library.
    func testVideoWorkoutFromShare() {
        let app = XCUIApplication()
        app.launchArguments = ["-sharedVideoText", "Core 15 https://youtu.be/AbCdEfGhIj0"]
        app.launch()
        if app.staticTexts["Step 1 of 3: About you"].waitForExistence(timeout: 30) {
            completeOnboarding(app)
        }
        expect(app.staticTexts["New video workout"], app, "70_video_from_share", timeout: 60)
        XCTAssertTrue(
            label(containing: "youtube.com/watch?v=AbCdEfGhIj0", in: app).exists
                || app.textViews.matching(NSPredicate(format: "value CONTAINS 'AbCdEfGhIj0'")).firstMatch.exists,
            "the shared link was not filled in")
        let list = field("Exercises in this video", in: app)
        if !list.isHittable { app.swipeUp() }
        list.tap()
        app.typeText("Squats 40s\nPush-ups 40s\nPlank 30s")
        // iOS shifts the whole view up while typing, so the tab bar covers the bottom button: the
        // "Done" in the hint row closes the keyboard, then the top bar's "Check exercises" goes on.
        let done = app.buttons["video_import_list_done"].firstMatch
        XCTAssertTrue(done.waitForExistence(timeout: 10), "no Done while typing the list")
        done.tap()
        sleep(1)
        capture(app, "71_video_list_typed")
        let check = app.buttons["video_import_next_top"].firstMatch
        XCTAssertTrue(check.waitForExistence(timeout: 10), "no Check exercises in the top bar")
        check.tap()
        expect(label(containing: "matched", in: app), app, "72_video_checked", timeout: 20)
    }

    /// An element by its Compose test tag (the accessibility identifier), whatever its type.
    private func tagged(_ tag: String, in app: XCUIApplication) -> XCUIElement {
        app.descendants(matching: .any)[tag].firstMatch
    }

    /// P27 (named to run after testOnboarding…, which needs a fresh install; XCTest runs A→Z): joins the family library that ios.yml seeds on the Firebase emulator
    /// (tools/share-seed.py: "Anna" with a recipe, two ingredients, an exercise and a workout) and
    /// imports her recipe, which brings its ingredients along.
    func testSharedFamilyLibraryJoinAndImport() throws {
        guard let code = ProcessInfo.processInfo.environment["SHARE_CODE"], !code.isEmpty else {
            throw XCTSkip("no seeded family library (SHARE_CODE)")
        }
        let app = XCUIApplication()
        app.launch()
        if app.staticTexts["Step 1 of 3: About you"].waitForExistence(timeout: 30) {
            completeOnboarding(app)
        }
        expect(label(containing: "kcal left", in: app), app, "80_today", timeout: 60)
        tagged("today_settings_button", in: app).tap()
        let join = tagged("share_join", in: app)
        openEntry("Family sharing", in: app, until: join)
        expect(join, app, "81_family_sharing")
        join.tap()

        let name = tagged("share_name_field", in: app)
        expect(name, app, "82_join_form")
        name.tap()
        app.typeText("Alex")
        tagged("share_code_field", in: app).tap()
        app.typeText("Here is our library: \(code)")
        // Close the keyboard so Connect is not covered (no back key on an iPhone).
        if app.keyboards.firstMatch.exists {
            label(containing: "Share your own exercises", in: app).tap()
        }
        sleep(1)
        capture(app, "83_code_typed")
        tagged("share_connect", in: app).tap()

        expect(label(containing: "Members:", in: app), app, "84_connected", timeout: 30)
        XCTAssertTrue(label(containing: "Anna", in: app).exists, "Anna is not listed as a member")
        expect(app.staticTexts["Side plank reach"], app, "85_library")

        tagged("share_filter_MEAL", in: app).tap()
        expect(app.staticTexts["Berry skyr bowl"], app, "85b_recipe_filtered")
        let importChip = tagged("share_status_NOT_IMPORTED", in: app)
        expect(importChip, app, "86_recipes")
        importChip.tap()
        expect(label(containing: "2 ingredients", in: app), app, "87_preview")
        tagged("share_import", in: app).tap()
        expect(label(containing: "Imported 3", in: app), app, "88_imported", timeout: 30)
        XCTAssertTrue(tagged("share_status_UP_TO_DATE", in: app).waitForExistence(timeout: 10), "the recipe is not marked imported")
    }
}

