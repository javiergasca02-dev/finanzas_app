import Charts
import SwiftUI
import UniformTypeIdentifiers

// MARK: - Inicio
struct HomeView: View {
    @EnvironmentObject var st: Store
    @State private var r = Range.d1
    @State private var s: (pts: [Pt], baseline: Double?) = ([], nil)
    var body: some View {
        Page {
            if st.data.assets.isEmpty { empty } else {
                hero
                Card { if s.pts.count > 1 { LineChart(pts: s.pts, baseline: s.baseline, color: (s.pts.last!.v >= (s.baseline ?? s.pts[0].v)) ? .up : .down).frame(height: 180) } else { ProgressView().frame(maxWidth: .infinity, minHeight: 180) }; RangePicker(r: $r)
                    if r == .d1 || r == .d5, st.positions.contains(where: { $0.held && $0.asset.isFund }) { Text("Tus fondos publican su valor una vez al día: aquí su movimiento es una estimación.").font(.caption).foregroundStyle(Color.secondary) } }
                let br = Insights.briefs(st.positions, st.backend, sharp: st.settings.sharpMovePct).filter { $0.notable }
                if !br.isEmpty { Card("Lo importante de hoy") { ForEach(br.prefix(4)) { b in BriefRow(b: b); if b.id != br.prefix(4).last?.id { Divider() } } } }
                group("Fondos", st.positions.filter { $0.held && $0.asset.isFund })
                group("Acciones", st.positions.filter { $0.held && !$0.asset.isFund })
                group("Favoritas", st.positions.filter { !$0.held && $0.asset.role == Role.favorite })
                group("Consultas", st.positions.filter { $0.asset.isLookup })
                if let g = st.backend["generated_at"].s { Text("Análisis \(Fmt.ago(g))").font(.caption).foregroundStyle(Color.secondary) }
            }
        }
        .task(id: "\(r.rawValue)\(st.data.lots.count)\(st.positions.filter { $0.quote != nil }.count)") { let x = await Market.shared.series(st.positions, r); if !Task.isCancelled { s = x } }
    }
    private var hero: some View {
        let m = st.summary
        return VStack(alignment: .leading, spacing: 6) {
            Text("Tienes").foregroundStyle(.white.opacity(0.8))
            Money(v: m.value).font(.system(size: 38, weight: .bold, design: .rounded)).minimumScaleFactor(0.6).lineLimit(1)
            HStack(spacing: 4) { Text("Hoy"); Money(v: m.dayEur, signed: true); Text("(\(Fmt.pct(m.dayPct)))") }.font(.headline).foregroundStyle(Color.onHero(m.dayEur))
            HStack(spacing: 4) { Text("Desde que empezaste"); Money(v: m.pl, signed: true, cents: false); Text("(\(Fmt.pct(m.plPct, 1)))") }.font(.subheadline).foregroundStyle(.white.opacity(0.85)).lineLimit(1).minimumScaleFactor(0.7)
        }.foregroundStyle(.white).padding(20).frame(maxWidth: .infinity, alignment: .leading).background(LinearGradient.hero, in: .rect(cornerRadius: 26))
    }
    private var empty: some View {
        Card("Empieza por aquí") {
            Text("¿Ya usas Finanzas en Android? Exporta allí la copia de seguridad (Ajustes) e impórtala aquí. Si no, añade tu primera acción o fondo.").font(.subheadline).foregroundStyle(Color.secondary)
            Button("Importar copia o conectar el análisis") { st.path.append(.settings) }.buttonStyle(.borderedProminent)
            Button("Buscar una acción o fondo") { st.path.append(.search) }.buttonStyle(.bordered)
        }
    }
    @ViewBuilder private func group(_ t: String, _ ps: [Position]) -> some View {
        if !ps.isEmpty { Card(t) { ForEach(ps.sorted { $0.value > $1.value }) { p in PositionRow(p: p); if p.id != ps.sorted(by: { $0.value > $1.value }).last?.id { Divider() } } } }
    }
}
struct PositionRow: View {
    @EnvironmentObject var st: Store; let p: Position
    var body: some View {
        NavigationLink(value: p.asset.isLookup ? Route.buy(p.id) : .asset(p.id)) {
            HStack {
                VStack(alignment: .leading, spacing: 2) {
                    Text(p.asset.name).font(.subheadline.weight(.semibold)).foregroundStyle(Color.primary).lineLimit(1)
                    if p.held { HStack(spacing: 4) { Money(v: p.pl, signed: true); Text("(\(Fmt.pct(p.plPct, 1)))") }.font(.caption).foregroundStyle(Color.change(p.pl)) }
                    else { Text(p.asset.isLookup ? p.asset.lookupLeft : p.asset.symbol).font(.caption).foregroundStyle(Color.secondary) }
                }
                Spacer()
                VStack(alignment: .trailing, spacing: 2) {
                    if p.held { Money(v: p.value).font(.subheadline.weight(.semibold)).foregroundStyle(Color.primary) } else { Text(Fmt.eur(p.quote?.priceEur)).font(.subheadline.weight(.semibold)).foregroundStyle(Color.primary) }
                    Text(Fmt.pct(p.dayPct)).font(.caption.bold()).foregroundStyle(Color.change(p.dayPct))
                }
            }
        }
    }
}
struct BriefRow: View {
    let b: Brief; @State private var open = false
    var body: some View {
        VStack(alignment: .leading, spacing: 8) {
            Button { withAnimation { open.toggle() } } label: {
                HStack(alignment: .top, spacing: 10) {
                    VStack(alignment: .leading, spacing: 3) { Text(b.title).font(.subheadline.weight(.medium)).multilineTextAlignment(.leading).foregroundStyle(Color.primary); HStack { Text(b.name).foregroundStyle(Color.secondary); Text(Fmt.pct(b.change)).bold().foregroundStyle(Color.change(b.change)) }.font(.caption) }
                    Spacer(); Image(systemName: open ? "chevron.up" : "chevron.down").font(.caption).foregroundStyle(Color.secondary)
                }
            }
            if open {
                Section2(t: "Por qué", s: b.why); Section2(t: "Qué puede pasar", s: b.consequences)
                if !b.drivers.isEmpty { Section2(t: "Lo que más mueve tu fondo", s: b.drivers.prefix(5).map { "\($0["name"].text) \(Fmt.pct($0["return_pct"].d, 1))" }.joined(separator: " · ")) }
                if !b.watch.isEmpty { Text("Qué vigilar").font(.subheadline.bold()); Bullets(items: b.watch) }
                ForEach(Array(b.keyNews.prefix(3).enumerated()), id: \.offset) { _, n in NewsRow(n: n) }
                NavigationLink("Ver ficha", value: Route.asset(b.assetId)).font(.subheadline.bold())
            }
        }
    }
}

