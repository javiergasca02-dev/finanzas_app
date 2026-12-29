import CommonCrypto
import CryptoKit
import Foundation
import Security

struct AppError: LocalizedError { let m: String; init(_ m: String) { self.m = m }; var errorDescription: String? { m } }

// MARK: - Cifrado (mismo formato que Android y el servidor)
enum CryptoBox {
    private static var cache: [String: SymmetricKey] = [:]
    private static let lock = NSLock()

    private static func derive(_ pass: String, _ salt: Data, _ iter: Int) throws -> SymmetricKey {
        let k = pass + salt.base64EncodedString() + "\(iter)"
        lock.lock(); defer { lock.unlock() }
        if let c = cache[k] { return c }
        var out = [UInt8](repeating: 0, count: 32)
        let pw = Array(pass.utf8).map { Int8(bitPattern: $0) }, s = [UInt8](salt)
        let r = CCKeyDerivationPBKDF(CCPBKDFAlgorithm(kCCPBKDF2), pw, pw.count, s, s.count, CCPseudoRandomAlgorithm(kCCPRFHmacAlgSHA256), UInt32(iter), &out, 32)
        guard r == kCCSuccess else { throw AppError("No se pudo preparar la clave") }
        let key = SymmetricKey(data: out); cache[k] = key; return key
    }
    static func encrypt(_ plain: Data, _ pass: String) throws -> Data {
        let salt = Data((0..<16).map { _ in UInt8.random(in: 0...255) })
        let box = try AES.GCM.seal(plain, using: derive(pass, salt, 200_000))
        return try JSONSerialization.data(withJSONObject: ["v": 1, "kdf": "PBKDF2-SHA256", "iter": 200_000, "salt": salt.base64EncodedString(),
            "iv": Data(box.nonce).base64EncodedString(), "ct": (box.ciphertext + box.tag).base64EncodedString()] as [String: Any])
    }
    static func decrypt(_ env: Data, _ pass: String) throws -> Data {
        let j = J(data: env)
        guard let salt = j["salt"].s.flatMap({ Data(base64Encoded: $0) }), let iv = j["iv"].s.flatMap({ Data(base64Encoded: $0) }),
              let ct = j["ct"].s.flatMap({ Data(base64Encoded: $0) }), ct.count > 16 else { throw AppError("Archivo cifrado dañado") }
        let box = try AES.GCM.SealedBox(nonce: AES.GCM.Nonce(data: iv), ciphertext: ct.dropLast(16), tag: ct.suffix(16))
        return try AES.GCM.open(box, using: derive(pass, salt, j["iter"].exists ? j["iter"].i : 200_000))
    }
}

/// Token y frase en el llavero del iPhone: no salen de este dispositivo.
enum Keychain {
    private static func q(_ k: String) -> [String: Any] { [kSecClass as String: kSecClassGenericPassword, kSecAttrService as String: "finanzas", kSecAttrAccount as String: k] }
    static func get(_ k: String) -> String {
        var d = q(k); d[kSecReturnData as String] = true; var r: AnyObject?
        guard SecItemCopyMatching(d as CFDictionary, &r) == errSecSuccess, let data = r as? Data else { return "" }
        return String(decoding: data, as: UTF8.self)
    }
    static func set(_ k: String, _ v: String) {
        SecItemDelete(q(k) as CFDictionary); guard !v.isEmpty else { return }
        var d = q(k); d[kSecValueData as String] = Data(v.utf8); d[kSecAttrAccessible as String] = kSecAttrAccessibleAfterFirstUnlockThisDeviceOnly
        SecItemAdd(d as CFDictionary, nil)
    }
}

