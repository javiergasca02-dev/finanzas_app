import SwiftUI
import UserNotifications

enum Route: Hashable { case asset(Int64), buy(Int64), search, settings }

final class Delegate: NSObject, UIApplicationDelegate, UNUserNotificationCenterDelegate {
    static var open: ((URL) -> Void)?
    static var pending: URL?
    func application(_ a: UIApplication, didFinishLaunchingWithOptions o: [UIApplication.LaunchOptionsKey: Any]? = nil) -> Bool { UNUserNotificationCenter.current().delegate = self; return true }
    func userNotificationCenter(_ c: UNUserNotificationCenter, willPresent n: UNNotification) async -> UNNotificationPresentationOptions { [.banner, .list] }
    @MainActor func userNotificationCenter(_ c: UNUserNotificationCenter, didReceive r: UNNotificationResponse) async {
        guard let u = (r.notification.request.content.userInfo["url"] as? String).flatMap(URL.init(string:)) else { return }
        if let o = Self.open { o(u) } else { Self.pending = u }
    }
}

@main struct FinanzasApp: App {
    @UIApplicationDelegateAdaptor(Delegate.self) var delegate
    @StateObject private var store = Store()
    @Environment(\.scenePhase) private var phase
    var body: some Scene {
        WindowGroup {
            RootView().environmentObject(store).tint(.teal).environment(\.locale, Fmt.es)
                .onOpenURL { store.open($0) }
                .onAppear { Delegate.open = { store.open($0) }; if let u = Delegate.pending { store.open(u); Delegate.pending = nil } }
        }
        .onChange(of: phase) { _, p in
            if p == .background { store.left() }
            if p == .active { store.back(); Task { await store.refresh() } }
        }
        .backgroundTask(.appRefresh(Notifier.task)) { await store.background() }
    }
}

struct RootView: View {
    @EnvironmentObject var st: Store
    var body: some View {
        if st.locked {
            VStack(spacing: 18) {
                Image(systemName: "lock.fill").font(.largeTitle)
                Text("Finanzas").font(.title.bold())
                Button("Entrar") { st.unlock() }.buttonStyle(.borderedProminent).tint(.white).foregroundStyle(Color.petrol)
            }.foregroundStyle(.white).frame(maxWidth: .infinity, maxHeight: .infinity).background(LinearGradient.hero.ignoresSafeArea()).onAppear { st.unlock() }
        } else if !st.settings.disclaimerAccepted && !st.isDemo { Welcome() } else { main }
    }
    @State private var tradeDemo = false
    private var main: some View {
        NavigationStack(path: $st.path) {
            TabView(selection: $st.tab) {
                HomeView().overlay(alignment: .bottomTrailing) { if !st.data.assets.isEmpty { AddTradeButton() } }.tabItem { Label("Inicio", systemImage: "house") }.tag(0)
                PortfolioView().overlay(alignment: .bottomTrailing) { if !st.data.assets.isEmpty { AddTradeButton() } }.tabItem { Label("Cartera", systemImage: "chart.pie") }.tag(1)
                WeekView().tabItem { Label("Semana", systemImage: "calendar") }.tag(2)
                NewsView().tabItem { Label("Noticias", systemImage: "newspaper") }.tag(3)
            }
            .navigationTitle(["Finanzas", "Mi cartera", "Próxima semana", "Noticias"][st.tab]).navigationBarTitleDisplayMode(.inline)
            .toolbar {
                ToolbarItem(placement: .topBarLeading) { Button { st.path.append(.settings) } label: { Image(systemName: "gearshape") }.accessibilityLabel("Ajustes") }
                ToolbarItemGroup(placement: .topBarTrailing) {
                    Button { st.settings.hideAmounts.toggle() } label: { Image(systemName: st.settings.hideAmounts ? "eye.slash" : "eye") }.accessibilityLabel("Ocultar cantidades")
                    Button { st.path.append(.search) } label: { Image(systemName: "magnifyingglass") }.accessibilityLabel("Buscar")
                }
            }
            .navigationDestination(for: Route.self) { r in
                switch r {
                case .asset(let id): AssetView(id: id)
                case .buy(let id): BuyView(id: id)
                case .search: SearchView()
                case .settings: SettingsView()
                }
            }
        }
        .alert("Aviso", isPresented: Binding(get: { st.error != nil }, set: { if !$0 { st.error = nil } })) { Button("Vale") {} } message: { Text(st.error ?? "") }
        #if targetEnvironment(simulator)
        .onAppear {
            guard Demo.on else { return }
            switch Demo.screen {
            case "portfolio", "evolution", "history": st.tab = 1
            case "week": st.tab = 2
            case "news": st.tab = 3
            case "asset": st.path = [.asset(2)]
            case "fund": st.path = [.asset(1)]
            case "buy": st.path = [.buy(7)]
            case "trade": tradeDemo = true
            case "search": st.path = [.search]
            case "settings": st.path = [.settings]
            default: break
            }
        }
        .sheet(isPresented: $tradeDemo) { TradeSheet(assetId: 2, type0: "SELL") }
        .overlay { if Demo.on, Demo.screen == "widgets" { DemoWidgets() } }
        #endif
    }
}

struct Welcome: View {
    @EnvironmentObject var st: Store
    var body: some View {
        VStack(alignment: .leading, spacing: 18) {
            Spacer()
            Text("Finanzas").font(.largeTitle.bold())
            Text("Tu cartera, explicada sin tecnicismos.").font(.title3)
            Text("Tus cantidades y precios de compra se quedan en este iPhone. Los análisis los hace una IA con datos públicos: pueden equivocarse y no son asesoramiento financiero.").foregroundStyle(.white.opacity(0.85))
            Spacer()
            Button { st.settings.disclaimerAccepted = true; Notifier.ask() } label: { Text("Entendido").bold().frame(maxWidth: .infinity).padding(8) }.buttonStyle(.borderedProminent).tint(.white).foregroundStyle(Color.petrol)
        }.padding(28).foregroundStyle(.white).background(LinearGradient.hero.ignoresSafeArea())
    }
}

#if targetEnvironment(simulator)
struct DemoWidgets: View {
    @EnvironmentObject var st: Store
    @State private var s = Snapshot()
    var body: some View {
        VStack(spacing: 16) {
            HStack { PortfolioWidgetView(s: s).padding(14).frame(width: 164, height: 164).background(LinearGradient.hero).clipShape(.rect(cornerRadius: 24)); Spacer() }
            PortfolioWidgetView(s: s, wide: true).padding(14).frame(height: 164).background(LinearGradient.hero).clipShape(.rect(cornerRadius: 24))
            WeekWidgetView(s: s).padding(14).frame(height: 164).background(Color(.systemBackground)).clipShape(.rect(cornerRadius: 24))
            NewsWidgetView(s: s).padding(14).frame(height: 164).background(Color(.systemBackground)).clipShape(.rect(cornerRadius: 24))
        }.padding().frame(maxWidth: .infinity, maxHeight: .infinity).background(Color(.systemGray4))
        .task { s = Snapshot.make(await Market.shared.positions(st.data), st.backend, sharp: 3, series: await Market.shared.series(await Market.shared.positions(st.data), .d1)) }
    }
}
#endif