// MARK: - Cartera
struct PortfolioView: View {
    @EnvironmentObject var st: Store
    @State var tab = 0
    @State var by = 0
    @State var months = 0
    @State var ev = Market.Evolution()
    @State var fix: Lot?
    var body: some View {
        Page {
            Picker("Vista", selection: $tab) { Text("Reparto").tag(0); Text("Evolución").tag(1); Text("Historial").tag(2) }.pickerStyle(.segmented)
            if st.positions.allSatisfy({ $0.lots.isEmpty }) { ContentUnavailableView("Aún no hay compras", systemImage: "chart.pie", description: Text("Añade una compra desde la ficha de cada valor.")) }
            else if tab == 0 { split } else if tab == 1 { evolution } else { history }
        }
        .sheet(item: $fix) { TradeSheet(lot: $0) }
        .task(id: "\(months)\(tab)\(st.positions.filter { $0.quote != nil }.count)") { if tab == 1 { ev = await Market.shared.evolution(st.positions, months: months == 0 ? nil : months) } }
        #if targetEnvironment(simulator)
        .onAppear { if Demo.on { tab = Demo.screen == "evolution" ? 1 : Demo.screen == "history" ? 2 : 0 } }
        #endif
    }
    @ViewBuilder private var split: some View {
        Card("En qué está tu dinero") {
            Picker("Por", selection: $by) { Text("Sectores").tag(0); Text("Países").tag(1); Text("Posiciones").tag(2) }.pickerStyle(.segmented)
            Donut(slices: by == 0 ? Insights.sectors(st.positions, st.backend) : by == 1 ? Insights.countries(st.positions, st.backend) : Insights.positions(st.positions))
        }
        let w = Insights.warnings(st.positions, st.backend)
        if !w.isEmpty { Card("Ojo con esto") { Bullets(items: w, icon: "exclamationmark.triangle.fill", c: .warn) } }
        Card("Empresas en las que más tienes") {
            Text("Suma tus acciones y lo que hay dentro de tus fondos.").font(.caption).foregroundStyle(Color.secondary)
            ForEach(Insights.exposure(st.positions, st.backend).prefix(6)) { e in
                HStack { VStack(alignment: .leading) { Text(e.name).font(.subheadline); if e.funds > 0 { Text(e.direct > 0 ? "acciones + fondo" : "dentro de tu fondo").font(.caption).foregroundStyle(Color.secondary) } }; Spacer(); Money(v: e.direct + e.funds, cents: false).font(.subheadline); Text("\(Fmt.num(e.pct, 1)) %").font(.subheadline.bold()).frame(width: 64, alignment: .trailing) }
            }
        }
    }
    @ViewBuilder private var evolution: some View {
        Card("Cómo ha ido") {
            Picker("Periodo", selection: $months) { Text("3 m").tag(3); Text("6 m").tag(6); Text("1 año").tag(12); Text("Todo").tag(0) }.pickerStyle(.segmented)
            if ev.value.count > 1 {
                let k = [("Tu cartera", ev.value, Color.teal), ("Lo que has puesto", ev.invested, Color.secondary), ("Si todo fuera S&P 500", ev.index, Color.coral)].filter { $0.1.count > 1 }
                Chart { ForEach(k, id: \.0) { n, pts, _ in ForEach(pts, id: \.t) { p in LineMark(x: .value("Fecha", Date(timeIntervalSince1970: p.t)), y: .value("Euros", p.v), series: .value("Serie", n)).foregroundStyle(by: .value("Serie", n)) } } }
                    .chartForegroundStyleScale(domain: k.map { $0.0 }, range: k.map { $0.2 }).chartYAxis(st.settings.hideAmounts ? .hidden : .automatic).frame(height: 240)
                if let v = ev.value.last?.v, let x = ev.index.last?.v { let d = v - x; Text("Vas \(st.settings.hideAmounts ? "••••" : Fmt.eur(abs(d), cents: false)) \(d >= 0 ? "mejor" : "peor") que si hubieras puesto cada compra en el S&P 500.").font(.subheadline).foregroundStyle(Color.secondary) }
            } else { ProgressView().frame(maxWidth: .infinity, minHeight: 200) }
        }
        Card("Lo que ha ganado cada una") {
            ForEach(Insights.results(st.positions)) { x in
                NavigationLink(value: Route.asset(x.id)) { HStack { VStack(alignment: .leading) { Text(x.p.asset.name).font(.subheadline).foregroundStyle(Color.primary); if x.sold > 0 { Text(x.p.held ? "vendida en parte" : "ya vendida").font(.caption).foregroundStyle(Color.secondary) } }; Spacer(); Money(v: x.total, signed: true).bold(); Text(Fmt.pct(x.pct, 1)).frame(width: 74, alignment: .trailing) }.font(.subheadline).foregroundStyle(Color.change(x.total)) }
            }
        }
    }
    @ViewBuilder private var history: some View {
        let ops = Insights.operations(st.positions)
        Card("Compras y ventas") {
            Text("Toca una para corregirla o borrarla.").font(.caption).foregroundStyle(Color.secondary)
            ForEach(ops) { o in
                Button { fix = o.lot } label: { HStack {
                    Image(systemName: o.lot.isBuy ? "arrow.down.circle.fill" : "arrow.up.circle.fill").foregroundStyle(o.lot.isBuy ? Color.teal : .coral)
                    VStack(alignment: .leading) { Text(o.p.asset.name).font(.subheadline.weight(.medium)); Text("\(o.lot.isBuy ? "Compra" : "Venta") · \(Fmt.date(o.lot.epochDay, "d MMM yyyy"))").font(.caption).foregroundStyle(Color.secondary) }
                    Spacer()
                    VStack(alignment: .trailing) { Money(v: o.amount).font(.subheadline); if let s = o.sale { HStack(spacing: 3) { Money(v: s.gain, signed: true); Text("(\(Fmt.pct(s.pct, 1)))") }.font(.caption).foregroundStyle(Color.change(s.gain)) } }
                }.foregroundStyle(Color.primary) }
            }
        }
    }
}

