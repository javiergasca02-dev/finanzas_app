#if targetEnvironment(simulator)
import Foundation

/// Cartera inventada para las capturas en el simulador. No se incluye en la app instalable.
enum Demo {
    static let on = ProcessInfo.processInfo.arguments.contains("-demo")
    static var screen: String { let a = ProcessInfo.processInfo.arguments; return a.firstIndex(of: "-screen").flatMap { $0 + 1 < a.count ? a[$0 + 1] : nil } ?? "home" }
    private static let px: [String: (Double, Double, Double)] = [ // precio, % hoy, precio hace un año
        "0PF": (14.2, 0.42, 12.1), "NVDA": (121, -3.8, 96), "SAN.MC": (10.7, 1.1, 7.6), "ASML.AS": (1298, 0.9, 980), "IBE.MC": (17.9, -0.4, 16.8),
        "ITX.MC": (51, 0.2, 47), "PLTR": (176, 2.3, 120), "NVO": (44, -1.2, 60), "RKLB": (61, 4.2, 25), "SXR8.DE": (640, 0.4, 560)]

    static func chart(_ s: String, _ range: String) -> RawChart {
        let (p, d, y) = px[s] ?? (100, 0.5, 90), now = Date().timeIntervalSince1970
        let span: Double = ["1d": 28_800, "5d": 432_000, "1mo": 2_592_000, "6mo": 15_552_000, "1y": 31_536_000][range] ?? 63_072_000
        let from = range == "1d" ? p / (1 + d / 100) : p + (y - p) * min(1, span / 31_536_000), n = 100
        var c = RawChart(); c.price = p; c.prev = p / (1 + d / 100); c.state = "REGULAR"; c.start = now - 28_800; c.end = now + 3600
        c.pts = (0..<n).map { i in
            let f = Double(i) / Double(n - 1), w = sin(Double(i) * 0.55) + sin(Double(i) * 0.21) * 1.5
            return Pt(t: now - span * (1 - f), v: from + (p - from) * f + w * p * (range == "1d" ? 0.0011 : 0.009) * (1 - pow(f, 12)))
        }
        return c
    }

    static var backup: Backup {
        var id: Int64 = 0
        func a(_ i: Int64, _ n: String, _ s: String, _ role: String = Role.holding, fund: Bool = false) -> Asset {
            var x = Asset(symbol: s, name: n); x.id = i; x.role = role; x.kind = fund ? Kind.fund : Kind.stock; if fund { x.proxyIndex = "SP500" }; return x
        }
        func l(_ i: Int64, _ ago: Int64, _ q: Double, _ p: Double, sell: Bool = false) -> Lot {
            id += 1; return Lot(id: id, assetId: i, type: sell ? "SELL" : "BUY", epochDay: Finance.today() - ago, quantity: q, priceEur: p, feesEur: 1)
        }
        return Backup(assets: [a(1, "Fidelity S&P 500", "0PF", fund: true), a(2, "NVIDIA", "NVDA"), a(3, "Banco Santander", "SAN.MC"), a(4, "ASML Holding", "ASML.AS"),
                               a(5, "Iberdrola", "IBE.MC"), a(6, "Inditex", "ITX.MC"), a(7, "Palantir", "PLTR", Role.favorite), a(8, "Novo Nordisk", "NVO", Role.favorite), a(20, "Rocket Lab", "RKLB", Role.lookup)],
                      lots: [l(1, 340, 420, 11.9), l(1, 210, 300, 12.4), l(1, 60, 150, 13.9), l(2, 320, 12, 98), l(2, 190, 6, 131), l(2, 110, 5, 162, sell: true), l(3, 280, 90, 7.4),
                             l(4, 250, 1, 1010), l(5, 160, 40, 18.6), l(6, 300, 10, 47), l(6, 80, 10, 54.5, sell: true)])
    }

