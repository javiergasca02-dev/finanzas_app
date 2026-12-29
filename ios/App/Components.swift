import Charts
import SwiftUI

struct Card<C: View>: View {
    var title: String?; @ViewBuilder var content: C
    init(_ title: String? = nil, @ViewBuilder content: () -> C) { self.title = title; self.content = content() }
    var body: some View {
        VStack(alignment: .leading, spacing: 12) { if let title { Text(title).font(.headline) }; content }
            .frame(maxWidth: .infinity, alignment: .leading).padding(16).background(Color(.secondarySystemGroupedBackground), in: .rect(cornerRadius: 22))
    }
}
struct Page<C: View>: View {
    @EnvironmentObject var st: Store; @ViewBuilder var content: C
    var body: some View {
        ScrollView { VStack(spacing: 14) { content }.padding(.horizontal, 16).padding(.top, 12).padding(.bottom, 76) }
            .background(Color(.systemGroupedBackground)).refreshable { await st.refresh() }
    }
}
struct Money: View {
    @EnvironmentObject var st: Store; let v: Double?; var signed = false; var cents = true
    var body: some View { Text(st.settings.hideAmounts ? "•••• €" : Fmt.eur(v, cents: cents, signed: signed)).monospacedDigit() }
}
struct Pill: View {
    let t: String; var c: Color = .teal
    var body: some View { Text(t).font(.caption.weight(.semibold)).foregroundStyle(c).padding(.horizontal, 9).padding(.vertical, 4).background(c.opacity(0.14), in: .capsule) }
}
struct Bullets: View {
    let items: [String]; var icon = "circle.fill"; var c: Color = .teal
    var body: some View {
        VStack(alignment: .leading, spacing: 8) {
            ForEach(items, id: \.self) { t in HStack(alignment: .firstTextBaseline, spacing: 8) { Image(systemName: icon).font(.system(size: icon == "circle.fill" ? 6 : 13)).foregroundStyle(c); Text(t).font(.subheadline) } }
        }
    }
}
struct Section2: View {
    let t: String; let s: String?
    var body: some View { if let s, !s.isEmpty { VStack(alignment: .leading, spacing: 3) { Text(t).font(.subheadline.bold()); Text(s).font(.subheadline).foregroundStyle(Color.secondary) } } }
}

/// Compra o venta tuya, dibujada sobre la línea.
struct Mark2: Identifiable { let id: Int64; let pt: Pt; let buy: Bool; let label: String; var color: Color { buy ? Color(hex: 0x1F6FC4) : Color(hex: 0xC8482A) } }

struct LineChart: View {
    @EnvironmentObject var st: Store
    let pts: [Pt]; var baseline: Double?; var color: Color; var money = true; var marks: [Mark2] = []
    @State private var sel: Date?
    private func near(_ p: Pt) -> Mark2? {
        guard let a = pts.first?.t, let b = pts.last?.t else { return nil }
        return marks.filter { abs($0.pt.t - p.t) <= (b - a) / 35 }.min { abs($0.pt.t - p.t) < abs($1.pt.t - p.t) }
    }
    var body: some View {
        let v = pts.map { $0.v }, lo = min(v.min() ?? 0, baseline ?? .infinity), hi = max(v.max() ?? 1, baseline ?? -.infinity), pad = max((hi - lo) * 0.08, 0.0001)
        let hit = sel.flatMap { d in pts.min { abs($0.t - d.timeIntervalSince1970) < abs($1.t - d.timeIntervalSince1970) } }
        Chart {
            ForEach(pts, id: \.t) { p in
                AreaMark(x: .value("Fecha", Date(timeIntervalSince1970: p.t)), yStart: .value("Base", lo - pad), yEnd: .value("Valor", p.v)).foregroundStyle(LinearGradient(colors: [color.opacity(0.28), .clear], startPoint: .top, endPoint: .bottom))
                LineMark(x: .value("Fecha", Date(timeIntervalSince1970: p.t)), y: .value("Valor", p.v)).foregroundStyle(color).lineStyle(StrokeStyle(lineWidth: 2.2))
            }
            if let baseline { RuleMark(y: .value("Cierre anterior", baseline)).foregroundStyle(.secondary.opacity(0.5)).lineStyle(StrokeStyle(lineWidth: 1, dash: [4, 4])) }
            ForEach(marks) { m in
                PointMark(x: .value("Fecha", Date(timeIntervalSince1970: m.pt.t)), y: .value("Valor", m.pt.v)).symbol {
                    Text(m.buy ? "C" : "V").font(.system(size: 10, weight: .bold)).foregroundStyle(.white).frame(width: 17, height: 17).background(m.color, in: .circle).overlay(Circle().stroke(.white, lineWidth: 1.5)).accessibilityLabel(m.label)
                }
            }
            if let hit {
                RuleMark(x: .value("Fecha", Date(timeIntervalSince1970: hit.t))).foregroundStyle(Color.secondary).annotation(position: .top, overflowResolution: .init(x: .fit(to: .chart), y: .disabled)) {
                    VStack { Text(money && st.settings.hideAmounts ? "••••" : Fmt.eur(hit.v)).bold(); Text(Date(timeIntervalSince1970: hit.t).formatted(.dateTime.day().month().hour().minute().locale(Fmt.es))).foregroundStyle(Color.secondary)
                        if let m = near(hit) { Text(m.label).foregroundStyle(m.color).bold() } }.font(.caption2).padding(5).background(.regularMaterial, in: .rect(cornerRadius: 8))
                }
            }
        }
        .chartYScale(domain: (lo - pad)...(hi + pad)).chartXSelection(value: $sel)
        .chartYAxis { AxisMarks(position: .trailing, values: .automatic(desiredCount: 3)) { x in AxisGridLine(); AxisValueLabel { if let d = x.as(Double.self) { Text(money && st.settings.hideAmounts ? "••" : Fmt.num(d, hi - lo < 5 ? 2 : 0)) } } } }
        .chartXAxis { AxisMarks(values: .automatic(desiredCount: 4)) }
    }
}
struct RangePicker: View {
    @Binding var r: Range
    var body: some View { Picker("Periodo", selection: $r) { ForEach(Range.allCases) { Text($0.rawValue).tag($0) } }.pickerStyle(.segmented) }
}