// MARK: - Semana y noticias
struct WeekView: View {
    @EnvironmentObject var st: Store
    var body: some View {
        Page {
            if let t = st.backend["week"]["texto"].s { Text(t).font(.subheadline).foregroundStyle(.white).padding(18).frame(maxWidth: .infinity, alignment: .leading).background(LinearGradient.hero, in: .rect(cornerRadius: 24)) }
            let e = Insights.week(st.backend, days: 14), days = Array(Set(e.compactMap { $0["date"].s })).sorted()
            if e.isEmpty { ContentUnavailableView("Sin citas", systemImage: "calendar", description: Text("Aparecerán cuando el servidor haga el próximo análisis.")) }
            ForEach(days, id: \.self) { d in
                Card(Finance.day(iso: d).map(dayName)) {
                    ForEach(Array(e.filter { $0["date"].s == d }.enumerated()), id: \.offset) { _, x in
                        HStack(alignment: .top, spacing: 12) {
                            Image(systemName: eventIcon(x["type"].text)).foregroundStyle(x["role"].s == Role.holding ? Color.coral : .teal).frame(width: 24)
                            VStack(alignment: .leading, spacing: 4) {
                                Text(x["title"].text).font(.subheadline.weight(.semibold)); Text([x["time"].s, x["estimate"].b ? "fecha por confirmar" : nil].compactMap { $0 }.joined(separator: " · ")).font(.caption).foregroundStyle(Color.secondary)
                                if let t = x["detail"].s { Text(t).font(.subheadline).foregroundStyle(Color.secondary) }
                                if x["role"].s == Role.holding { Pill(t: "En tu cartera", c: .coral) } else if x["role"].s == "fondo" { Pill(t: "En tu fondo") }
                            }
                        }
                    }
                }
            }
        }
    }
}
struct NewsView: View {
    @EnvironmentObject var st: Store
    @State private var all = false
    var body: some View {
        Page {
            let n = Insights.news(st.backend, maxDays: st.settings.newsMaxDays).sorted { ($0["score"].d ?? 0) > ($1["score"].d ?? 0) }
            if n.isEmpty { ContentUnavailableView("Sin noticias recientes", systemImage: "newspaper", description: Text(st.gh.pass.isEmpty ? "Conecta el análisis en Ajustes." : "Vuelve a mirar más tarde.")) }
            ForEach(Array(n.prefix(all ? 80 : 12).enumerated()), id: \.offset) { _, x in Card { NewsRow(n: x) } }
            if !all, n.count > 12 { Button("Ver \(n.count - 12) más") { all = true } }
        }
    }
}

