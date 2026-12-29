import BackgroundTasks
import Foundation
import LocalAuthentication
import UserNotifications
import WidgetKit

/// Lectura y envío al servidor de análisis (GitHub). Solo se sube la lista de valores, nunca cantidades ni precios de compra.
struct GitHub {
    let s: Settings
    var token: String { Keychain.get("token") }
    var pass: String { Keychain.get("frase") }
    var canWrite: Bool { !token.isEmpty && !pass.isEmpty }

    private func call(_ path: String, _ method: String = "GET", _ body: [String: Any]? = nil, raw: Bool = false) async throws -> (Int, Data) {
        guard let u = URL(string: "https://api.github.com/repos/\(s.ghOwner)/\(s.ghRepo)\(path)") else { throw AppError("Repositorio no válido") }
        var r = URLRequest(url: u, cachePolicy: .reloadIgnoringLocalCacheData, timeoutInterval: 30); r.httpMethod = method
        r.setValue("Bearer \(token)", forHTTPHeaderField: "Authorization"); r.setValue("2022-11-28", forHTTPHeaderField: "X-GitHub-Api-Version")
        r.setValue(raw ? "application/vnd.github.raw+json" : "application/vnd.github+json", forHTTPHeaderField: "Accept")
        if let body { r.httpBody = try JSONSerialization.data(withJSONObject: body) }
        let (d, resp) = try await URLSession.shared.data(for: r); return ((resp as? HTTPURLResponse)?.statusCode ?? 0, d)
    }

    func fetch() async throws -> J {
        guard !pass.isEmpty else { throw AppError("Falta la frase de cifrado en Ajustes") }
        var env: (Int, Data)
        if token.isEmpty {
            guard let u = URL(string: "https://raw.githubusercontent.com/\(s.ghOwner)/\(s.ghRepo)/data/latest.enc.json?t=\(Int(Date().timeIntervalSince1970 / 60))") else { throw AppError("Repositorio no válido") }
            let (d, r) = try await URLSession.shared.data(from: u); env = ((r as? HTTPURLResponse)?.statusCode ?? 0, d)
        } else { env = try await call("/contents/latest.enc.json?ref=data", raw: true) }
        guard env.0 == 200 else { throw AppError(env.0 == 404 ? "Aún no hay análisis en el servidor" : env.0 == 401 ? "El token no vale o ha caducado" : "GitHub responde \(env.0)") }
        guard let plain = try? CryptoBox.decrypt(env.1, pass) else { throw AppError("La frase no coincide con la del servidor (FINANZAS_KEY)") }
        Disk.raw("analisis.json", plain); return J(data: plain)
    }

    static func config(_ assets: [Asset], threshold: Double) -> [String: Any] {
        var seen = Set<String>()
        let stocks = assets.filter { !$0.isFund && !$0.lookupExpired }.sorted { !$0.isLookup && $1.isLookup }.filter { seen.insert($0.backendSymbol).inserted }.map { a -> [String: Any] in
            var o: [String: Any] = ["symbol": a.backendSymbol, "name": a.name, "role": a.role, "important": a.important, "threshold_pct": a.thresholdPct ?? threshold]
            if let e = a.entornoJson.flatMap({ J(data: Data($0.utf8)).v as? [String: Any] }) { o["entorno"] = e }
            return o
        }
        let funds = assets.filter { $0.isFund }.map { a -> [String: Any] in
            var o: [String: Any] = ["id": String(a.id), "name": a.name, "symbol": a.symbol, "proxy": a.proxyIndex ?? "SP500", "hedged": a.hedged]
            if let i = a.isin { o["isin"] = i }; return o
        }
        return ["version": 1, "stocks": stocks, "funds": funds, "general_queries": ["stock market today Wall Street", "Federal Reserve interest rates", "Trump tariffs markets", "Bolsa hoy Ibex Wall Street"]]
    }

