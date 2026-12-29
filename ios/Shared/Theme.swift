import SwiftUI

extension Color {
    init(hex: UInt32) { self.init(red: Double(hex >> 16 & 255) / 255, green: Double(hex >> 8 & 255) / 255, blue: Double(hex & 255) / 255) }
    static let petrol = Color(hex: 0x0B3C49), teal = Color(hex: 0x0F8B78), mint = Color(hex: 0x5BE3B5), coral = Color(hex: 0xFF7A59)
    static let up = Color(hex: 0x12A070), down = Color(hex: 0xE5484D), warn = Color(hex: 0xE08A00)
    static let palette: [Color] = [0x0F8B78, 0xFFB627, 0x3E9BF7, 0xFF7A59, 0x8A63D2, 0x5BE3B5, 0xE5689B, 0x7A8B99].map { Color(hex: $0) }
    static func change(_ v: Double?) -> Color { guard let v, abs(v) >= 0.005 else { return .secondary }; return v > 0 ? .up : .down }
    /// Verde y rojo con contraste suficiente sobre el degradado oscuro.
    static func onHero(_ v: Double) -> Color { v >= 0 ? .mint : Color(hex: 0xFFB3A6) }
}
extension LinearGradient { static let hero = LinearGradient(colors: [.petrol, Color(hex: 0x0B6B63)], startPoint: .topLeading, endPoint: .bottomTrailing) }

struct Spark: Shape {
    let v: [Double]; var closed = false
    func path(in r: CGRect) -> Path {
        var p = Path(); guard v.count > 1, let lo = v.min(), let hi = v.max() else { return p }
        let span = max(hi - lo, 1e-9)
        for (i, y) in v.enumerated() {
            let q = CGPoint(x: r.width * Double(i) / Double(v.count - 1), y: r.height * (1 - (y - lo) / span)); i == 0 ? p.move(to: q) : p.addLine(to: q)
        }
        if closed { p.addLine(to: CGPoint(x: r.width, y: r.height)); p.addLine(to: CGPoint(x: 0, y: r.height)); p.closeSubpath() }
        return p
    }
}

func eventIcon(_ t: String) -> String { t == "resultados" ? "chart.bar.doc.horizontal" : t == "banco_central" ? "building.columns" : t == "dividendo" ? "eurosign.circle" : "globe.europe.africa" }
func dayName(_ d: Int64) -> String { let n = d - Finance.today(); return n == 0 ? "Hoy" : n == 1 ? "Mañana" : Fmt.date(d, "EEE d MMM").capitalized }

// MARK: - Contenido de los widgets (la app lo usa también para enseñar cómo quedan)
struct PortfolioWidgetView: View {
    let s: Snapshot; var wide = false
    var body: some View {
        if s.empty { WidgetEmpty() } else {
            HStack(alignment: .top, spacing: 14) {
                VStack(alignment: .leading, spacing: 2) {
                    Text("Mi cartera").font(.caption).foregroundStyle(.white.opacity(0.75))
                    Text(Fmt.eur(s.value, cents: s.value < 100_000)).font(.title3.bold()).minimumScaleFactor(0.6).lineLimit(1)
                    Text("Hoy \(Fmt.eur(s.dayEur, signed: true))").font(.caption.bold()).foregroundStyle(Color.onHero(s.dayEur)).lineLimit(1).minimumScaleFactor(0.7)
                    Text("\(Fmt.pct(s.dayPct)) · \(s.at.formatted(date: .omitted, time: .shortened))").font(.caption2).foregroundStyle(.white.opacity(0.75)).lineLimit(1).minimumScaleFactor(0.7)
                    Spacer(minLength: 4)
                    Spark(v: s.series).stroke(Color.onHero(s.dayEur), lineWidth: 2).frame(maxHeight: 34)
                    if wide { Text("Total \(Fmt.eur(s.pl, signed: true)) (\(Fmt.pct(s.plPct, 1)))").font(.caption2).foregroundStyle(.white.opacity(0.85)).lineLimit(1).minimumScaleFactor(0.7) }
                }
                if wide {
                    VStack(spacing: 7) {
                        ForEach(s.rows.filter { $0.held }.prefix(5)) { r in
                            HStack(spacing: 4) { Text(r.name).lineLimit(1); Spacer(minLength: 2); Text(Fmt.pct(r.day, 1)).bold().foregroundStyle(Color.onHero(r.day ?? 0)) }.font(.caption)
                        }
                        Spacer(minLength: 0)
                    }
                }
            }.foregroundStyle(.white).frame(maxWidth: .infinity, maxHeight: .infinity, alignment: .topLeading)
        }
    }
}
struct WidgetEmpty: View { var body: some View { Text("Abre Finanzas y añade tu cartera").font(.caption).multilineTextAlignment(.center).frame(maxWidth: .infinity, maxHeight: .infinity) } }

struct WeekWidgetView: View {
    let s: Snapshot; var rows = 3
    var body: some View {
        VStack(alignment: .leading, spacing: 6) {
            Text("Esta semana").font(.caption.bold()).foregroundStyle(Color.teal)
            let e = s.events.filter { $0.day >= Finance.today() }
            if e.isEmpty { Text("Sin citas importantes").font(.caption).foregroundStyle(.secondary) }
            ForEach(e.prefix(rows)) { x in
                HStack(alignment: .top, spacing: 8) {
                    Image(systemName: eventIcon(x.type)).font(.caption).foregroundStyle(x.mine ? Color.coral : .teal).frame(width: 16)
                    VStack(alignment: .leading, spacing: 0) {
                        Text(x.title).font(.caption.weight(.medium)).lineLimit(1)
                        Text(dayName(x.day) + (x.time.map { " · \($0)" } ?? "")).font(.caption2).foregroundStyle(.secondary)
                    }
                }
            }
            Spacer(minLength: 0)
        }.frame(maxWidth: .infinity, maxHeight: .infinity, alignment: .topLeading)
    }
}
struct NewsWidgetView: View {
    let s: Snapshot; var rows = 3
    var body: some View {
        VStack(alignment: .leading, spacing: 6) {
            Text("Novedades de tu dinero").font(.caption.bold()).foregroundStyle(Color.teal)
            if s.news.isEmpty { Text("Hoy no hay nada destacable").font(.caption).foregroundStyle(.secondary) }
            ForEach(s.news.prefix(rows)) { x in
                Link(destination: URL(string: "finanzas://asset/\(x.id)")!) {
                    HStack(alignment: .top, spacing: 8) {
                        Text(Fmt.pct(x.change, 1)).font(.caption2.bold()).foregroundStyle(Color.change(x.change)).frame(width: 46, alignment: .leading)
                        Text((x.warning ? "⚠️ " : "") + x.title).font(.caption).foregroundStyle(Color.primary).lineLimit(2).multilineTextAlignment(.leading)
                    }
                }
            }
            Spacer(minLength: 0)
        }.frame(maxWidth: .infinity, maxHeight: .infinity, alignment: .topLeading)
    }
}