// MARK: - Ficha
struct AssetView: View {
    @EnvironmentObject var st: Store
    let id: Int64
    @State private var r = Range.d1
    @State private var s = [Pt]()
    @State private var base: Double?
    @State private var trade: String?
    @State private var edit = false
    @State private var fix: Lot?
    @State private var confirm = false
    var body: some View {
        if let p = st.pos(id) { content(p) } else { ContentUnavailableView("Ya no está", systemImage: "questionmark.circle") }
    }
    private func content(_ p: Position) -> some View {
        let b = st.backend["assets"][p.asset.backendSymbol], an = b["analysis"], f = Insights.fund(p.asset, st.backend)
        return Page {
            VStack(alignment: .leading, spacing: 4) {
                Text(Fmt.eur(p.quote?.priceEur)).font(.system(size: 34, weight: .bold, design: .rounded))
                Text("\(p.asset.isFund ? "Último valor publicado" : "Hoy") \(Fmt.pct(p.dayPct))").font(.headline).foregroundStyle(Color.change(p.dayPct))
                if let e = p.quote?.extPct { Text("Fuera de horario \(Fmt.pct(e))").font(.caption).foregroundStyle(Color.secondary) }
                if let e = f["estimated_change_pct"].d { Text("Estimación de hoy \(Fmt.pct(e))").font(.caption).foregroundStyle(Color.secondary) }
            }.frame(maxWidth: .infinity, alignment: .leading)
            Card { if s.count > 1 { LineChart(pts: s, baseline: base, color: s.last!.v >= (base ?? s[0].v) ? .up : .down, money: false, marks: marks(p)).frame(height: 200) } else { ProgressView().frame(maxWidth: .infinity, minHeight: 180) }; RangePicker(r: $r) }
            if p.held {
                Card("Lo tuyo") {
                    HStack { stat("Vale", p.value); stat("Ganas", p.pl, true); VStack(alignment: .leading) { Text("Resultado").font(.caption).foregroundStyle(Color.secondary); Text(Fmt.pct(p.plPct, 1)).bold().foregroundStyle(Color.change(p.pl)) }.frame(maxWidth: .infinity, alignment: .leading) }
                    if !st.settings.hideAmounts { Text("\(TradeSheet.plain(p.qty, 4)) participaciones a \(Fmt.eur(p.fifo.avg)) de media").font(.caption).foregroundStyle(Color.secondary) }
                }
            }
            if !p.asset.isFund {
                let v = Finance.personal(b["signal"], gain: p.held ? p.plPct : nil, threshold: p.asset.thresholdPct ?? st.settings.defaultThresholdPct, held: p.held)
                let c: Color = v.tone == .good ? .up : v.tone == .bad ? .down : v.tone == .caution ? .warn : .teal
                Card { Pill(t: v.title, c: c); if let t = an["resumen_simple"].s { Text(t).font(.subheadline) }; NavigationLink("¿Me conviene comprar?", value: Route.buy(id)).font(.subheadline.bold()) }
            } else if f["brief"].exists { Card(f["brief"]["titular"].s) { Section2(t: "Por qué", s: f["brief"]["porque"].s); Section2(t: "Qué puede pasar", s: f["brief"]["consecuencias"].s) } }
            HStack { Button { trade = "BUY" } label: { Label("Compra", systemImage: "plus").frame(maxWidth: .infinity) }.buttonStyle(.borderedProminent); if p.held { Button { trade = "SELL" } label: { Label("Venta", systemImage: "minus").frame(maxWidth: .infinity) }.buttonStyle(.bordered) } }.controlSize(.large)
            if !p.asset.isFund, b.exists { Toggle("Análisis a fondo", isOn: $st.settings.analysisMode).font(.subheadline.bold()).padding(.horizontal, 6); if st.settings.analysisMode { deep(b, an) } }
            let news = Insights.news(st.backend, maxDays: st.settings.newsMaxDays).filter { p.asset.isFund ? $0["funds"].strings.contains(String(id)) : $0["tickers"].strings.contains(p.asset.backendSymbol) }.sorted { ($0["score"].d ?? 0) > ($1["score"].d ?? 0) }
            if !news.isEmpty { Card("Noticias") { ForEach(Array(news.prefix(5).enumerated()), id: \.offset) { i, n in if i > 0 { Divider() }; NewsRow(n: n) } } }
            if !p.lots.isEmpty {
                Card("Operaciones") {
                    ForEach(Finance.sorted(p.lots).reversed()) { l in Button { fix = l } label: { HStack { Text("\(l.isBuy ? "Compra" : "Venta") · \(Fmt.date(l.epochDay, "d MMM yyyy"))"); Spacer(); Money(v: l.quantity * l.priceEur); Image(systemName: "pencil").foregroundStyle(Color.secondary) }.font(.subheadline).foregroundStyle(Color.primary) } }
                    Text("Toca una para corregirla o borrarla.").font(.caption).foregroundStyle(Color.secondary)
                }
            }
        }
        .navigationTitle(p.asset.name).navigationBarTitleDisplayMode(.inline)
        .toolbar { Menu { Button("Editar") { edit = true }; Button("Borrar", role: .destructive) { confirm = true } } label: { Image(systemName: "ellipsis.circle") } }
        .confirmationDialog("¿Borrar \(p.asset.name) y todas sus operaciones?", isPresented: $confirm, titleVisibility: .visible) { Button("Borrar", role: .destructive) { st.delete(p.asset) } }
        .sheet(item: Binding(get: { trade.map { T(id: $0) } }, set: { trade = $0?.id })) { t in TradeSheet(assetId: id, type0: t.id) }
        .sheet(item: $fix) { TradeSheet(lot: $0) }
        .sheet(isPresented: $edit) { EditSheet(a: p.asset) }
        #if targetEnvironment(simulator)
        .onAppear { if Demo.on { r = .y1 } }
        #endif
        .task(id: "\(r.rawValue)\(p.quote != nil)") {
            if p.asset.isFund, r == .d1 || r == .d5 {
                if let nav = p.quote?.priceEur, let x = try? await Market.shared.eur(p.asset.proxySymbol ?? "SXR8.DE", r), let b0 = x.prevEur ?? x.pts.first?.v, b0 > 0 { s = x.pts.map { Pt(t: $0.t, v: nav * $0.v / b0) }; base = nav }
            } else if p.asset.isFund { s = (try? await Market.shared.nav(p.asset.symbol, range: r.q.range, interval: r == .y5 ? "1wk" : "1d").pts) ?? []; base = nil }
            else if let x = try? await Market.shared.eur(p.asset.symbol, r) { s = x.pts; base = r == .d1 ? x.prevEur : nil }
        }
    }
    private func marks(_ p: Position) -> [Mark2] {
        p.lots.compactMap { l in Finance.markerIndex(s, day: l.epochDay, price: l.priceEur).map { i in
            Mark2(id: l.id, pt: s[i], buy: l.isBuy, label: "\(l.isBuy ? "Compra" : "Venta")\(st.settings.hideAmounts ? "" : " " + TradeSheet.plain(l.quantity, 3)) a \(Fmt.eur(l.priceEur)) · \(Fmt.date(l.epochDay, "d MMM yy"))") } }
    }
    struct T: Identifiable { let id: String }
    private func stat(_ t: String, _ v: Double, _ signed: Bool = false) -> some View { VStack(alignment: .leading) { Text(t).font(.caption).foregroundStyle(Color.secondary); Money(v: v, signed: signed).bold().foregroundStyle(signed ? Color.change(v) : .primary).minimumScaleFactor(0.7).lineLimit(1) }.frame(maxWidth: .infinity, alignment: .leading) }
    @ViewBuilder private func deep(_ b: J, _ an: J) -> some View {
        Card("Qué está pasando") { Section2(t: "Situación", s: an["situacion"].s); Section2(t: "Consecuencias", s: an["consecuencias"].s)
            if !an["riesgos"].strings.isEmpty { Text("Riesgos").font(.subheadline.bold()); Bullets(items: an["riesgos"].strings, c: .down) }
            if !an["vigilar"].strings.isEmpty { Text("Qué vigilar").font(.subheadline.bold()); Bullets(items: an["vigilar"].strings) } }
        AnalystsCard(a: b["analysts"], text: an["opinion_analistas"].s)
        let f = b["fundamentals"], i = b["technical"]["indicators"]
        Card("Los números") {
            ForEach([("PER (precio / beneficio)", Fmt.num(f["pe"].d, 1)), ("PER esperado", Fmt.num(f["forward_pe"].d, 1)), ("Se queda de cada 100 € que vende", f["profit_margin"].d.map { Fmt.eur($0 * 100, cents: false) } ?? "—"), ("Crecen las ventas", Fmt.pct(f["revenue_growth"].d.map { $0 * 100 }, 1)), ("RSI (más de 70: muy subida)", Fmt.num(i["rsi"].d, 0)), ("Media de 50 días", Fmt.num(i["sma50"].d)), ("Media de 200 días", Fmt.num(i["sma200"].d))].filter { $0.1 != "—" }, id: \.0) { k, v in HStack { Text(k).foregroundStyle(Color.secondary); Spacer(); Text(v).bold() }.font(.subheadline) }
        }
        let lv = b["technical"]["levels"].a
        if !lv.isEmpty { Card("Soportes y resistencias") { Text("En la moneda original de la acción.").font(.caption).foregroundStyle(Color.secondary); ForEach(Array(lv.prefix(5).enumerated()), id: \.offset) { _, l in VStack(alignment: .leading, spacing: 3) { HStack { Text(l["kind"].text.capitalized).bold().foregroundStyle(l["kind"].s == "soporte" ? Color.up : .down); Text(Fmt.num(l["price"].d)); Spacer(); Text(Fmt.pct(l["distance_pct"].d, 1)).foregroundStyle(Color.secondary) }; Text(l["explanation"].text).foregroundStyle(Color.secondary) }.font(.subheadline) } } }
        let g = b["signal"]; Card("Por qué esta recomendación") { Bullets(items: g["reasons"].strings, icon: "checkmark.circle.fill", c: .up); Bullets(items: g["risks"].strings, icon: "exclamationmark.circle.fill", c: .warn) }
    }
}
struct AnalystsCard: View {
    let a: J; let text: String?
    var body: some View {
        if a.exists {
            Card("Qué dicen los analistas") {
                HStack { Pill(t: a["label"].text, c: a["score"].i >= 60 ? .up : a["score"].i < 40 ? .down : .warn); Text("Fiabilidad \(a["trust"].text) · \(a["n"].i) analistas").font(.caption).foregroundStyle(Color.secondary) }
                if let text { Text(text).font(.subheadline) }
                Bullets(items: a["pros"].strings, icon: "plus.circle.fill", c: .up); Bullets(items: a["cons"].strings, icon: "minus.circle.fill", c: .down)
                if let u = a["upside_pct"].d { Text("Precio que calculan: \(Fmt.pct(u, 0)) respecto al actual. \(a["note"].text)").font(.caption).foregroundStyle(Color.secondary) }
            }
        }
    }
}

