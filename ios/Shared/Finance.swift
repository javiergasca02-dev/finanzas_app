import Foundation

struct OpenLot { var epochDay: Int64; var qty: Double; var unitCost: Double }
struct Fifo {
    var open: [OpenLot] = []
    var realized = 0.0
    var qty: Double { open.reduce(0) { $0 + $1.qty } }
    var cost: Double { open.reduce(0) { $0 + $1.qty * $1.unitCost } }
    var avg: Double { qty > 1e-9 ? cost / qty : 0 }
}

struct Sale { let lot: Lot; let cost: Double; let gain: Double; var pct: Double { cost > 0 ? gain / cost * 100 : 0 } }

enum Tone { case good, neutral, caution, bad }

enum Finance {
    static let madrid = TimeZone(identifier: "Europe/Madrid")!
    static var cal: Calendar { var c = Calendar(identifier: .gregorian); c.timeZone = madrid; c.locale = Locale(identifier: "es_ES"); return c }
    static let iso: DateFormatter = {
        let f = DateFormatter(); f.locale = Locale(identifier: "en_US_POSIX"); f.timeZone = TimeZone(identifier: "UTC"); f.dateFormat = "yyyy-MM-dd"; return f
    }()

    /// Día natural de Madrid de un instante.
    static func day(_ epochSec: Double) -> Int64 {
        Int64(((epochSec + Double(madrid.secondsFromGMT(for: Date(timeIntervalSince1970: epochSec)))) / 86400).rounded(.down))
    }
    static func today() -> Int64 { day(Date().timeIntervalSince1970) }
    static func day(iso s: String) -> Int64? { iso.date(from: String(s.prefix(10))).map { Int64($0.timeIntervalSince1970 / 86400) } }
    static func date(_ day: Int64) -> Date { Date(timeIntervalSince1970: Double(day) * 86400 + 43200) }

    static func sorted(_ lots: [Lot]) -> [Lot] { lots.sorted { ($0.epochDay, $0.isBuy ? 0 : 1, $0.id) < ($1.epochDay, $1.isBuy ? 0 : 1, $1.id) } }

    /// ¿En algún momento se vende más de lo que había?
    static func oversold(_ lots: [Lot]) -> Bool {
        var q = 0.0
        return sorted(lots).contains { q += $0.isBuy ? $0.quantity : -$0.quantity; return q < -1e-6 }
    }
    /// Admite coma o punto decimal y puntos de millar si hay coma (1.234,56).
    static func parseNum(_ s: String) -> Double? {
        let x = s.trimmingCharacters(in: .whitespaces)
        return Double(x.contains(",") ? x.replacingOccurrences(of: ".", with: "").replacingOccurrences(of: ",", with: ".") : x).flatMap { $0.isFinite ? $0 : nil }
    }
    /// Punto del gráfico de una operación: el de ese día con el precio más parecido. Nil si es anterior al gráfico.
    static func markerIndex(_ pts: [Pt], day d: Int64, price: Double) -> Int? {
        let days = pts.map { day($0.t) }
        guard let f = days.first, d >= f else { return nil }
        return days.indices.filter { days[$0] == d }.min { abs(pts[$0].v - price) < abs(pts[$1].v - price) } ?? days.lastIndex { $0 <= d }
    }

    /// Ventas por FIFO, como exige Hacienda.
    static func fifo(_ lots: [Lot]) -> Fifo {
        var r = Fifo()
        for l in sorted(lots) {
            let fee = l.quantity > 0 ? l.feesEur / l.quantity : 0
            if l.isBuy { r.open.append(OpenLot(epochDay: l.epochDay, qty: l.quantity, unitCost: l.priceEur + fee)); continue }
            var left = l.quantity
            while left > 1e-12, let first = r.open.first {
                let used = min(first.qty, left)
                r.realized += used * (l.priceEur - fee - first.unitCost)
                left -= used
                if first.qty - used > 1e-12 { r.open[0].qty -= used } else { r.open.removeFirst() }
            }
        }
        return r
    }