// MARK: - Archivos compartidos entre la app y los widgets
enum Disk {
    static let dir: URL = {
        for g in groups() { if let u = FileManager.default.containerURL(forSecurityApplicationGroupIdentifier: g) { return u } }
        return FileManager.default.urls(for: .documentDirectory, in: .userDomainMask)[0]
    }()
    /// Al instalar sin la App Store, el instalador cambia el nombre del grupo: se lee del permiso con el que se firmó.
    private static func groups() -> [String] {
        var out: [String] = []
        if let u = Bundle.main.url(forResource: "embedded", withExtension: "mobileprovision"), let d = try? Data(contentsOf: u),
           let a = d.range(of: Data("<?xml".utf8)), let b = d.range(of: Data("</plist>".utf8)), a.lowerBound < b.upperBound,
           let p = try? PropertyListSerialization.propertyList(from: d[a.lowerBound..<b.upperBound], format: nil) as? [String: Any],
           let e = p["Entitlements"] as? [String: Any], let g = e["com.apple.security.application-groups"] as? [String] { out += g }
        out += Bundle.main.object(forInfoDictionaryKey: "ALTAppGroups") as? [String] ?? []
        return out + ["group.com.javier.finanzas"]
    }
    static func read<T: Decodable>(_ n: String, _ t: T.Type) -> T? { (try? Data(contentsOf: dir.appendingPathComponent(n))).flatMap { try? JSONDecoder().decode(t, from: $0) } }
    static func write<T: Encodable>(_ n: String, _ v: T) {
        if let d = try? JSONEncoder().encode(v) { raw(n, d) }
    }
    static func raw(_ n: String, _ d: Data) { try? d.write(to: dir.appendingPathComponent(n), options: [.atomic, .completeFileProtectionUntilFirstUserAuthentication]) }
    static func data(_ n: String) -> Data? { try? Data(contentsOf: dir.appendingPathComponent(n)) }

    static var portfolio: Backup {
        get { read("cartera.json", Backup.self) ?? Backup(assets: [], lots: []) }
        set { write("cartera.json", newValue) }
    }
    static var settings: Settings {
        get {
            // si una versión nueva añade ajustes, se conservan los guardados
            guard let base = try? JSONEncoder().encode(Settings()), var d = J(data: base).v as? [String: Any] else { return Settings() }
            if let old = data("ajustes.json").flatMap({ J(data: $0).v as? [String: Any] }) { d.merge(old) { $1 } }
            return (try? JSONSerialization.data(withJSONObject: d)).flatMap { try? JSONDecoder().decode(Settings.self, from: $0) } ?? Settings()
        }
        set { write("ajustes.json", newValue) }
    }
    static var backend: J { data("analisis.json").map { J(data: $0) } ?? J(nil) }
}

// MARK: - Precios (Yahoo Finance)
enum Range: String, CaseIterable, Identifiable {
    case d1 = "Hoy", d5 = "Semana", m1 = "Mes", m6 = "6 meses", y1 = "Año", y5 = "5 años"
    var id: String { rawValue }
    var q: (range: String, interval: String, pre: Bool, ttl: Double) {
        switch self {
        case .d1: return ("1d", "5m", true, 55)
        case .d5: return ("5d", "15m", true, 300)
        case .m1: return ("1mo", "60m", false, 900)
        case .m6: return ("6mo", "1d", false, 3600)
        case .y1: return ("1y", "1d", false, 3600)
        case .y5: return ("5y", "1wk", false, 21600)
        }
    }
}

struct RawChart {
    var currency = "EUR"; var price: Double?; var prev: Double?; var state: String?; var pts: [Pt] = []; var start: Double?; var end: Double?
}
struct EurSeries { var pts: [Pt]; var prevEur: Double?; var fx: Double; var raw: RawChart }
struct Found: Identifiable { let symbol, name: String; let exchange, type: String?; var id: String { symbol } }