struct Field: View {
    let t: String; @Binding var s: String
    var body: some View { HStack { Text(t); Spacer(); TextField("0", text: $s).keyboardType(.decimalPad).multilineTextAlignment(.trailing).frame(maxWidth: 140) } }
    /// Admite coma o punto decimal y puntos de millar.
    static func num(_ s: String) -> Double? { Finance.parseNum(s) }
}
/// Apuntar o corregir una compra o venta desde cualquier pantalla.
struct TradeSheet: View {
    @EnvironmentObject var st: Store; @Environment(\.dismiss) var close
    var assetId: Int64?; var type0 = "BUY"; var lot: Lot?
    @State var id: Int64 = 0
    @State var type = "BUY"
    @State var q = ""
    @State var price = ""
    @State var fee = ""
    @State var byTotal = false
    @State var touched = false
    @State var date = Date()
    @State var ready = false
    @State var confirm = false
    private var p: Position? { st.pos(id) }
    private var others: [Lot] { (p?.lots ?? []).filter { $0.id != lot?.id } }
    private var day: Int64 { Finance.day(date.timeIntervalSince1970) }
    private var available: Double { Finance.fifo(others.filter { $0.epochDay <= day }).qty }
    private var unit: Double? { guard let x = Field.num(price) else { return nil }; guard byTotal else { return x }; return Field.num(q).flatMap { $0 > 0 ? x / $0 : nil } }
    private var draft: Lot? {
        guard let p, let n = Field.num(q), n > 0, let u = unit, u > 0, let f = fee.isEmpty ? 0 : Field.num(fee), f >= 0 else { return nil }
        return Lot(id: lot?.id ?? 0, assetId: p.id, type: type, epochDay: day, quantity: n, priceEur: u, feesEur: f)
    }
    private var bad: Bool { draft.map { Finance.oversold(others + [$0]) } ?? false }
    static func plain(_ v: Double, _ dec: Int) -> String {
        var s = String(format: "%.\(dec)f", v); if s.contains(".") { while s.hasSuffix("0") { s.removeLast() }; if s.hasSuffix(".") { s.removeLast() } }
        return s.replacingOccurrences(of: ".", with: ",")
    }
    var body: some View {
        NavigationStack {
            Form {
                Section {
                    Picker("Tipo", selection: $type) { Text("Compra").tag("BUY"); Text("Venta").tag("SELL") }.pickerStyle(.segmented)
                    if assetId == nil, lot == nil {
                        Picker("Qué", selection: $id) { ForEach(st.positions.filter { !$0.asset.isLookup && (type == "BUY" || $0.held) }.sorted { $0.value > $1.value }) { Text($0.asset.name).tag($0.id) } }
                        if type == "BUY" { Button("Otra acción o fondo") { close(); st.path.append(.search) } }
                    }
                    DatePicker("Fecha", selection: $date, in: ...Date(), displayedComponents: .date)
                }
                Section {
                    Field(t: "Participaciones", s: $q)
                    if type == "SELL", available > 0 { HStack { Button("Todas (\(Self.plain(available, 3)))") { q = Self.plain(available, 8) }; Button("La mitad") { q = Self.plain(available / 2, 8) } }.buttonStyle(.bordered).controlSize(.small) }
                    Picker("Sé", selection: Binding(get: { byTotal }, set: { swap($0) })) { Text("Sé el precio").tag(false); Text("Sé el total").tag(true) }.pickerStyle(.segmented)
                    Field(t: byTotal ? "Total sin comisión (€)" : "Precio por participación (€)", s: Binding(get: { price }, set: { if $0 != price { price = $0; touched = true } }))
                    Field(t: "Comisión (€)", s: $fee)
                } footer: { if !touched, !price.isEmpty { Text("Precio aproximado de ese día. Cámbialo por el tuyo.") } }
                if bad { Text("Con esto habrías vendido más participaciones de las que tenías en esa fecha.").foregroundStyle(Color.down) }
                else if let d = draft {
                    let a = Finance.fifo(others + [d])
                    Section { if d.isBuy { row("Pagas en total", d.quantity * d.priceEur + d.feesEur); row("Tu precio medio quedaría en", a.avg) }
                        else { row("Recibes", d.quantity * d.priceEur - d.feesEur); row("Ganas con la venta", a.realized - Finance.fifo(others).realized) } }
                }
                if let lot {
                    Section { Button("Borrar operación", role: .destructive) { confirm = true }.disabled(Finance.oversold(others))
                        .confirmationDialog("¿Borrar esta operación?", isPresented: $confirm, titleVisibility: .visible) { Button("Borrar", role: .destructive) { st.delete(lot); close() } }
                    } footer: { if Finance.oversold(others) { Text("Para borrar esta compra, borra o corrige antes la venta posterior.") } }
                }
            }
            .navigationTitle(lot != nil ? "Corregir operación" : p.map { assetId == nil ? "Apuntar operación" : $0.asset.name } ?? "Apuntar operación").navigationBarTitleDisplayMode(.inline)
            .toolbar { ToolbarItem(placement: .cancellationAction) { Button("Cancelar") { close() } }
                ToolbarItem(placement: .confirmationAction) { Button("Guardar") { if let d = draft { st.save(d); close() } }.disabled(draft == nil || bad) } }
            .onAppear(perform: start)
            .onChange(of: type) { _, _ in if assetId == nil, lot == nil, type == "SELL", p?.held != true { id = Summary(st.positions).held.max { $0.value < $1.value }?.id ?? id } }
            .task(id: "\(id)-\(day)-\(byTotal)-\(ready)-\(p?.quote != nil)") { await suggest() }
        }
    }
    private func row(_ t: String, _ v: Double) -> some View { HStack { Text(t); Spacer(); Text(Fmt.eur(v)).bold() } }
    private func start() {
        guard !ready else { return }
        if let l = lot {
            (id, type, q, price, fee, touched) = (l.assetId, l.type, Self.plain(l.quantity, 8), Self.plain(l.priceEur, 6), Self.plain(l.feesEur, 2), true); date = Finance.date(l.epochDay)
        } else { type = type0; id = assetId ?? st.positions.filter { !$0.asset.isLookup }.max { $0.value < $1.value }?.id ?? 0 }
        ready = true
    }
    private func swap(_ total: Bool) {
        guard total != byTotal else { return }
        let u = unit, n = Field.num(q)
        if total { price = u.flatMap { u in n.map { Self.plain(u * $0, 2) } } ?? "" } else { price = u.map { Self.plain($0, 6) } ?? "" }
        byTotal = total; touched = !price.isEmpty || total
    }
    /// Mientras no lo escribas tú, propone el precio de ese día y tu última comisión.
    private func suggest() async {
        guard ready, lot == nil, let p else { return }
        if fee.isEmpty { fee = p.lots.last.map { Self.plain($0.feesEur, 2) } ?? (p.asset.isFund ? "0" : "1") }
        guard !touched, !byTotal else { return }
        price = ""
        let v = day == Finance.today() ? p.quote?.priceEur : await Market.shared.price(p.asset, on: day)
        if !Task.isCancelled, !touched, let v { price = Self.plain(v, 4) }
    }
}
struct AddTradeButton: View {
    @EnvironmentObject var st: Store; var assetId: Int64?; @State private var show = false
    var body: some View {
        Button { show = true } label: { Label("Compra o venta", systemImage: "plus").font(.subheadline.bold()).padding(.horizontal, 18).padding(.vertical, 13).foregroundStyle(.white).background(Color(hex: 0x0B6B63), in: .capsule).shadow(radius: 5, y: 2) }
            .padding(16).sheet(isPresented: $show) { TradeSheet(assetId: assetId) }
    }
}
struct EditSheet: View {
    @EnvironmentObject var st: Store; @Environment(\.dismiss) var close
    @State var a: Asset
    @State private var thr = ""
    @State private var ana = ""
    var body: some View {
        NavigationStack {
            Form {
                TextField("Nombre", text: $a.name)
                Toggle("Es un fondo", isOn: Binding(get: { a.isFund }, set: { a.kind = $0 ? Kind.fund : Kind.stock; if $0, a.proxyIndex == nil { a.proxyIndex = "SP500" } }))
                Picker("Lista", selection: $a.role) { Text("Cartera").tag(Role.holding); Text("Favorita").tag(Role.favorite); if a.isLookup { Text("Consulta (temporal)").tag(Role.lookup) } }
                Toggle("Importante", isOn: $a.important)
                if !a.isFund { Field(t: "Beneficio mínimo para vender (%)", s: $thr); HStack { Text("Símbolo de análisis"); TextField(a.symbol, text: $ana).multilineTextAlignment(.trailing).textInputAutocapitalization(.characters).autocorrectionDisabled() } }
            }.navigationTitle("Editar").navigationBarTitleDisplayMode(.inline)
            .toolbar { ToolbarItem(placement: .cancellationAction) { Button("Cancelar") { close() } }; ToolbarItem(placement: .confirmationAction) { Button("Guardar") { a.thresholdPct = Field.num(thr); a.analysisSymbol = ana.isEmpty ? nil : ana; _ = st.save(a); close() }.disabled(a.name.isEmpty) } }
            .onAppear { thr = a.thresholdPct.map { Fmt.num($0, 1) } ?? ""; ana = a.analysisSymbol ?? "" }
        }
    }
}