    static func sales(_ lots: [Lot]) -> [Sale] {
        let s = sorted(lots)
        return s.indices.filter { !s[$0].isBuy }.map { i in
            let a = fifo(Array(s[..<i])), b = fifo(Array(s[...i]))
            return Sale(lot: s[i], cost: a.cost - b.cost, gain: b.realized - a.realized)
        }
    }

    static func qty(_ lots: [Lot], at t: Double) -> Double {
        let d = day(t); return lots.filter { $0.epochDay <= d }.reduce(0) { $0 + ($1.isBuy ? $1.quantity : -$1.quantity) }
    }
    static func cost(_ lots: [Lot], at t: Double) -> Double { let d = day(t); return fifo(lots.filter { $0.epochDay <= d }).cost }
    static func price(_ s: [Pt], at t: Double) -> Double { (s.last { $0.t <= t } ?? s[0]).v }

    /// Participaciones si cada compra y venta se hubiera hecho en un índice por el mismo importe.
    static func unitsIfIndex(_ lots: [Lot], _ index: [Pt], at t: Double) -> Double {
        let d = day(t); var u = 0.0
        for l in sorted(lots) where l.epochDay <= d {
            let p = price(index, at: Double(l.epochDay) * 86400 + 72_000), eur = l.quantity * l.priceEur
            u += l.isBuy ? (eur + l.feesEur) / p : -(eur - l.feesEur) / p
        }
        return max(0, u)
    }

    static func savingsTax(_ base: Double, already: Double = 0) -> Double {
        guard base > 0 else { return 0 }
        var tax = 0.0, low = 0.0
        for (up, rate) in [(6_000.0, 0.19), (50_000, 0.21), (200_000, 0.23), (300_000, 0.27), (Double.greatestFiniteMagnitude, 0.30)] {
            let a = max(low, already), b = min(up, already + base)
            if b > a { tax += (b - a) * rate }
            low = up
        }
        return tax
    }

    struct Sell { let proceeds, cost, gain, tax, net: Double }
    static func simulateSell(_ lots: [Lot], qty: Double, price: Double) -> Sell {
        var left = qty, cost = 0.0
        for o in fifo(lots).open where left > 1e-12 { let u = min(o.qty, left); cost += u * o.unitCost; left -= u }
        let p = (qty - left) * price, tax = savingsTax(p - cost)
        return Sell(proceeds: p, cost: cost, gain: p - cost, tax: tax, net: p - tax)
    }

    /// Tu regla: no vender con menos de `threshold` % de beneficio.
    static func personal(_ signal: J, gain: Double?, threshold: Double, held: Bool) -> (title: String, tone: Tone) {
        guard let act = signal["action"].s else { return ("Sin análisis todavía", .neutral) }
        let bad = signal["deteriorating"].b, thr = String(format: "%.0f", threshold)
        if !held {
            switch act {
            case "comprar": return ("Posible punto de entrada", .good)
            case "vender": return ("No comprar por ahora", .bad)
            default: return ("Esperar", .neutral)
            }
        }
        let reached = (gain ?? 0) >= threshold
        switch act {
        case "vender": return reached ? ("Considerar vender o recoger parte", .caution) : ("Mantener (tu regla del +\(thr) %)", bad ? .bad : .caution)
        case "comprar": return (reached ? "Mantener (objetivo alcanzado)" : "Mantener / ampliar", .good)
        default: return (reached ? "Mantener: puedes asegurar parte" : "Mantener", .neutral)
        }
    }
}

struct Slice: Identifiable { let name: String; let eur: Double; let pct: Double; var id: String { name } }
struct Exposure: Identifiable { let name: String; let direct: Double; let funds: Double; let pct: Double; var id: String { name } }
struct AssetResult: Identifiable {
    let p: Position; let bought, sold, realized, open: Double
    var id: Int64 { p.id }
    var total: Double { realized + open }
    var pct: Double { bought > 0 ? total / bought * 100 : 0 }
}
struct Operation: Identifiable {
    let p: Position; let lot: Lot; let sale: Sale?
    var id: Int64 { lot.id }
    var amount: Double { lot.quantity * lot.priceEur + (lot.isBuy ? lot.feesEur : -lot.feesEur) }
}
struct Brief: Identifiable {
    let assetId: Int64; let isFund: Bool; let name, title: String
    let why, consequences: String?
    let watch: [String]; let change: Double?; let weight, priority: Double
    let news, keyNews: [J]; let drivers: [J]; let notable: Bool
    var id: Int64 { assetId }
    var warning: Bool { keyNews.contains { $0["warning_es"].s != nil } }
}

