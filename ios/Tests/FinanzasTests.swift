import SwiftUI
import XCTest
@testable import Finanzas

final class FinanzasTests: XCTestCase {
    /// Cifrado por el servidor (Python) con una frase de prueba.
    let server = #"""
{"v": 1, "kdf": "PBKDF2-SHA256", "iter": 200000, "salt": "dQ82D6TT5IQO+JM39hTtTg==", "iv": "w0iuRBI5vmJ38MML", "ct": "kTIUiEw0r+9Hhxep/2lyjsncc5+OVJCefHE13w+b7xEytOYLQ3fH6Dk="}
"""#

    func testCifradoCompatible() throws {
        let j = J(data: try CryptoBox.decrypt(Data(server.utf8), "frase de prueba"))
        XCTAssertEqual(j["hola"].s, "ñ €"); XCTAssertEqual(j["n"].d, 1.5)
        XCTAssertThrowsError(try CryptoBox.decrypt(Data(server.utf8), "otra"))
        let e = try CryptoBox.encrypt(Data("abc".utf8), "x"); XCTAssertEqual(try CryptoBox.decrypt(e, "x"), Data("abc".utf8))
    }
    private func l(_ id: Int64, _ t: String, _ d: Int64, _ q: Double, _ p: Double, _ f: Double = 0) -> Lot { Lot(id: id, assetId: 1, type: t, epochDay: d, quantity: q, priceEur: p, feesEur: f) }

    func testFifo() {
        let lots = [l(1, "BUY", 1, 10, 100, 1), l(2, "BUY", 5, 10, 120), l(3, "SELL", 9, 15, 150, 1)], f = Finance.fifo(lots)
        XCTAssertEqual(f.qty, 5, accuracy: 1e-9); XCTAssertEqual(f.avg, 120, accuracy: 1e-9)
        XCTAssertEqual(f.realized, 648, accuracy: 1e-6) // 15·150 − 1 − (1001 + 600)
        XCTAssertEqual(Finance.sales(lots).first!.gain, f.realized, accuracy: 1e-6)
        XCTAssertEqual(Finance.savingsTax(7000), 6000 * 0.19 + 1000 * 0.21, accuracy: 1e-6)
    }
    func testOperaciones() {
        XCTAssertTrue(Finance.oversold([l(1, "BUY", 10, 5, 1), l(2, "SELL", 9, 1, 1)]))
        XCTAssertFalse(Finance.oversold([l(3, "BUY", 10, 5, 1), l(2, "SELL", 10, 5, 1)]))
        XCTAssertEqual(Finance.parseNum("1.234,56"), 1234.56); XCTAssertEqual(Finance.parseNum("0.125"), 0.125); XCTAssertNil(Finance.parseNum("hola"))
        let days: [Double] = [0, 1, 1, 3]; var pts: [Pt] = []
        for (i, d) in days.enumerated() { pts.append(Pt(t: d * 86400 + 40000 + Double(i), v: 10 + Double(i))) }
        XCTAssertEqual(Finance.markerIndex(pts, day: 1, price: 12.1), 2); XCTAssertEqual(Finance.markerIndex(pts, day: 2, price: 0), 2); XCTAssertNil(Finance.markerIndex(pts, day: -1, price: 0))
    }
    func testCopiaDeAndroid() throws {
        let s = #"{"version":1,"assets":[{"id":3,"kind":"FUND","symbol":"0P1.F","name":"Fondo","proxyIndex":"SP500"},{"id":4,"symbol":"NVDA","name":"NVIDIA","thresholdPct":12.5}],"lots":[{"id":1,"assetId":3,"epochDay":20000,"quantity":1.5,"priceEur":10.0}]}"#
        let b = try JSONDecoder().decode(Backup.self, from: Data(s.utf8))
        XCTAssertTrue(b.assets[0].isFund); XCTAssertEqual(b.assets[1].thresholdPct, 12.5); XCTAssertTrue(b.lots[0].isBuy)
        let c = GitHub.config(b.assets, threshold: 10), t = String(decoding: try JSONSerialization.data(withJSONObject: c), as: UTF8.self)
        XCTAssertFalse(t.contains("quantity") || t.contains("priceEur")); XCTAssertTrue(t.contains(#""id":"3""#))
    }
    func testNumerosYFechas() {
        XCTAssertEqual(Fmt.eur(1234.5), "1.234,50\u{a0}€"); XCTAssertEqual(Fmt.pct(-1.234), "-1,23\u{a0}%")
        XCTAssertNotNil(Insights.parse("2026-12-28T21:57:11.123456+00:00")); XCTAssertNotNil(Insights.parse("2026-12-28T21:57:11Z"))
        XCTAssertEqual(Finance.day(iso: "1970-01-02"), 1)
    }
    /// Cada pantalla se dibuja sin quedarse colgada.
    @MainActor func testPantallas() {
        let st = Store(); st.data = Demo.backup; st.backend = Demo.backend; st.positions = Demo.backup.assets.map { a in Position(a, Demo.backup.lots.filter { $0.assetId == a.id }, Quote(symbol: a.symbol, currency: "EUR", priceEur: 50, prevCloseEur: 49, totalPct: 2)) }
        func draw(_ n: String, _ v: some View) {
            let t = Date(), w = UIWindow(frame: CGRect(x: 0, y: 0, width: 393, height: 852)); w.rootViewController = UIHostingController(rootView: v.environmentObject(st)); w.isHidden = false; w.layoutIfNeeded()
            RunLoop.main.run(until: Date().addingTimeInterval(0.5)); let s = Date().timeIntervalSince(t); print("PANTALLA \(n) \(s) s"); XCTAssertLessThan(s, 15, n); w.isHidden = true
        }
        draw("semana", WeekView()); draw("historial", PortfolioView(tab: 2)); draw("reparto", PortfolioView()); draw("noticias", NewsView()); draw("inicio", HomeView())
        draw("ficha", NavigationStack { AssetView(id: 2) }); draw("compra", BuyView(id: 7)); draw("operacion", TradeSheet(assetId: 2)); draw("corregir", TradeSheet(lot: Demo.backup.lots[1]))
    }
    func testCarteraDeEjemplo() async {
        let b = Demo.backup, lots = Dictionary(grouping: b.lots, by: { $0.assetId }), ps = b.assets.map { Position($0, lots[$0.id] ?? [], Quote(symbol: $0.symbol, currency: "EUR", priceEur: 10, prevCloseEur: 9.9, totalPct: 1)) }
        XCTAssertEqual(Insights.sectors(ps, Demo.backend).reduce(0) { $0 + $1.pct }, 100, accuracy: 1e-6)
        XCTAssertFalse(Insights.briefs(ps, Demo.backend, sharp: 3).isEmpty); XCTAssertEqual(Insights.week(Demo.backend, days: 7).count, 3)
        let m = Market.merge([([Pt(t: 1, v: 1), Pt(t: 3, v: 2)], 1), ([Pt(t: 2, v: 5)], 4)], day: true)
        XCTAssertEqual(m.pts.map { $0.v }, [5, 6, 7]); XCTAssertEqual(m.baseline, 5)
    }
}