// MARK: - Antes de comprar
struct BuyView: View {
    @EnvironmentObject var st: Store; let id: Int64
    @State private var amount = "500"
    var body: some View {
        if let p = st.pos(id) {
            let b = st.backend["assets"][p.asset.backendSymbol], sc = b["scorecard"].a
            Page {
                HStack { VStack(alignment: .leading) { Text(Fmt.eur(p.quote?.priceEur)).font(.title.bold()); Text("Hoy \(Fmt.pct(p.dayPct))").foregroundStyle(Color.change(p.dayPct)) }; Spacer(); if p.asset.isLookup { Pill(t: p.asset.lookupLeft, c: .warn) } }
                if let v = Insights.verdict(sc) {
                    let c: Color = v.title.hasPrefix("Tiene") ? .up : v.title.hasPrefix("Mejor") ? .down : .warn
                    Card { HStack { Text(v.title).font(.title2.bold()).foregroundStyle(c); Spacer(); Text("\(v.avg)/100").font(.headline).foregroundStyle(Color.secondary) }; if let t = b["analysis"]["resumen_simple"].s { Text(t).font(.subheadline) }
                        Radar(scores: sc).frame(height: 230)
                        ForEach(Array(sc.enumerated()), id: \.offset) { _, s in let n = s["score"].i; VStack(alignment: .leading, spacing: 4) { HStack { Text(s["name"].text).bold(); Spacer(); Text("\(n)").bold() }.font(.subheadline); ProgressView(value: Double(n), total: 100).tint(n >= 60 ? Color.up : n < 35 ? .down : .warn); Text(s["text"].text).font(.caption).foregroundStyle(Color.secondary) } }
                    }
                } else { Card("Analizando") { Text(st.gh.canWrite ? "El servidor tarda unos minutos. Te avisaré cuando esté." : "Para el análisis hace falta conectar el servidor en Ajustes. El precio sí funciona.").font(.subheadline).foregroundStyle(Color.secondary) } }
                Card("¿Y si compro?") {
                    Field(t: "Importe (€)", s: $amount)
                    if let x = Field.num(amount), x > 0, let i = Insights.impact(p, st.positions, st.backend, amount: x) {
                        row("Compras", "\(Fmt.num(i.units, 3)) participaciones"); row("Peso en tu cartera", "\(Fmt.num(i.before, 1)) → \(Fmt.num(i.after, 1)) %")
                        if let s = i.sector { row(s, "\(Fmt.num(i.secBefore, 1)) → \(Fmt.num(i.secAfter, 1)) %") }
                        if let a = i.avgBefore { row("Tu precio medio", "\(Fmt.eur(a)) → \(Fmt.eur(i.avgAfter))") }
                    }
                }
                AnalystsCard(a: b["analysts"], text: b["analysis"]["opinion_analistas"].s)
                if p.asset.isLookup { HStack { Button("Guardar en favoritas") { var a = p.asset; a.role = Role.favorite; _ = st.save(a) }.buttonStyle(.borderedProminent); Button("Quitar", role: .destructive) { st.delete(p.asset) }.buttonStyle(.bordered) } }
                NavigationLink("Ver ficha completa", value: Route.asset(id)).font(.subheadline.bold())
                Text("Orientativo: lo calcula un programa con datos públicos y puede equivocarse.").font(.caption).foregroundStyle(Color.secondary)
            }.navigationTitle(p.asset.name).navigationBarTitleDisplayMode(.inline)
        }
    }
    private func row(_ k: String, _ v: String) -> some View { HStack { Text(k).foregroundStyle(Color.secondary); Spacer(); Text(v).bold() }.font(.subheadline) }
}