enum Insights {
    static let unknown = "Sin clasificar"

    private static func slices(_ m: [String: Double]) -> [Slice] {
        let t = m.values.reduce(0, +); guard t > 0 else { return [] }
        return m.map { Slice(name: $0.key, eur: $0.value, pct: $0.value / t * 100) }
            .sorted { ($0.name == unknown ? 1 : 0, -$0.eur, $0.name) < ($1.name == unknown ? 1 : 0, -$1.eur, $1.name) }
    }
    static func fund(_ a: Asset, _ b: J) -> J { b["funds"][String(a.id)] }

    static func sectorMap(_ ps: [Position], _ b: J) -> [String: Double] {
        var m: [String: Double] = [:]
        for p in ps where p.held {
            if p.asset.isFund {
                let w = fund(p.asset, b)["sector_weights"].o.compactMapValues { $0.d }, sum = w.values.reduce(0, +)
                if sum <= 0 { m[unknown, default: 0] += p.value } else { for (k, v) in w { m[k, default: 0] += p.value * v / sum } }
            } else { m[b["assets"][p.asset.backendSymbol]["fundamentals"]["sector_es"].s ?? unknown, default: 0] += p.value }
        }
        return m
    }
    static func sectors(_ ps: [Position], _ b: J) -> [Slice] { slices(sectorMap(ps, b)) }
    static func countries(_ ps: [Position], _ b: J) -> [Slice] {
        var m: [String: Double] = [:]
        for p in ps where p.held {
            let c = p.asset.isFund ? ((p.asset.proxyIndex ?? "SP500") == "SP500" ? "EE. UU." : "Global (fondo)")
                : b["assets"][p.asset.backendSymbol]["fundamentals"]["country"].s ?? unknown
            m[c, default: 0] += p.value
        }
        return slices(m)
    }
    static func positions(_ ps: [Position]) -> [Slice] {
        let s = Summary(ps); return s.held.sorted { $0.value > $1.value }.map { Slice(name: $0.asset.name, eur: $0.value, pct: s.value > 0 ? $0.value / s.value * 100 : 0) }
    }

    /// Dinero real en cada empresa: acciones directas + lo que hay dentro de los fondos.
    static func exposure(_ ps: [Position], _ b: J) -> [Exposure] {
        let held = ps.filter { $0.held }, total = held.reduce(0) { $0 + $1.value }
        guard total > 0 else { return [] }
        var names: [String: String] = [:], dir: [String: Double] = [:], via: [String: Double] = [:]
        for p in held {
            if p.asset.isFund {
                for h in fund(p.asset, b)["top_holdings"].a {
                    guard let s = h["symbol"].s, let w = h["weight"].d else { continue }
                    if names[s] == nil { names[s] = h["name"].s ?? s }
                    via[s, default: 0] += p.value * w / 100
                }
            } else { names[p.asset.backendSymbol] = p.asset.name; dir[p.asset.backendSymbol, default: 0] += p.value }
        }
        return names.map { s, n in Exposure(name: n, direct: dir[s] ?? 0, funds: via[s] ?? 0, pct: ((dir[s] ?? 0) + (via[s] ?? 0)) / total * 100) }
            .sorted { ($0.pct, $1.name) > ($1.pct, $0.name) }
    }
    static func warnings(_ ps: [Position], _ b: J) -> [String] {
        var out: [String] = []
        if let e = exposure(ps, b).first, e.pct >= 20 {
            out.append("\(e.name) es el \(Fmt.num(e.pct, 0)) % de tu dinero" + (e.funds > 0 && e.direct > 0 ? " contando lo que hay dentro de tu fondo." : "."))
        }
        if let s = sectors(ps, b).first(where: { $0.name != unknown }), s.pct >= 40 { out.append("\(s.name) pesa un \(Fmt.num(s.pct, 0)) %: si ese sector cae, lo notarás mucho.") }
        return out
    }

