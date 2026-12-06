import WidgetKit
import SwiftUI

/// Shared snapshot written by `IosWidgetSnapshotStore` into the App Group container (Plan 08, Task 8.1).
struct TodayWidgetPayload: Codable {
    let day: Int64
    let kcalEaten: Int
    let kcalTarget: Int?
    let proteinG: Int
    let proteinTargetG: Int?
    let carbsG: Int
    let fatG: Int
    let waterMl: Int
    let waterTargetMl: Int
    let nextItemTitle: String?
    let nextItemSubtitle: String?
    let updatedAtMillis: Int64

    var remainingLabel: String {
        guard let target = kcalTarget else { return "\(kcalEaten) kcal eaten" }
        let rem = target - kcalEaten
        return rem >= 0 ? "\(rem) kcal left" : "\(abs(rem)) kcal over"
    }

    var macrosLabel: String {
        let p = proteinTargetG.map { "P \(proteinG)/\($0)g" } ?? "P \(proteinG)g"
        return "\(p) · C \(carbsG)g · F \(fatG)g"
    }

    var waterLabel: String { "\(waterMl) / \(waterTargetMl) ml" }
}

struct TodayWidgetEntry: TimelineEntry {
    let date: Date
    let payload: TodayWidgetPayload?
}

struct TodayWidgetProvider: TimelineProvider {
    private static let appGroup = "group.io.github.robertscholz22.myhealth"
    private static let key = "todayWidgetSnapshot"

    func placeholder(in context: Context) -> TodayWidgetEntry {
        TodayWidgetEntry(date: Date(), payload: nil)
    }

    func getSnapshot(in context: Context, completion: @escaping (TodayWidgetEntry) -> Void) {
        completion(TodayWidgetEntry(date: Date(), payload: loadPayload()))
    }

    func getTimeline(in context: Context, completion: @escaping (Timeline<TodayWidgetEntry>) -> Void) {
        let entry = TodayWidgetEntry(date: Date(), payload: loadPayload())
        let next = Calendar.current.date(byAdding: .minute, value: 30, to: Date()) ?? Date().addingTimeInterval(1800)
        completion(Timeline(entries: [entry], policy: .after(next)))
    }

    private func loadPayload() -> TodayWidgetPayload? {
        guard let raw = UserDefaults(suiteName: Self.appGroup)?.string(forKey: Self.key),
              let data = raw.data(using: .utf8) else { return nil }
        return try? JSONDecoder().decode(TodayWidgetPayload.self, from: data)
    }
}

struct TodaySummaryWidgetView: View {
    let entry: TodayWidgetEntry
    var body: some View {
        VStack(alignment: .leading, spacing: 6) {
            Text(entry.payload?.remainingLabel ?? "Open MyHealth to sync")
                .font(.headline)
            Text(entry.payload?.macrosLabel ?? "P 0g · C 0g · F 0g")
                .font(.caption)
                .foregroundStyle(.secondary)
            Text(entry.payload?.waterLabel ?? "0 / 2500 ml")
                .font(.caption)
                .foregroundStyle(.secondary)
            if let title = entry.payload?.nextItemTitle {
                Text([title, entry.payload?.nextItemSubtitle].compactMap { $0 }.joined(separator: " · "))
                    .font(.caption)
                    .lineLimit(1)
            }
        }
        .frame(maxWidth: .infinity, alignment: .leading)
        .padding()
        .containerBackground(.fill.tertiary, for: .widget)
    }
}

@main
struct MyHealthWidgetBundle: WidgetBundle {
    var body: some Widget {
        TodaySummaryWidget()
    }
}

struct TodaySummaryWidget: Widget {
    let kind: String = "MyHealthTodaySummaryWidget"
    var body: some WidgetConfiguration {
        StaticConfiguration(kind: kind, provider: TodayWidgetProvider()) { entry in
            TodaySummaryWidgetView(entry: entry)
        }
        .configurationDisplayName("MyHealth Today")
        .description("Remaining calories, macros, water and next planned session.")
        .supportedFamilies([.systemSmall, .systemMedium])
    }
}