actor Market {
    static let shared = Market()
    private var cache: [String: (Date, RawChart)] = [:]

    private func get(_ url: String) async throws -> J {
        guard let u = URL(string: url) else { throw AppError("Dirección no válida") }
        var r = URLRequest(url: u, timeoutInterval: 20)
        r.setValue("Mozilla/5.0 (iPhone; CPU iPhone OS 18_0 like Mac OS X) AppleWebKit/605.1.15 (KHTML, like Gecko) Version/18.0 Mobile/15E148 Safari/604.1", forHTTPHeaderField: "User-Agent")
        let (d, resp) = try await URLSession.shared.data(for: r)
        guard (resp as? HTTPURLResponse)?.statusCode == 200 else { throw AppError("Yahoo no responde") }
        return J(data: d)
    }
    private func enc(_ s: String) -> String { s.addingPercentEncoding(withAllowedCharacters: .alphanumerics) ?? s }

    static func parse(_ j: J) -> RawChart? {
        guard let r = j["chart"]["result"].a.first else { return nil }
        let m = r["meta"], ts = r["timestamp"].a, cl = r["indicators"]["quote"].a.first?["close"].a ?? []
        var c = RawChart()
        c.currency = m["currency"].s ?? "EUR"; c.price = m["regularMarketPrice"].d; c.prev = m["chartPreviousClose"].d ?? m["previousClose"].d
        c.state = m["marketState"].s
        c.start = m["currentTradingPeriod"]["regular"]["start"].d; c.end = m["currentTradingPeriod"]["regular"]["end"].d
        c.pts = zip(ts, cl).compactMap { t, v in t.d.flatMap { t in v.d.map { Pt(t: t, v: $0) } } }
        return c
    }

    func chart(_ sym: String, range: String, interval: String, pre: Bool = false, ttl: Double) async throws -> RawChart {
        #if targetEnvironment(simulator)
        if Demo.on { return Demo.chart(sym, range) }
        #endif
        let key = "\(sym)|\(range)|\(interval)"
        if let (at, c) = cache[key], Date().timeIntervalSince(at) < ttl { return c }
        var last: Error = AppError("Sin datos de \(sym)")
        for h in ["query1", "query2"] {
            do {
                if let c = Self.parse(try await get("https://\(h).finance.yahoo.com/v8/finance/chart/\(enc(sym))?range=\(range)&interval=\(interval)&includePrePost=\(pre)")) {
                    cache[key] = (Date(), c); return c
                }
            } catch { last = error }
        }
        throw last
    }

    private static func fxPair(_ c: String) -> (String, Double)? {
        switch c {
        case "EUR": return nil
        case "GBp", "GBX": return ("GBPEUR=X", 0.01)
        case "ILA": return ("ILSEUR=X", 0.01)
        case "ZAc": return ("ZAREUR=X", 0.01)
        default: return (c.uppercased() + "EUR=X", 1)
        }
    }
    static func convert(_ c: RawChart, fx: [Pt], fxNow: Double, factor: Double) -> EurSeries {
        func rate(_ t: Double) -> Double {
            guard let f = fx.first else { return fxNow }
            if t < f.t { return f.v * factor }
            var lo = 0, hi = fx.count - 1
            while lo < hi { let m = (lo + hi + 1) / 2; if fx[m].t <= t { lo = m } else { hi = m - 1 } }
            return fx[lo].v * factor
        }
        return EurSeries(pts: c.pts.map { Pt(t: $0.t, v: $0.v * rate($0.t)) }, prevEur: c.prev.map { $0 * (c.pts.first.map { rate($0.t - 3600) } ?? fxNow) }, fx: fxNow, raw: c)
    }

    func eur(_ sym: String, _ r: Range) async throws -> EurSeries {
        let c = try await chart(sym, range: r.q.range, interval: r.q.interval, pre: r.q.pre, ttl: r.q.ttl)
        guard let (pair, k) = Self.fxPair(c.currency) else { return EurSeries(pts: c.pts, prevEur: c.prev, fx: 1, raw: c) }
        let fr = r == .d1 ? Range.d5 : r
        let f = try await chart(pair, range: fr.q.range, interval: fr.q.interval, pre: fr.q.pre, ttl: 300)
        guard let now = f.price ?? f.pts.last?.v else { throw AppError("Sin cambio de divisa") }
        return Self.convert(c, fx: f.pts, fxNow: now * k, factor: k)
    }

    /// Fondo: valor liquidativo diario en euros.
    func nav(_ sym: String, range: String = "1mo", interval: String = "1d") async throws -> EurSeries {
        let c = try await chart(sym, range: range, interval: interval, ttl: 1800)
        guard let (pair, k) = Self.fxPair(c.currency) else { return EurSeries(pts: c.pts, prevEur: nil, fx: 1, raw: c) }
        let f = try await chart(pair, range: "5d", interval: "1d", ttl: 1800)
        guard let now = f.price ?? f.pts.last?.v else { throw AppError("Sin cambio de divisa") }
        return EurSeries(pts: c.pts.map { Pt(t: $0.t, v: $0.v * now * k) }, prevEur: nil, fx: now * k, raw: c)
    }

    func quote(_ a: Asset) async throws -> Quote {
        if a.isFund {
            let s = try await nav(a.symbol), n = s.pts.count
            guard let last = s.pts.last?.v ?? s.raw.price.map({ $0 * s.fx }) else { throw AppError("Sin valor liquidativo") }
            let prev = n >= 2 ? s.pts[n - 2].v : nil
            return Quote(symbol: a.symbol, currency: s.raw.currency, priceEur: last, prevCloseEur: prev, extPct: nil, totalPct: prev.map { (last / $0 - 1) * 100 }, marketState: "NAV", fxNow: s.fx)
        }
        let s = try await eur(a.symbol, .d1)
        guard let reg = s.raw.price.map({ $0 * s.fx }) ?? s.pts.last?.v else { throw AppError("Sin precio") }
        let last = s.pts.last, price = last?.v ?? reg
        var ext: Double?
        if let t = last?.t, let st = s.raw.start, let en = s.raw.end, t >= en || t < st, reg > 0 { let e = (price / reg - 1) * 100; if abs(e) > 0.001 { ext = e } }
        return Quote(symbol: a.symbol, currency: s.raw.currency, priceEur: price, prevCloseEur: s.prevEur, extPct: ext,
                     totalPct: s.prevEur.flatMap { $0 > 0 ? (price / $0 - 1) * 100 : nil }, marketState: s.raw.state, fxNow: s.fx)
    }

    /// Precio en euros en una fecha pasada, para proponerlo al apuntar una operación.
    nonisolated func price(_ a: Asset, on d: Int64) async -> Double? {
        let old = d < Finance.today() - 360
        let s = a.isFund ? try? await nav(a.symbol, range: old ? "5y" : "1y", interval: old ? "1wk" : "1d") : try? await eur(a.symbol, old ? .y5 : .y1)
        return s.flatMap { x in Finance.markerIndex(x.pts, day: d, price: 0).map { x.pts[$0].v } }
    }

    func search(_ q: String) async throws -> [Found] {
        try await get("https://query2.finance.yahoo.com/v1/finance/search?q=\(enc(q))&quotesCount=12&newsCount=0&lang=es-ES&region=ES")["quotes"].a.compactMap { j in
            j["symbol"].s.map { Found(symbol: $0, name: j["longname"].s ?? j["shortname"].s ?? $0, exchange: j["exchDisp"].s, type: j["quoteType"].s) }
        }
    }

    nonisolated func positions(_ b: Backup) async -> [Position] {
        let lots = Dictionary(grouping: b.lots, by: { $0.assetId })
        return await withTaskGroup(of: (Int, Position).self) { g in
            for (i, a) in b.assets.enumerated() where !a.lookupExpired {
                g.addTask { (i, Position(a, lots[a.id] ?? [], try? await self.quote(a))) }
            }
            var out: [(Int, Position)] = []; for await x in g { out.append(x) }
            return out.sorted { $0.0 < $1.0 }.map { $0.1 }
        }
    }

    /// Valor de un conjunto de posiciones a lo largo del tiempo.
    nonisolated func series(_ ps: [Position], _ r: Range) async -> (pts: [Pt], baseline: Double?) {
        var parts: [(pts: [Pt], base: Double?)] = []
        for p in ps where r != .d1 || p.held {
            if p.asset.isFund, r == .d1 || r == .d5 {
                // durante el día el fondo no publica precio: se estima con un ETF del mismo índice
                guard let nav = p.quote?.priceEur, p.held else { continue }
                let v = nav * p.qty
                guard let s = try? await eur(p.asset.proxySymbol ?? "SXR8.DE", r), let base = s.prevEur ?? s.pts.first?.v, base > 0 else { parts.append(([Pt(t: 0, v: v)], v)); continue }
                parts.append((s.pts.map { Pt(t: $0.t, v: v * $0.v / base) }, v))
            } else if p.asset.isFund {
                guard let s = try? await nav(p.asset.symbol, range: r.q.range, interval: r == .y5 ? "1wk" : "1d") else { continue }
                parts.append((s.pts.map { Pt(t: $0.t, v: $0.v * Finance.qty(p.lots, at: $0.t)) }, nil))
            } else if let s = try? await eur(p.asset.symbol, r) {
                parts.append((s.pts.map { Pt(t: $0.t, v: $0.v * (r == .d1 ? p.qty : Finance.qty(p.lots, at: $0.t))) }, s.prevEur.map { $0 * p.qty }))
            }
        }
        return Self.merge(parts, day: r == .d1)
    }
    static func merge(_ parts: [(pts: [Pt], base: Double?)], day: Bool) -> (pts: [Pt], baseline: Double?) {
        let times = Set(parts.flatMap { $0.pts.map { $0.t } }.filter { $0 > 0 }).sorted()
        var idx = [Int](repeating: 0, count: parts.count), out: [Pt] = []
        for t in times {
            var sum = 0.0
            for (i, p) in parts.enumerated() where !p.pts.isEmpty {
                while idx[i] + 1 < p.pts.count, p.pts[idx[i] + 1].t <= t { idx[i] += 1 }
                sum += p.pts[idx[i]].t <= t ? p.pts[idx[i]].v : (p.base ?? p.pts[0].v)
            }
            out.append(Pt(t: t, v: sum))
        }
        return (out, day ? parts.reduce(0) { $0 + ($1.base ?? $1.pts.first?.v ?? 0) } : nil)
    }

    struct Evolution { var value: [Pt] = [], invested: [Pt] = [], index: [Pt] = [] }
    nonisolated func evolution(_ ps: [Position], months: Int?) async -> Evolution {
        let lots = ps.flatMap { $0.lots }
        guard let first = lots.map({ $0.epochDay }).min() else { return Evolution() }
        let today = Finance.today(), from = max(first, months.map { today - Int64($0) * 30 } ?? first), r: Range = today - from > 360 ? .y5 : .y1
        let val = await series(ps, r).pts.filter { Int64($0.t / 86400) >= from }
        guard val.count > 1 else { return Evolution() }
        var e = Evolution(value: val, invested: val.map { p in Pt(t: p.t, v: ps.reduce(0) { $0 + Finance.cost($1.lots, at: p.t) }) })
        if let s = try? await eur("SXR8.DE", r).pts, let f = s.first, Int64(f.t / 86400) <= first + 10 {
            e.index = val.map { Pt(t: $0.t, v: Finance.unitsIfIndex(lots, s, at: $0.t) * Finance.price(s, at: $0.t)) }
        }
        return e
    }
}

