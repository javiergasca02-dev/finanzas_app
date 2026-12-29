import SwiftUI
import WidgetKit

struct Entry: TimelineEntry { let date: Date; let s: Snapshot }

/// El propio widget pide los precios; iOS decide el ritmo exacto (se le pide cada 15 min con la bolsa abierta).
struct Provider: TimelineProvider {
    func placeholder(in: Context) -> Entry { Entry(date: .now, s: Disk.read("widget.json", Snapshot.self) ?? Snapshot()) }
    func getSnapshot(in c: Context, completion: @escaping (Entry) -> Void) { completion(placeholder(in: c)) }
    func getTimeline(in: Context, completion: @escaping (Timeline<Entry>) -> Void) {
        Task {
            let s = await Snapshot.fresh(), c = Finance.cal.dateComponents([.weekday, .hour], from: .now)
            let open = (2...6).contains(c.weekday ?? 1) && (8...22).contains(c.hour ?? 0)
            completion(Timeline(entries: [Entry(date: .now, s: s)], policy: .after(.now.addingTimeInterval(open ? 900 : 7200))))
        }
    }
}

struct PortfolioWidget: Widget {
    struct V: View {
        @Environment(\.widgetFamily) var f; let s: Snapshot
        var body: some View {
            switch f {
            case .accessoryRectangular:
                VStack(alignment: .leading) { Text("Mi cartera").font(.caption2); Text(Fmt.eur(s.value, cents: false)).font(.headline); Text("Hoy \(Fmt.pct(s.dayPct))").font(.caption) }
                    .frame(maxWidth: .infinity, alignment: .leading).containerBackground(.clear, for: .widget)
            case .accessoryInline: Text("Cartera \(Fmt.pct(s.dayPct))").containerBackground(.clear, for: .widget)
            default: PortfolioWidgetView(s: s, wide: f != .systemSmall).containerBackground(LinearGradient.hero, for: .widget)
            }
        }
    }
    var body: some WidgetConfiguration {
        StaticConfiguration(kind: "cartera", provider: Provider()) { V(s: $0.s) }
            .configurationDisplayName("Mi cartera").description("Valor, lo que ganas hoy y tus posiciones.")
            .supportedFamilies([.systemSmall, .systemMedium, .accessoryRectangular, .accessoryInline])
    }
}
struct WeekWidget: Widget {
    struct V: View { @Environment(\.widgetFamily) var f; let s: Snapshot
        var body: some View { WeekWidgetView(s: s, rows: f == .systemLarge ? 8 : 3).containerBackground(.background, for: .widget).widgetURL(URL(string: "finanzas://week")) } }
    var body: some WidgetConfiguration {
        StaticConfiguration(kind: "semana", provider: Provider()) { V(s: $0.s) }
            .configurationDisplayName("Esta semana").description("Resultados y citas que te afectan.").supportedFamilies([.systemSmall, .systemMedium, .systemLarge])
    }
}
struct NewsWidget: Widget {
    struct V: View { @Environment(\.widgetFamily) var f; let s: Snapshot
        var body: some View { NewsWidgetView(s: s, rows: f == .systemLarge ? 6 : 3).containerBackground(.background, for: .widget) } }
    var body: some WidgetConfiguration {
        StaticConfiguration(kind: "novedades", provider: Provider()) { V(s: $0.s) }
            .configurationDisplayName("Novedades").description("Lo importante de hoy, según tu dinero.").supportedFamilies([.systemMedium, .systemLarge])
    }
}

@main struct FinanzasWidgets: WidgetBundle { var body: some Widget { PortfolioWidget(); WeekWidget(); NewsWidget() } }