    static var backend: J {
        let t = Finance.today(), names = ["Precio", "Crecimiento", "Solidez", "Analistas", "Momento", "Estabilidad"]
        func iso(_ h: Double) -> String { ISO8601DateFormatter().string(from: Date().addingTimeInterval(-h * 3600)) }
        func d(_ n: Int64) -> String { Finance.iso.string(from: Date(timeIntervalSince1970: Double(t + n) * 86400)) }
        let txt = ["Pagas 24 veces el beneficio esperado; con lo que crece es razonable.", "Respecto a hace un año: ventas +96 % y beneficio +144 %.", "Se queda 50 € de cada 100 que vende; deuda baja.",
                   "Opinión favorable, fiabilidad media.", "El precio está por debajo de su media de 50 días.", "Se mueve de media un 3,7 % al día."]
        func asset(_ n: String, _ sec: String, _ c: String, _ s: [Int]) -> [String: Any] {
            ["name": n, "fundamentals": ["sector_es": sec, "country": c, "forward_pe": 24.0, "pe": 32.0, "dividend_yield": 0.02, "fifty_two_high": 212.0, "fifty_two_low": 118.0],
             "signal": ["action": "mantener", "confidence": "media", "reasons": ["El negocio sigue creciendo con fuerza."], "risks": ["Depende de pocos clientes muy grandes."]],
             "technical": ["bias": "bajista", "indicators": ["rsi": 41.0, "sma50": 131.0, "sma200": 118.0], "levels": [["price": 118.0, "kind": "soporte", "distance_pct": -2.5, "explanation": "El precio rebotó aquí 4 veces en el último año."]]],
             "analysts": ["score": 63, "label": "Favorable", "trust": "baja", "n": 65, "upside_pct": 56.0, "counts": ["strongBuy": 11, "buy": 40, "hold": 12, "sell": 2, "strongSell": 0],
                          "pros": ["78 % recomienda comprar."], "cons": ["Últimas revisiones: 0 al alza y 13 a la baja."], "note": "Los analistas suelen ser optimistas."],
             "scorecard": s.enumerated().map { ["key": names[$0.offset].lowercased(), "name": names[$0.offset], "score": $0.element, "text": txt[$0.offset]] as [String: Any] },
             "analysis": ["resumen_simple": "\(n) sigue vendiendo mucho, pero la acción lleva semanas cayendo por miedo a que baje el gasto en IA.", "resumen_hoy": "\(n): el mercado mira sus próximas ventas",
                          "situacion": "Los inversores dudan de si el ritmo de crecimiento se puede mantener.", "consecuencias": "Puede seguir moviéndose con fuerza hasta los próximos resultados.",
                          "opinion_analistas": "La mayoría recomienda comprar, pero están bajando su precio objetivo.", "riesgos": ["Límites a la exportación de chips"], "vigilar": ["Resultados del mes que viene"]] as [String: Any]]
        }
        return J(["generated_at": iso(0.3), "assets": ["NVDA": asset("NVIDIA", "Tecnología", "EE. UU.", [94, 100, 98, 63, 33, 13]), "SAN.MC": asset("Santander", "Finanzas", "España", [94, 48, 90, 77, 48, 71]),
            "ASML.AS": asset("ASML", "Tecnología", "Países Bajos", [54, 100, 97, 94, 40, 44]), "IBE.MC": asset("Iberdrola", "Servicios públicos", "España", [50, 52, 45, 50, 48, 88]),
            "PLTR": asset("Palantir", "Tecnología", "EE. UU.", [37, 100, 98, 72, 85, 38]), "NVO": asset("Novo Nordisk", "Salud", "Dinamarca", [88, 20, 80, 44, 12, 40]), "RKLB": asset("Rocket Lab", "Industria", "EE. UU.", [20, 95, 40, 70, 80, 25])],
            "funds": ["1": ["estimated_change_pct": 0.42, "brief": ["titular": "El S&P 500 sube un 0,4 %: Apple y JPMorgan compensan la caída de NVIDIA", "porque": "Apple sube tras sus ventas navideñas.", "consecuencias": "Día tranquilo para tu fondo."],
                "sector_weights": ["Tecnología": 35.8, "Finanzas": 12.5, "Salud": 10.5, "Consumo cíclico": 9.9, "Comunicación": 9.2, "Industria": 7.8, "Energía": 3.6, "Servicios públicos": 2.1],
                "top_holdings": [["symbol": "AAPL", "name": "Apple", "weight": 7.85], ["symbol": "MSFT", "name": "Microsoft", "weight": 5.4], ["symbol": "NVDA", "name": "Nvidia", "weight": 5.3]],
                "contributors_pos": [["name": "Apple", "return_pct": 1.9, "contribution_pts": 0.15]], "contributors_neg": [["name": "NVIDIA", "return_pct": -3.8, "contribution_pts": -0.2]]] as [String: Any]],
            "agenda": [["id": "b", "date": d(1), "time": "07:00", "type": "resultados", "title": "ASML Holding presenta resultados", "detail": "Suele moverse más de lo normal ese día.", "importance": "alta", "role": "cartera"],
                ["id": "c", "date": d(1), "time": "20:00", "type": "banco_central", "title": "La Fed decide los tipos de interés", "detail": "Suele mover toda la bolsa, incluido tu fondo.", "importance": "alta", "role": "mercado"],
                ["id": "d", "date": d(2), "time": "22:30", "type": "resultados", "title": "Apple presenta resultados", "detail": "Pesa un 7,8 % en tu fondo.", "importance": "alta", "role": "fondo"],
                ["id": "f", "date": d(9), "time": "07:00", "type": "resultados", "title": "Banco Santander presenta resultados", "detail": "Fecha prevista.", "importance": "alta", "role": "cartera", "estimate": true]],
            "week": ["texto": "Semana fuerte: ASML presenta resultados y la Fed decide los tipos. Después toca Apple, la empresa que más pesa en tu fondo."],
            "news": [["id": "n1", "title": "x", "published": iso(3), "tickers": ["NVDA"], "impact": "alto", "score": 2.0, "summary_es": "EE. UU. estudia nuevos límites a la venta de chips", "why_es": "Reduciría las ventas de NVIDIA en Asia.", "verification": "confirmado", "sources": [["name": "Reuters", "url": "https://example.com"]]],
                ["id": "n2", "title": "y", "published": iso(9), "tickers": ["PLTR"], "impact": "medio", "score": 1.1, "summary_es": "Rumor de un gran contrato público para Palantir", "verification": "sospecha", "warning_es": "Solo lo cuenta una fuente: puede no ser cierto.", "sources": [["name": "Blog", "url": "https://example.com"]]]]] as [String: Any])
    }
}
#endif