    @discardableResult func upload(_ assets: [Asset]) async throws -> Bool {
        guard canWrite, !assets.isEmpty else { return false } // nunca se pisa la lista del servidor con una cartera vacía
        let plain = try JSONSerialization.data(withJSONObject: Self.config(assets, threshold: s.defaultThresholdPct), options: .sortedKeys)
        guard UserDefaults.standard.data(forKey: "config") != plain else { return false }
        let (bc, _) = try await call("/branches/config")
        if bc == 404 {
            let (_, d) = try await call("/git/ref/heads/main"); guard let sha = J(data: d)["object"]["sha"].s else { throw AppError("No encuentro la rama main") }
            _ = try await call("/git/refs", "POST", ["ref": "refs/heads/config", "sha": sha])
        }
        let (_, old) = try await call("/contents/config.enc.json?ref=config")
        var body: [String: Any] = ["message": "Actualizar configuración (cifrada)", "branch": "config", "content": try CryptoBox.encrypt(plain, pass).base64EncodedString()]
        if let sha = J(data: old)["sha"].s { body["sha"] = sha }
        let (c, _) = try await call("/contents/config.enc.json", "PUT", body); guard (200..<300).contains(c) else { throw AppError("GitHub no aceptó la lista (\(c))") }
        UserDefaults.standard.set(plain, forKey: "config"); return true
    }
    func run(quick: Bool = false) async throws {
        var b: [String: Any] = ["ref": "main"]; if quick { b["inputs"] = ["modo": "rapido"] }
        let (c, _) = try await call("/actions/workflows/backend.yml/dispatches", "POST", b); guard (200..<300).contains(c) else { throw AppError("No se pudo lanzar el análisis (\(c))") }
    }
    func runIfStale(_ b: J) async {
        guard canWrite else { return }
        let c = Finance.cal.dateComponents([.weekday, .hour], from: .now), open = (2...6).contains(c.weekday ?? 1) && (8...22).contains(c.hour ?? 0)
        let age = Insights.parse(b["generated_at"].s).map { Date().timeIntervalSince($0) } ?? .infinity, last = UserDefaults.standard.double(forKey: "auto"), now = Date().timeIntervalSince1970
        guard age > (open ? 3600 : 28_800), now - last > 2400 else { return }
        UserDefaults.standard.set(now, forKey: "auto"); try? await run()
    }
}

@MainActor final class Store: ObservableObject {
    @Published var data = Disk.portfolio
    @Published var settings = Disk.settings { didSet { Disk.settings = settings } }
    @Published var backend = Disk.backend
    @Published var positions: [Position] = []
    @Published var loading = false
    @Published var error: String?
    @Published var locked: Bool
    @Published var path: [Route] = []
    @Published var tab = 0
    private var leftAt: Date?
    private var authenticating = false

    init() {
        locked = Disk.settings.lock
        #if targetEnvironment(simulator)
        if Demo.on { data = Demo.backup; backend = Demo.backend; locked = false }
        #endif
        rebuild()
    }
    var isDemo: Bool {
        #if targetEnvironment(simulator)
        return Demo.on
        #else
        return false
        #endif
    }
    var gh: GitHub { GitHub(s: settings) }
    var summary: Summary { Summary(positions) }
    var fresh: J { backend }
    func pos(_ id: Int64) -> Position? { positions.first { $0.id == id } }

    private func rebuild() {
        let q = Dictionary(positions.map { ($0.id, $0.quote) }, uniquingKeysWith: { a, _ in a }), lots = Dictionary(grouping: data.lots, by: { $0.assetId })
        positions = data.assets.filter { !$0.lookupExpired }.map { Position($0, lots[$0.id] ?? [], q[$0.id] ?? nil) }
    }
    private func save() {
        rebuild(); if !isDemo { Disk.portfolio = data }
        Task { await refresh(); if !isDemo { do { try await gh.upload(data.assets) } catch { self.error = error.localizedDescription } } }
    }