struct Radar: View {
    let scores: [J]
    private func at(_ i: Int, _ r: Double, _ c: CGPoint) -> CGPoint { let a = Double(i) / Double(scores.count) * 2 * .pi - .pi / 2; return CGPoint(x: c.x + cos(a) * r, y: c.y + sin(a) * r) }
    private func poly(_ c: CGPoint, _ r: (Int) -> Double) -> Path { Path { p in p.addLines(scores.indices.map { at($0, r($0), c) }); p.closeSubpath() } }
    var body: some View {
        GeometryReader { g in
            let c = CGPoint(x: g.size.width / 2, y: g.size.height / 2), R = min(g.size.width, g.size.height) / 2 - 26
            ForEach([0.33, 0.66, 1], id: \.self) { f in poly(c) { _ in R * f }.stroke(.secondary.opacity(0.25)) }
            let p = poly(c) { R * max(0.05, Double(scores[$0]["score"].i) / 100) }
            p.fill(Color.teal.opacity(0.25)); p.stroke(Color.teal, lineWidth: 2.5)
            ForEach(scores.indices, id: \.self) { i in Text(scores[i]["name"].text).font(.caption2.weight(.medium)).position(at(i, R + 16, c)) }
        }.accessibilityHidden(true)
    }
}

struct Donut: View {
    let slices: [Slice]
    var body: some View {
        let top = Array(slices.prefix(7)), rest = slices.dropFirst(7).reduce((0.0, 0.0)) { ($0.0 + $1.eur, $0.1 + $1.pct) }
        let all = top + (rest.1 > 0 ? [Slice(name: "Otros", eur: rest.0, pct: rest.1)] : [])
        HStack(spacing: 16) {
            Chart(Array(all.enumerated()), id: \.element.id) { i, s in SectorMark(angle: .value(s.name, s.pct), innerRadius: .ratio(0.62), angularInset: 1.5).cornerRadius(4).foregroundStyle(Color.palette[i % 8]) }.frame(width: 130, height: 130).chartLegend(.hidden)
            VStack(alignment: .leading, spacing: 6) {
                ForEach(Array(all.enumerated()), id: \.element.id) { i, s in HStack(spacing: 6) { Circle().fill(Color.palette[i % 8]).frame(width: 9); Text(s.name).lineLimit(1); Spacer(); Text("\(Fmt.num(s.pct, 0)) %").bold() }.font(.caption) }
            }
        }
    }
}

struct NewsRow: View {
    let n: J
    var body: some View {
        VStack(alignment: .leading, spacing: 6) {
            HStack { if n["impact"].s == "alto" { Pill(t: "Importante", c: .coral) }; if n["warning_es"].exists { Pill(t: "Sin confirmar", c: .warn) }; Spacer(); Text(Fmt.ago(n["published"].s)).font(.caption).foregroundStyle(Color.secondary) }
            Text(n["summary_es"].s ?? n["title"].text).font(.subheadline.weight(.semibold))
            if let w = n["why_es"].s { Text(w).font(.subheadline).foregroundStyle(Color.secondary) }
            if let w = n["warning_es"].s { Label(w, systemImage: "exclamationmark.triangle").font(.caption).foregroundStyle(Color.warn) }
            HStack { ForEach(Array(n["sources"].a.prefix(3).enumerated()), id: \.offset) { _, s in if let u = s["url"].s.flatMap(URL.init(string:)), u.scheme == "https" { Link(s["name"].text, destination: u).font(.caption) } } }
        }
    }
}