// MARK: - Buscar
struct SearchView: View {
    @EnvironmentObject var st: Store
    @State private var q = ""
    @State private var res: [Found] = []
    @State private var msg: String?
    @State private var busy = false
    var body: some View {
        List {
            if q.isEmpty { Section { Text("Escribe el nombre, el símbolo o el ISIN. «Analizar» la mira a fondo y se quita sola a los 2 días.").foregroundStyle(Color.secondary) } }
            if let msg { Text(msg).foregroundStyle(Color.secondary) }
            ForEach(res) { f in
                VStack(alignment: .leading, spacing: 8) {
                    Text(f.name).font(.subheadline.weight(.semibold)); Text([f.symbol, f.exchange].compactMap { $0 }.joined(separator: " · ")).font(.caption).foregroundStyle(Color.secondary)
                    HStack {
                        if f.type != "MUTUALFUND" { Button("Analizar") { busy = true; Task { let id = await st.lookup(f); busy = false; st.path.append(.buy(id)) } }.buttonStyle(.borderedProminent) }
                        Button("Cartera") { go(f, Role.holding) }.buttonStyle(.bordered); if f.type != "MUTUALFUND" { Button("Favorita") { go(f, Role.favorite) }.buttonStyle(.bordered) }
                    }.controlSize(.small).disabled(busy)
                }.padding(.vertical, 4)
            }
        }
        .searchable(text: $q, placement: .navigationBarDrawer(displayMode: .always), prompt: "NVIDIA, SAN.MC, ISIN…").autocorrectionDisabled().navigationTitle("Buscar").navigationBarTitleDisplayMode(.inline)
        .task(id: q) {
            guard q.count > 1 else { res = []; msg = nil; return }
            try? await Task.sleep(for: .milliseconds(350)); guard !Task.isCancelled else { return }
            do { let x = try await Market.shared.search(q); if !Task.isCancelled { res = x; msg = x.isEmpty ? "No encuentro nada con ese nombre" : nil } } catch { if !Task.isCancelled { msg = "No hay conexión con el buscador" } }
        }
    }
    private func go(_ f: Found, _ role: String) {
        var a = st.data.assets.first { $0.symbol == f.symbol } ?? Asset(symbol: f.symbol, name: f.name)
        a.role = role; a.exchange = f.exchange; if f.type == "MUTUALFUND" { a.kind = Kind.fund; a.proxyIndex = a.proxyIndex ?? "SP500" }
        st.path.append(.asset(st.save(a)))
    }
}