    func refresh() async {
        guard !loading else { return }; loading = true; defer { loading = false }
        let ps = await Market.shared.positions(data)
        // si falta la conexión se conserva el último precio conocido
        let old = Dictionary(positions.map { ($0.id, $0.quote) }, uniquingKeysWith: { a, _ in a }), ids = Set(data.assets.map { $0.id })
        positions = ps.filter { ids.contains($0.id) }.map { p in p.quote == nil ? Position(p.asset, p.lots, old[p.id] ?? nil) : p }
        if isDemo { return }
        if !gh.pass.isEmpty { do { backend = try await gh.fetch(); error = nil } catch { self.error = error.localizedDescription } }
        await gh.runIfStale(backend); await publish()
    }
    private func publish() async {
        guard positions.contains(where: { $0.quote != nil }) || data.assets.isEmpty else { return }
        Disk.write("widget.json", Snapshot.make(positions, backend, sharp: settings.sharpMovePct, series: await Market.shared.series(positions, .d1)))
        WidgetCenter.shared.reloadAllTimelines(); Notifier.check(positions, backend, settings)
    }
    /// En segundo plano, cuando iOS lo permite.
    func background() async { await refresh(); _ = try? await gh.upload(data.assets); Notifier.schedule() }

    func save(_ a: Asset, _ lot: Lot? = nil) -> Int64 {
        var a = a
        if a.id == 0 { a.id = (data.assets.map { $0.id }.max() ?? 0) + 1; a.sortOrder = data.assets.count; data.assets.append(a) }
        else if let i = data.assets.firstIndex(where: { $0.id == a.id }) { data.assets[i] = a }
        if var l = lot { l.assetId = a.id; l.id = (data.lots.map { $0.id }.max() ?? 0) + 1; data.lots.append(l) }
        save(); return a.id
    }
    func delete(_ a: Asset) { data.assets.removeAll { $0.id == a.id }; data.lots.removeAll { $0.assetId == a.id }; path = []; save() }
    /// Nueva o corregida.
    func save(_ l: Lot) {
        var l = l
        if l.id == 0 { l.id = (data.lots.map { $0.id }.max() ?? 0) + 1; data.lots.append(l) } else if let i = data.lots.firstIndex(where: { $0.id == l.id }) { data.lots[i] = l }
        // al comprarla deja de ser consulta o favorita: así nunca caduca
        if l.isBuy, let i = data.assets.firstIndex(where: { $0.id == l.assetId }) { data.assets[i].role = Role.holding }
        save()
    }
    func delete(_ l: Lot) { data.lots.removeAll { $0.id == l.id }; save() }

    func lookup(_ f: Found) async -> Int64 {
        if let a = data.assets.first(where: { $0.symbol == f.symbol && !$0.lookupExpired }) { return a.id }
        data.assets.removeAll { $0.lookupExpired }
        var a = Asset(symbol: f.symbol, name: f.name); a.role = Role.lookup; a.exchange = f.exchange
        let id = save(a)
        if gh.canWrite, !isDemo { do { try await gh.upload(data.assets); try await gh.run(quick: true) } catch { self.error = error.localizedDescription } }
        return id
    }

    func export() -> URL? {
        let u = FileManager.default.temporaryDirectory.appendingPathComponent("finanzas-copia.json")
        guard let d = try? JSONEncoder().encode(data) else { return nil }; try? d.write(to: u, options: .completeFileProtection); return u
    }
    func restore(_ d: Data) throws {
        guard let b = try? JSONDecoder().decode(Backup.self, from: d) else { throw AppError("Ese archivo no es una copia de Finanzas") }
        let ids = Set(b.assets.map { $0.id })
        guard ids.count == b.assets.count, b.lots.allSatisfy({ ids.contains($0.assetId) && $0.quantity > 0 && $0.priceEur >= 0 }) else { throw AppError("La copia está dañada") }
        data = b; save()
    }