func downsample(_ v: [Double], _ n: Int) -> [Double] {
    guard v.count > n else { return v }
    return (0..<n).map { v[$0 * v.count / n] } + [v[v.count - 1]]
}

// MARK: - Datos ya preparados para los widgets
struct Snapshot: Codable {
    struct Row: Codable, Identifiable { var id: Int64; var name: String; var symbol: String; var value: Double; var price: Double; var day: Double?; var weight: Double; var fund: Bool; var held: Bool }
    struct Event: Codable, Identifiable { var id: String; var day: Int64; var time: String?; var title: String; var type: String; var mine: Bool }
    struct News: Codable, Identifiable { var id: Int64; var title: String; var change: Double?; var warning: Bool; var fund: Bool }
    var at = Date(); var value = 0.0, dayEur = 0.0, dayPct = 0.0, pl = 0.0, plPct = 0.0
    var series: [Double] = []; var baseline: Double?
    var rows: [Row] = []; var events: [Event] = []; var news: [News] = []
    var empty: Bool { rows.isEmpty }

    static func make(_ ps: [Position], _ b: J, sharp: Double, series s: (pts: [Pt], baseline: Double?)) -> Snapshot {
        let sm = Summary(ps); var x = Snapshot()
        (x.value, x.dayEur, x.dayPct, x.pl, x.plPct) = (sm.value, sm.dayEur, sm.dayPct, sm.pl, sm.plPct)
        x.series = downsample(s.pts.map { $0.v }, 90); x.baseline = s.baseline
        x.rows = ps.filter { !$0.asset.isLookup }.map { p in
            Row(id: p.id, name: p.asset.name, symbol: p.asset.symbol, value: p.held ? p.value : 0, price: p.quote?.priceEur ?? 0, day: p.dayPct,
                weight: p.held && sm.value > 0 ? p.value / sm.value * 100 : 0, fund: p.asset.isFund, held: p.held)
        }.sorted { $0.value > $1.value }
        x.events = Insights.week(b, days: 14).prefix(12).compactMap { e in
            e["date"].s.flatMap(Finance.day(iso:)).map { Event(id: e["id"].s ?? e["title"].text, day: $0, time: e["time"].s, title: e["title"].text, type: e["type"].s ?? "", mine: e["role"].s == Role.holding) }
        }
        x.news = Insights.briefs(ps, b, sharp: sharp).filter { $0.notable }.prefix(6).map { News(id: $0.assetId, title: $0.title, change: $0.change, warning: $0.warning, fund: $0.isFund) }
        return x
    }
    /// Lo calcula el propio widget con precios recientes; si no hay red, usa lo último guardado.
    static func fresh() async -> Snapshot {
        let old = Disk.read("widget.json", Snapshot.self), b = Disk.portfolio
        guard !b.assets.isEmpty else { return Snapshot() }
        let ps = await Market.shared.positions(b)
        guard ps.contains(where: { $0.quote != nil }) else { return old ?? Snapshot() }
        let s = make(ps, Disk.backend, sharp: Disk.settings.sharpMovePct, series: await Market.shared.series(ps, .d1))
        Disk.write("widget.json", s); return s
    }
}