// MARK: - Ajustes
struct SettingsView: View {
    @EnvironmentObject var st: Store
    @State private var token = Keychain.get("token")
    @State private var pass = Keychain.get("frase")
    @State private var status: String?
    @State private var pick = false
    @State private var pending: Data?
    @State private var thr = ""
    @State private var sharp = ""
    var body: some View {
        Form {
            Section { Toggle("Pedir Face ID o código al entrar", isOn: Binding(get: { st.settings.lock }, set: { st.setLock($0) })) } header: { Text("Acceso") } footer: { Text("Opcional. Solo protege la entrada a la app: los widgets siguen a la vista y actualizándose.") }
            Section {
                Button("Importar copia (sirve la de Android)") { pick = true }
                if let u = st.export() { ShareLink("Exportar copia", item: u) }
            } header: { Text("Copia de seguridad") } footer: { Text("Importar sustituye lo que haya en este iPhone. La copia no incluye el token ni la frase.") }
            Section {
                SecureField("Token de GitHub", text: $token); SecureField("Frase de cifrado (FINANZAS_KEY)", text: $pass)
                TextField("Usuario", text: $st.settings.ghOwner); TextField("Repositorio", text: $st.settings.ghRepo)
                Button("Guardar y probar") { Keychain.set("token", token.trimmingCharacters(in: .whitespacesAndNewlines)); Keychain.set("frase", pass.trimmingCharacters(in: .whitespacesAndNewlines)); status = "Probando…"
                    Task { do { st.backend = try await st.gh.fetch(); status = "✅ Conectado. Análisis \(Fmt.ago(st.backend["generated_at"].s))" } catch { status = "❌ \(error.localizedDescription)" } } }
                if st.gh.canWrite { Button("Analizar ahora") { Task { do { try await st.gh.upload(st.data.assets); try await st.gh.run(); status = "✅ Lanzado: tarda unos 6 minutos" } catch { status = "❌ \(error.localizedDescription)" } } } }
                if let status { Text(status).font(.subheadline) }
            } header: { Text("Análisis y noticias") } footer: { Text("Los mismos datos que en Android. Se guardan en el llavero de este iPhone.") }.textInputAutocapitalization(.never).autocorrectionDisabled()
            Section("Tus reglas") { Field(t: "Vender solo si gano más de (%)", s: $thr); Field(t: "Avisar si se mueve más de (%)", s: $sharp); Stepper("Noticias de los últimos \(st.settings.newsMaxDays) días", value: $st.settings.newsMaxDays, in: 1...7) }
            Section { Toggle("Movimientos bruscos", isOn: $st.settings.notifyMoves); Toggle("Noticias importantes", isOn: $st.settings.notifyNews); Toggle("Resultados y resumen", isOn: $st.settings.notifyEvents); Button("Permitir avisos") { Notifier.ask() } } header: { Text("Avisos") } footer: { Text("iOS decide cuándo deja trabajar a la app en segundo plano, así que pueden llegar con retraso.") }
        }
        .navigationTitle("Ajustes").navigationBarTitleDisplayMode(.inline)
        .onAppear { thr = Fmt.num(st.settings.defaultThresholdPct, 1); sharp = Fmt.num(st.settings.sharpMovePct, 1) }
        .onChange(of: thr) { _, v in if let x = Field.num(v), x >= 0 { st.settings.defaultThresholdPct = x } }.onChange(of: sharp) { _, v in if let x = Field.num(v), x > 0 { st.settings.sharpMovePct = x } }
        .fileImporter(isPresented: $pick, allowedContentTypes: [.json, .plainText, .data]) { r in
            guard case .success(let u) = r else { return }; let ok = u.startAccessingSecurityScopedResource(); defer { if ok { u.stopAccessingSecurityScopedResource() } }
            guard let d = try? Data(contentsOf: u) else { st.error = "No puedo leer ese archivo"; return }
            if st.data.assets.isEmpty { load(d) } else { pending = d }
        }
        .confirmationDialog("¿Sustituir la cartera de este iPhone por la copia?", isPresented: Binding(get: { pending != nil }, set: { if !$0 { pending = nil } }), titleVisibility: .visible) { Button("Sustituir", role: .destructive) { if let d = pending { load(d) } } }
    }
    private func load(_ d: Data) { do { try st.restore(d); status = "✅ Copia importada: \(st.data.assets.count) valores" } catch { st.error = error.localizedDescription } }
}