    // MARK: bloqueo opcional
    func unlock() {
        guard locked, !authenticating else { return }; authenticating = true
        Task { let ok = await Self.authenticate("Entrar en Finanzas"); authenticating = false; if ok { locked = false } }
    }
    static func authenticate(_ why: String) async -> Bool {
        let c = LAContext(); var e: NSError?
        guard c.canEvaluatePolicy(.deviceOwnerAuthentication, error: &e) else { return false }
        return (try? await c.evaluatePolicy(.deviceOwnerAuthentication, localizedReason: why)) ?? false
    }
    func setLock(_ on: Bool) { Task { if await Self.authenticate(on ? "Activar el bloqueo" : "Quitar el bloqueo") { settings.lock = on } else { error = "No se ha podido comprobar. ¿Tienes código en el iPhone?" } } }
    func left() { leftAt = Date(); Notifier.schedule() }
    func back() {
        if settings.lock, let l = leftAt, Date().timeIntervalSince(l) > 120 { locked = true }
        leftAt = nil; if locked { unlock() }
    }
    func open(_ u: URL) {
        guard u.scheme == "finanzas" else { return }
        if u.host == "week" { path = []; tab = 2 } else if let id = Int64(u.lastPathComponent), data.assets.contains(where: { $0.id == id }) { path = [u.host == "buy" ? .buy(id) : .asset(id)] }
    }
}

enum Notifier {
    static let task = "finanzas.refresh"
    static func schedule() { let r = BGAppRefreshTaskRequest(identifier: task); r.earliestBeginDate = Date().addingTimeInterval(1800); try? BGTaskScheduler.shared.submit(r) }
    static func ask() { UNUserNotificationCenter.current().requestAuthorization(options: [.alert, .sound]) { _, _ in } }

    private static func once(_ id: String, _ title: String, _ body: String, url: String? = nil) {
        var seen = UserDefaults.standard.stringArray(forKey: "avisos") ?? []; guard !seen.contains(id) else { return }
        seen.append(id); UserDefaults.standard.set(Array(seen.suffix(400)), forKey: "avisos")
        let c = UNMutableNotificationContent(); c.title = title; c.body = body; c.sound = .default; if let url { c.userInfo = ["url": url] }
        UNUserNotificationCenter.current().add(UNNotificationRequest(identifier: id, content: c, trigger: nil))
    }
    static func check(_ ps: [Position], _ b: J, _ s: Settings) {
        let today = Finance.today()
        if s.notifyMoves {
            for p in ps where p.held {
                guard let d = p.dayPct, abs(d) >= s.sharpMovePct else { continue }
                once("move-\(p.asset.symbol)-\(today)-\(d > 0)-\(Int(abs(d) / s.sharpMovePct))", "\(d > 0 ? "🚀" : "⚡") \(p.asset.name) \(Fmt.pct(d))", "Movimiento brusco hoy. Valor de tu posición: \(Fmt.eur(p.value))", url: "finanzas://asset/\(p.id)")
            }
        }
        for p in ps where p.asset.isLookup && b["assets"][p.asset.backendSymbol].exists {
            once("lookup-\(p.id)-\(p.asset.createdAt)", "🔎 Análisis de \(p.asset.name) listo", "Toca para ver si tiene buena pinta.", url: "finanzas://buy/\(p.id)")
        }
        // primera vez: no soltar de golpe todos los avisos antiguos del servidor
        let first = !UserDefaults.standard.bool(forKey: "avisosListos"); UserDefaults.standard.set(true, forKey: "avisosListos")
        for a in b["alerts"].a {
            guard let id = a["id"].s else { continue }
            if first { UserDefaults.standard.set((UserDefaults.standard.stringArray(forKey: "avisos") ?? []) + [id], forKey: "avisos"); continue }
            let ok = id.hasPrefix("news-") ? s.notifyNews : s.notifyEvents
            if !ok || (!s.analysisMode && (id.hasPrefix("lvl-") || id.hasPrefix("pat-"))) { continue }
            once(id, a["title"].text, a["body"].text)
        }
    }
}
