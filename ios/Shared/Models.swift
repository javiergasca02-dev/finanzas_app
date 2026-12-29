import Foundation

/// JSON tolerante: lo que falte o tenga otro tipo da nil en vez de romper la lectura.
struct J {
    let v: Any?
    init(_ v: Any?) { self.v = v is NSNull ? nil : v }
    init(data: Data) { self.init(try? JSONSerialization.jsonObject(with: data)) }

    subscript(_ k: String) -> J { J((v as? [String: Any])?[k]) }
    var s: String? { (v as? String).flatMap { $0.isEmpty ? nil : $0 } }
    var d: Double? { (v as? NSNumber)?.doubleValue }
    var i: Int { (v as? NSNumber)?.intValue ?? 0 }
    var b: Bool { (v as? NSNumber)?.boolValue ?? false }
    var a: [J] { (v as? [Any])?.map { J($0) } ?? [] }
    var o: [String: J] { (v as? [String: Any])?.mapValues { J($0) } ?? [:] }
    var exists: Bool { v != nil }
    var strings: [String] {
        if let arr = v as? [Any] { return arr.map { J($0).text }.filter { !$0.isEmpty } }
        return s.map { [$0] } ?? []
    }
    /// Cualquier valor como texto legible.
    var text: String {
        switch v {
        case let x as String: return x
        case let x as NSNumber: return x.stringValue
        case let x as [Any]: return x.map { "• " + J($0).text }.joined(separator: "\n")
        case let x as [String: Any]: return x.map { "\($0.key): \(J($0.value).text)" }.sorted().joined(separator: "\n")
        default: return ""
        }
    }
}

enum Kind { static let stock = "STOCK", fund = "FUND" }
enum Role { static let holding = "cartera", favorite = "favorito", lookup = "consulta"; static let lookupDays = 2.0 }

/// Mismos campos que en Android: la copia de seguridad sirve en las dos apps.
struct Asset: Codable, Identifiable, Hashable {
    var id: Int64 = 0
    var kind = Kind.stock
    var symbol: String
    var analysisSymbol: String?
    var name: String
    var currency = "EUR"
    var exchange: String?
    var isin: String?
    var broker: String?
    var role = Role.holding
    var important = false
    var thresholdPct: Double?
    var proxySymbol: String?
    var proxyIndex: String?
    var hedged = false
    var entornoJson: String?
    var notes: String?
    var sortOrder = 0
    var createdAt = Int64(Date().timeIntervalSince1970 * 1000)

    init(symbol: String, name: String) { self.symbol = symbol; self.name = name }

    init(from d: Decoder) throws {
        let c = try d.container(keyedBy: CodingKeys.self)
        symbol = try c.decode(String.self, forKey: .symbol)
        name = try c.decode(String.self, forKey: .name)
        id = try c.decodeIfPresent(Int64.self, forKey: .id) ?? 0
        kind = try c.decodeIfPresent(String.self, forKey: .kind) ?? Kind.stock
        analysisSymbol = try c.decodeIfPresent(String.self, forKey: .analysisSymbol)
        currency = try c.decodeIfPresent(String.self, forKey: .currency) ?? "EUR"
        exchange = try c.decodeIfPresent(String.self, forKey: .exchange)
        isin = try c.decodeIfPresent(String.self, forKey: .isin)
        broker = try c.decodeIfPresent(String.self, forKey: .broker)
        role = try c.decodeIfPresent(String.self, forKey: .role) ?? Role.holding
        important = try c.decodeIfPresent(Bool.self, forKey: .important) ?? false
        thresholdPct = try c.decodeIfPresent(Double.self, forKey: .thresholdPct)
        proxySymbol = try c.decodeIfPresent(String.self, forKey: .proxySymbol)
        proxyIndex = try c.decodeIfPresent(String.self, forKey: .proxyIndex)
        hedged = try c.decodeIfPresent(Bool.self, forKey: .hedged) ?? false
        entornoJson = try c.decodeIfPresent(String.self, forKey: .entornoJson)
        notes = try c.decodeIfPresent(String.self, forKey: .notes)
        sortOrder = try c.decodeIfPresent(Int.self, forKey: .sortOrder) ?? 0
        createdAt = try c.decodeIfPresent(Int64.self, forKey: .createdAt) ?? Int64(Date().timeIntervalSince1970 * 1000)
    }