    static func results(_ ps: [Position]) -> [AssetResult] {
        ps.filter { !$0.lots.isEmpty }.map { p in
            AssetResult(p: p, bought: p.lots.filter { $0.isBuy }.reduce(0) { $0 + $1.quantity * $1.priceEur + $1.feesEur },
                        sold: p.lots.filter { !$0.isBuy }.reduce(0) { $0 + $1.quantity * $1.priceEur - $1.feesEur },
                        realized: p.fifo.realized, open: p.held ? p.pl : 0)
        }.sorted { $0.total > $1.total }
    }
    static func operations(_ ps: [Position]) -> [Operation] {
        ps.flatMap { p -> [Operation] in
            let s = Dictionary(uniqueKeysWithValues: Finance.sales(p.lots).map { ($0.lot.id, $0) })
            return p.lots.map { Operation(p: p, lot: $0, sale: s[$0.id]) }
        }.sorted { ($0.lot.epochDay, $0.lot.id) > ($1.lot.epochDay, $1.lot.id) }
    }

    static func week(_ b: J, days: Int64, from today: Int64 = Finance.today()) -> [J] {
        b["agenda"].a.filter { e in
            guard let d = e["date"].s.flatMap(Finance.day(iso:)) else { return false }
            return d >= today && d < today + days && e["role"].s != Role.lookup
        }
    }
    static func parse(_ iso: String?) -> Date? {
        guard let s = iso else { return nil }
        let f = ISO8601DateFormatter(); f.formatOptions = [.withInternetDateTime, .withFractionalSeconds]
        if let d = f.date(from: s) { return d }
        f.formatOptions = [.withInternetDateTime]
        if let d = f.date(from: s) { return d }
        // Python escribe microsegundos (6 cifras); se quitan
        return f.date(from: s.replacingOccurrences(of: #"\.\d+"#, with: "", options: .regularExpression))
    }
    static func news(_ b: J, maxDays: Int) -> [J] {
        let lim = Date().addingTimeInterval(-Double(maxDays) * 86400)
        return b["news"].a.filter { (parse($0["published"].s) ?? Date()) > lim }
    }

    struct Impact { let before, after: Double; let sector: String?; let secBefore, secAfter: Double; let avgBefore: Double?; let avgAfter, units: Double }
    static func impact(_ p: Position, _ ps: [Position], _ b: J, amount: Double) -> Impact? {
        guard let price = p.quote?.priceEur, price > 0 else { return nil }
        let total = ps.filter { $0.held }.reduce(0) { $0 + $1.value }, now = p.held ? p.value : 0, units = amount / price
        let sec = b["assets"][p.asset.backendSymbol]["fundamentals"]["sector_es"].s, sv = sec.flatMap { sectorMap(ps, b)[$0] } ?? 0
        func share(_ x: Double, _ t: Double) -> Double { t > 0 ? x / t * 100 : 0 }
        return Impact(before: share(now, total), after: share(now + amount, total + amount), sector: sec, secBefore: share(sv, total),
                      secAfter: share(sv + amount, total + amount), avgBefore: p.held ? p.fifo.avg : nil, avgAfter: (p.fifo.cost + amount) / (p.qty + units), units: units)
    }

    static func verdict(_ scores: [J]) -> (title: String, avg: Int)? {
        guard scores.count >= 3 else { return nil }
        let v = scores.map { $0["score"].i }, avg = v.reduce(0, +) / v.count, weak = v.filter { $0 < 30 }.count
        return (avg >= 62 && weak == 0 ? "Tiene buena pinta" : avg < 42 || weak >= 3 ? "Mejor esperar" : "Hay dudas", avg)
    }

    // Resúmenes del día, ordenados por dinero, movimiento e importancia de sus noticias
    static func briefs(_ ps: [Position], _ b: J, sharp: Double) -> [Brief] {
        let total = max(ps.filter { $0.held }.reduce(0) { $0 + $1.value }, 1)
        let all = b["news"].a, byId = Dictionary(all.compactMap { n in n["id"].s.map { ($0, n) } }, uniquingKeysWith: { a, _ in a })
        func top(_ x: [J]) -> [J] { x.sorted { ($0["score"].d ?? 0) > ($1["score"].d ?? 0) } }
        return ps.compactMap { p -> Brief? in
            guard p.held || p.asset.role == Role.favorite else { return nil }
            let w = p.held ? p.value / total : 0
            var title: String?, why: String?, cons: String?, watch: [String] = [], news: [J], keys: [String], drivers: [J] = [], ch = p.dayPct
            if p.asset.isFund {
                let f = fund(p.asset, b), br = f["brief"]
                ch = f["estimated_change_pct"].d ?? ch
                news = top(all.filter { $0["funds"].strings.contains(String(p.asset.id)) })
                (title, why, cons, watch, keys) = (br["titular"].s, br["porque"].s, br["consecuencias"].s, br["vigilar"].strings, br["noticias_clave"].strings)
                drivers = (f["contributors_neg"].a.prefix(3) + f["contributors_pos"].a.prefix(3)).sorted { abs($0["contribution_pts"].d ?? 0) > abs($1["contribution_pts"].d ?? 0) }
            } else {
                let an = b["assets"][p.asset.backendSymbol]["analysis"]
                news = top(all.filter { $0["tickers"].strings.contains(p.asset.backendSymbol) })
                (title, why, cons, watch, keys) = (an["resumen_hoy"].s, an["situacion"].s, an["consecuencias"].s, an["vigilar"].strings, an["noticias_clave"].strings)
            }
            var kn = keys.compactMap { byId[$0] }; if kn.isEmpty { kn = Array(news.prefix(3)) }
            let best = news.first?["score"].d ?? 0, move = min(3, abs(ch ?? 0) / max(sharp, 0.5))
            let pr = (p.held ? w.squareRoot() : 0.08) * ((p.asset.isFund ? 0.6 : 0.3) + move + min(1, best / 2.5))
            return Brief(assetId: p.id, isFund: p.asset.isFund, name: p.asset.name, title: title ?? "\(p.asset.name) \(Fmt.pct(ch))", why: why, consequences: cons, watch: watch,
                         change: ch, weight: w * 100, priority: pr, news: news, keyNews: kn, drivers: drivers,
                         notable: p.asset.isFund || abs(ch ?? 0) >= sharp / 2 || best >= 1.5)
        }.sorted { $0.priority > $1.priority }
    }
}

enum Fmt {
    static let es = Locale(identifier: "es_ES")
    private static func f(_ dec: Int, plus: Bool = false) -> NumberFormatter {
        let n = NumberFormatter(); n.locale = Locale(identifier: "de_DE"); /* mismos signos que en español, con punto también en 1.234 */ n.numberStyle = .decimal; n.minimumFractionDigits = dec; n.maximumFractionDigits = dec
        n.usesGroupingSeparator = true; if plus { n.positivePrefix = "+" }; return n
    }
    static func num(_ v: Double?, _ dec: Int = 2) -> String { v.flatMap { f(dec).string(from: $0 as NSNumber) } ?? "—" }
    static func eur(_ v: Double?, cents: Bool = true, signed: Bool = false) -> String {
        guard let v else { return "—" }; return (f(cents ? 2 : 0, plus: signed).string(from: v as NSNumber) ?? "—") + "\u{00a0}€"
    }
    static func pct(_ v: Double?, _ dec: Int = 2) -> String { v.map { (f(dec, plus: true).string(from: $0 as NSNumber) ?? "") + "\u{00a0}%" } ?? "—" }
    static func ago(_ iso: String?) -> String {
        guard let d = Insights.parse(iso) else { return "" }
        let m = Int(Date().timeIntervalSince(d) / 60)
        return m < 1 ? "ahora" : m < 60 ? "hace \(m) min" : m < 1440 ? "hace \(m / 60) h" : "hace \(m / 1440) d"
    }
    static func first(_ s: String) -> String { s.prefix(1).uppercased() + s.dropFirst() }
    static func time(_ d: Date) -> String { let f = DateFormatter(); f.locale = es; f.timeZone = Finance.madrid; f.dateFormat = "HH:mm"; return f.string(from: d) }
    static func date(_ day: Int64, _ format: String) -> String {
        let f = DateFormatter(); f.locale = es; f.timeZone = Finance.madrid; f.dateFormat = format; return f.string(from: Finance.date(day))
    }
}