    var backendSymbol: String { analysisSymbol.flatMap { $0.isEmpty ? nil : $0 } ?? symbol }
    var isFund: Bool { kind == Kind.fund }
    var isLookup: Bool { role == Role.lookup }
    var lookupHoursLeft: Double { Double(createdAt) / 3_600_000 + Role.lookupDays * 24 - Date().timeIntervalSince1970 / 3600 }
    var lookupExpired: Bool { isLookup && lookupHoursLeft <= 0 }
    var lookupLeft: String {
        let h = lookupHoursLeft
        return h >= 24 ? "se quita en \(Int((h / 24).rounded(.up))) días" : h >= 1 ? "se quita en \(Int(h)) h" : "se quita enseguida"
    }
}

/// Compra o venta. priceEur = precio por participación en euros; epochDay = días desde 1970.
struct Lot: Codable, Identifiable, Hashable {
    var id: Int64 = 0
    var assetId: Int64
    var type = "BUY"
    var epochDay: Int64
    var quantity: Double
    var priceEur: Double
    var feesEur = 0.0
    var isBuy: Bool { type == "BUY" }

    init(id: Int64 = 0, assetId: Int64, type: String = "BUY", epochDay: Int64, quantity: Double, priceEur: Double, feesEur: Double = 0) {
        self.id = id; self.assetId = assetId; self.type = type; self.epochDay = epochDay
        self.quantity = quantity; self.priceEur = priceEur; self.feesEur = feesEur
    }
    init(from d: Decoder) throws {
        let c = try d.container(keyedBy: CodingKeys.self)
        id = try c.decodeIfPresent(Int64.self, forKey: .id) ?? 0
        assetId = try c.decode(Int64.self, forKey: .assetId)
        type = try c.decodeIfPresent(String.self, forKey: .type) ?? "BUY"
        epochDay = try c.decode(Int64.self, forKey: .epochDay)
        quantity = try c.decode(Double.self, forKey: .quantity)
        priceEur = try c.decode(Double.self, forKey: .priceEur)
        feesEur = try c.decodeIfPresent(Double.self, forKey: .feesEur) ?? 0
    }
}

struct Backup: Codable { var version = 1; var assets: [Asset]; var lots: [Lot] }

struct Settings: Codable, Equatable {
    var ghOwner = "javiergasca02-dev"
    var ghRepo = "finanzas_app"
    var defaultThresholdPct = 10.0
    var sharpMovePct = 3.0
    var maxLossAlertPct = 0.0
    var newsMaxDays = 3
    var analysisMode = false
    var hideAmounts = false
    var lock = false
    var notifyMoves = true
    var notifyNews = true
    var notifyEvents = true
    var disclaimerAccepted = false
}

struct Pt: Codable, Hashable { var t: Double; var v: Double }

struct Quote: Codable {
    var symbol: String
    var currency: String
    var priceEur: Double
    var prevCloseEur: Double?
    var extPct: Double?
    var totalPct: Double?
    var marketState: String?
    var fxNow = 1.0
}

struct Position: Identifiable {
    let asset: Asset
    let lots: [Lot]
    let fifo: Fifo
    let quote: Quote?
    init(_ a: Asset, _ lots: [Lot], _ q: Quote?) { asset = a; self.lots = lots; fifo = Finance.fifo(lots); quote = q }

    var id: Int64 { asset.id }
    var qty: Double { fifo.qty }
    var cost: Double { fifo.cost }
    var held: Bool { qty > 1e-9 }
    var value: Double { quote.map { $0.priceEur * qty } ?? cost }
    var pl: Double { value - cost }
    var plPct: Double { cost > 0 ? pl / cost * 100 : 0 }
    var dayEur: Double { quote.flatMap { q in q.prevCloseEur.map { (q.priceEur - $0) * qty } } ?? 0 }
    var dayPct: Double? { quote?.totalPct }
}

struct Summary {
    let held: [Position]
    init(_ ps: [Position]) { held = ps.filter { $0.held } }
    var value: Double { held.reduce(0) { $0 + $1.value } }
    var cost: Double { held.reduce(0) { $0 + $1.cost } }
    var pl: Double { value - cost }
    var plPct: Double { cost > 0 ? pl / cost * 100 : 0 }
    var dayEur: Double { held.reduce(0) { $0 + $1.dayEur } }
    var dayPct: Double { let b = value - dayEur; return b > 0 ? dayEur / b * 100 : 0 }
}
