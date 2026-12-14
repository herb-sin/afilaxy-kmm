import SwiftUI
import shared

// MARK: - App Routes
enum AppRoute: Hashable {
    case home, emergency, history, profile, map, portal
    case notifications, settings, about, terms, privacy, help
    case autocuidado
    case checkIn(String)          // "MORNING" ou "EVENING"
    case emergencyResponse(String)
    case chat(String)
    case actTest
    case actHistory
    case inhalerGuide
}

// MARK: - Tab Selection
enum Tab: String, CaseIterable {
    case home = "home"
    case map = "map"
    case profile = "profile"
    case portal = "portal"
    
    var title: String {
        switch self {
        case .home: return "Home"
        case .map: return "UPAs"
        case .profile: return "Perfil"
        case .portal: return "Apoio"
        }
    }
    
    var systemImage: String {
        switch self {
        case .home: return "house.fill"
        case .map: return "staroflife.fill"
        case .profile: return "person.fill"
        case .portal: return "stethoscope"
        }
    }
}

struct ContentView: View {
    @EnvironmentObject var container: AppContainer
    @State private var isLoggedIn = false
    @State private var selectedTab: Tab = .home
    @AppStorage("consent_shown") private var consentShown = false
    
    // Navigation paths for each tab
    @State private var homeNavigationPath = NavigationPath()
    @State private var mapNavigationPath = NavigationPath()
    @State private var profileNavigationPath = NavigationPath()
    @State private var portalNavigationPath = NavigationPath()
    // Check-in concluído hoje — compartilhado com HomeView para ocultar o banner
    @AppStorage("checkin_morning_done_date") private var morningDoneDate = ""
    @AppStorage("checkin_evening_done_date") private var eveningDoneDate = ""
    /// Check-in na tela agora (é sempre o topo da pilha: a tela não navega para outra).
    @State private var visibleCheckIn: CheckInType? = nil
    @Environment(\.scenePhase) private var scenePhase

    @State private var showSessionInvalidatedAlert = false

    /// Tour de boas-vindas da Home. Fica aqui para o véu cobrir também a barra de abas e o topo.
    @StateObject private var coachState = HomeCoachMarkState(targets: [
        CoachMarkTarget(
            id: "emergency",
            title: "Em crise de Asma, clique em 'Solicitar Ajuda'",
            description: "Avisamos pessoas próximas que podem ajudar. Em risco de vida, ligue também para o SAMU (192)."
        ),
        CoachMarkTarget(
            id: "checkin",
            title: "Registre como você está",
            description: "Dois check-ins por dia, de manhã e à noite, alimentam o motor de risco do Afilaxy para te ajudar a prever crises."
        ),
        CoachMarkTarget(
            id: "helper",
            title: "Quer ajudar?",
            description: "Ative o 'Modo Ajudante' para receber alerta de pessoas com crise de Asma perto de você. Você escolhe quando ativar e desativar."
        ),
    ])

    // Emergency handling
    @State private var emergencyRouteActive = false
    @State private var chatNavigatedId: String? = nil
    @State private var wasActiveEmergency = false
    @State private var resolvedChatId: String? = nil
    /// IDs de emergências já encerradas nesta sessão — bloqueia FCM tardio
    /// de reabrir o chat após o usuário ter resolvido e voltado à home.
    @State private var resolvedEmergencyIds = Set<String>()
    
    // MARK: - Adaptive Tab View Style
    private var adaptiveTabViewStyle: DefaultTabViewStyle {
        return DefaultTabViewStyle()
    }

    var body: some View {
        if isLoggedIn {
            if !consentShown {
                ConsentView(onConsentGiven: { consentShown = true })
            } else {
            TabView(selection: $selectedTab) {
                // MARK: - Home Tab
                NavigationStack(path: $homeNavigationPath) {
                    HomeView(navigationPath: $homeNavigationPath, coachState: coachState)
                        .navigationDestination(for: AppRoute.self) { route in
                            destinationView(for: route)
                        }
                }
                .tabItem {
                    Label(Tab.home.title, systemImage: Tab.home.systemImage)
                }
                .tag(Tab.home)
                
                // MARK: - Profile Tab
                NavigationStack(path: $profileNavigationPath) {
                    ProfileView()
                        .navigationDestination(for: AppRoute.self) { route in
                            destinationView(for: route)
                        }
                }
                .tabItem {
                    Label(Tab.profile.title, systemImage: Tab.profile.systemImage)
                }
                .tag(Tab.profile)

                // MARK: - Map Tab
                NavigationStack(path: $mapNavigationPath) {
                    MapView()
                        .navigationDestination(for: AppRoute.self) { route in
                            destinationView(for: route)
                        }
                }
                .tabItem {
                    Label(Tab.map.title, systemImage: Tab.map.systemImage)
                }
                .tag(Tab.map)

                // MARK: - Portal Tab
                NavigationStack(path: $portalNavigationPath) {
                    PortalView()
                        .navigationDestination(for: AppRoute.self) { route in
                            destinationView(for: route)
                        }
                }
                .tabItem {
                    Label(Tab.portal.title, systemImage: Tab.portal.systemImage)
                }
                .tag(Tab.portal)
            }
            .tint(.blue)
            // iOS 18+ adaptive sidebar for iPad
            .tabViewStyle(adaptiveTabViewStyle)
            // Só com a Home à vista: nunca por cima de um pedido de ajuda ou de outra tela.
            .overlay {
                if selectedTab == .home && homeNavigationPath.isEmpty {
                    HomeCoachMarkOverlay(state: coachState)
                }
            }
            .onAppear {
                setupLocationPermissions()
            }
            .onReceive(container.emergency.objectWillChange) { _ in
                handleEmergencyStateChange(container.emergency.state)
            }
            .onReceive(container.$resolvedEmergencyId.compactMap { $0 }) { _ in
                handleEmergencyResolved()
            }
            .onReceive(NotificationCenter.default.publisher(for: .init("AfilaxyOpenEmergency"))) { notification in
                handleEmergencyNotification(notification)
            }
            .onReceive(NotificationCenter.default.publisher(for: .init("AfilaxyOpenChat"))) { notification in
                guard let emergencyId = notification.userInfo?["emergencyId"] as? String else { return }
                handlePendingChat(emergencyId)
            }
            .onReceive(container.$pendingChatId.compactMap { $0 }) { emergencyId in
                handlePendingChat(emergencyId)
            }
            .onReceive(container.$pendingIncomingEmergencies) { emergencies in
                guard let first = emergencies.first else { return }

                // Guard de self-match: descarta se o ID é da própria emergência do usuário.
                // Isso pode chegar aqui por timing — o FCM da Cloud Function chega antes
                // de emergency.state?.emergencyId ser atualizado pelo KMM StateFlow,
                // pelo que o guard no AppContainer.observeChildren não bloqueou a tempo.
                let ownEmergencyId = container.emergency.state?.emergencyId as? String
                let isRequester = container.emergency.state?.isRequester == true
                if first.id == ownEmergencyId || isRequester {
                    FileLogger.shared.write(level: "WARN", tag: "ContentView",
                        message: "pendingIncomingEmergencies: self-match descartado emergencyId=\(first.id)")
                    container.dismissIncomingEmergency(id: first.id)
                    return
                }

                if emergencyRouteActive {
                    // Já navegamos para EmergencyResponseView (via notificação ou Firestore listener).
                    // Descarta o pending sem navegar novamente — evita que pendingEmergencies
                    // fique preso em 1 para sempre após o aceite.
                    container.dismissIncomingEmergency(id: first.id)
                } else {
                    // Navega diretamente para EmergencyResponseView sem dialog intermediário.
                    handleEmergencyNotification(
                        Notification(name: .init("AfilaxyOpenEmergency"),
                                     object: nil,
                                     userInfo: ["emergencyId": first.id])
                    )
                }
            }
            .onReceive(container.auth.$state) { authState in
                // Detecta logout — performLogout() sinaliza via Firebase → Kotlin → StateFlow → polling
                if authState?.isAuthenticated == false {
                    if authState?.isSessionInvalidated == true {
                        // Outro dispositivo fez login — mostrar alerta antes de ir para o login
                        showSessionInvalidatedAlert = true
                    } else {
                        isLoggedIn = false
                    }
                    resolvedEmergencyIds = []
                    CheckInNotificationScheduler.shared.cancelAll()
                }
            }
            .alert("Sessão encerrada", isPresented: $showSessionInvalidatedAlert) {
                Button("OK") {
                    showSessionInvalidatedAlert = false
                    container.auth.vm?.clearSessionInvalidated()
                    isLoggedIn = false
                }
            } message: {
                Text("Sua conta foi acessada em outro dispositivo. Por segurança, você foi desconectado.")
            }
            .onReceive(NotificationCenter.default.publisher(for: .init("AfilaxyOpenCheckIn"))) { notification in
                let typeStr = notification.userInfo?["checkInType"] as? String ?? "MORNING"
                let type: CheckInType = typeStr == "MORNING" ? .morning : .evening
                selectedTab = .home
                if visibleCheckIn == type { return }
                // Uma tela de check-in por vez: sem isso, o noturno podia abrir por cima de uma
                // matinal esquecida aberta desde a manhã, que reaparecia depois de confirmado.
                if visibleCheckIn != nil, !homeNavigationPath.isEmpty {
                    homeNavigationPath.removeLast()
                }
                // Notificação antiga tocada fora do horário (ex.: a matinal à noite): fica na
                // Home, cujo cartão mostra o check-in da hora.
                guard Self.isCheckInWindow(type) else { return }
                homeNavigationPath.append(AppRoute.checkIn(typeStr))
            }
            .onChange(of: scenePhase) { phase in
                guard phase == .active else { return }
                CheckInNotificationScheduler.shared.removeExpiredDelivered()
                // Tela de check-in deixada aberta fora do horário (a matinal das 7:30 vista às 22h):
                // fecha ao voltar ao app, para não gravar a manhã com respostas da noite.
                guard let type = visibleCheckIn, !Self.isCheckInWindow(type),
                      !homeNavigationPath.isEmpty else { return }
                homeNavigationPath.removeLast()
            }
            .onReceive(NotificationCenter.default.publisher(for: .init("AfilaxyEmergencyResolved"))) { notification in
                // ChatView disparou 'Resolver' — limpa toda a pilha de navegação de volta à home
                homeNavigationPath.removeLast(homeNavigationPath.count)
                // Guarda o ID resolvido ANTES de zerar chatNavigatedId, para que FCM tardios
                // de type=chat não reabram o chat encerrado.
                if let resolvedId = notification.userInfo?["emergencyId"] as? String {
                    resolvedEmergencyIds.insert(resolvedId)
                } else if let id = chatNavigatedId {
                    // Fallback: usa chatNavigatedId se o userInfo não trouxer o ID
                    resolvedEmergencyIds.insert(id)
                }
                chatNavigatedId = nil
                emergencyRouteActive = false
            }
            } // end else (consentShown)
        } else {
            // ── Login ─────────────────────────────────────────────────────
            LoginView(onLoginSuccess: {
                coachState.reset()
                PostLoginTourFlag.pending = true
                isLoggedIn = true
            })
            .onReceive(container.auth.$state) { authState in
                // Auto-navega ao entrar (auth detectado via polling StateFlow) — cobre o caso
                // de uma sessão já existente sendo restaurada ao abrir o app (LoginView
                // aparece por uma fração de segundo antes deste listener redirecionar).
                // NÃO seta PostLoginTourFlag aqui: isso é justamente uma sessão restaurada,
                // não um login novo — o tour só deve disparar via onLoginSuccess acima
                // (chamado pelo próprio LoginView só quando loginAttempted é true).
                if authState?.isAuthenticated == true {
                    isLoggedIn = true
                }
            }
        }
    }
    
    // MARK: - Navigation Destination Builder
    @ViewBuilder
    private func destinationView(for route: AppRoute) -> some View {
        switch route {
        case .emergency:
            EmergencyView()
                .onDisappear { emergencyRouteActive = false }
        case .emergencyResponse(let emergencyId):
            EmergencyResponseView(emergencyId: emergencyId)
                .onDisappear { emergencyRouteActive = false }
        case .chat(let emergencyId):
            ChatView(emergencyId: emergencyId)
        case .history:
            HistoryView()
        case .profile:
            ProfileView()
        case .notifications:
            NotificationsView()
        case .settings:
            SettingsView()
        case .about:
            AboutView()
        case .terms:
            TermsView()
        case .privacy:
            PrivacyView()
        case .help:
            HelpView()

        case .autocuidado:
            AutocuidadoView()
        case .actTest:
            ActView()
        case .actHistory:
            ActHistoryView()
        case .inhalerGuide:
            InhalerGuideView()
        case .checkIn(let typeStr):
            let checkInType: CheckInType = typeStr == "MORNING" ? .morning : .evening
            let riskScore = container.risk.state?.riskScore
            CheckInView(
                type: checkInType,
                riskScore: riskScore?.score,
                aqi: riskScore?.aqi?.int32Value,
                temperature: riskScore?.temperature?.floatValue,
                humidity: riskScore?.humidity?.floatValue
            ) {
                // Marca o check-in como concluído para hoje — oculta o banner na Home
                let f = DateFormatter()
                f.dateFormat = "yyyy-MM-dd"
                let today = f.string(from: Date())
                if checkInType == .morning {
                    morningDoneDate = today
                } else {
                    eveningDoneDate = today
                }
                CheckInNotificationScheduler.shared.removeDelivered(checkInType)
                // Pop back to previous screen on done
                if !homeNavigationPath.isEmpty {
                    homeNavigationPath.removeLast()
                }
            }
            .onAppear { visibleCheckIn = checkInType }
            .onDisappear { if visibleCheckIn == checkInType { visibleCheckIn = nil } }
        case .map:
            MapView()
        case .portal:
            PortalView()
        case .home:
            EmptyView()
        }
    }
    
    // MARK: - Helper Methods
    private func setupLocationPermissions() {
        FileLogger.shared.write(
            level: "INFO",
            tag: "ContentView",
            message: "requestWhenInUse authStatus=\(LocationManager.shared.authorizationStatus.rawValue)"
        )
        if !LocationManager.shared.hasPermission {
            LocationManager.shared.requestWhenInUse()
        }
    }
    
    private func handleEmergencyStateChange(_ state: EmergencyState?) {
        let isActive = state?.hasActiveEmergency == true
        if (wasActiveEmergency && !isActive) || (resolvedChatId != nil && !isActive) {
            // Clear navigation paths
            homeNavigationPath.removeLast(homeNavigationPath.count)
            chatNavigatedId = nil
            resolvedChatId = nil
        }
        wasActiveEmergency = isActive
    }
    
    private func handleEmergencyResolved() {
        resolvedChatId = chatNavigatedId
        container.resolvedEmergencyId = nil
    }
    
    /// Mesmas janelas do cartão da Home (HomeView.checkInCard e HomeScreenNew.kt).
    private static func isCheckInWindow(_ type: CheckInType) -> Bool {
        let hour = Calendar.current.component(.hour, from: Date())
        return type == .morning ? (5..<14).contains(hour) : hour >= 18
    }

    private func handleEmergencyNotification(_ notification: Notification) {
        guard let emergencyId = notification.userInfo?["emergencyId"] as? String,
              !emergencyRouteActive else { return }
        
        emergencyRouteActive = true
        container.dismissIncomingEmergency(id: emergencyId)
        
        // Navigate to emergency response in home tab
        selectedTab = .home
        homeNavigationPath.append(AppRoute.emergencyResponse(emergencyId))
    }
    
    private func handlePendingChat(_ emergencyId: String) {
        // Bloqueia FCM tardio de reabrir um chat cujo emergency já foi encerrado nesta sessão.
        guard !resolvedEmergencyIds.contains(emergencyId) else {
            FileLogger.shared.write(level: "DEBUG", tag: "ContentView",
                message: "handlePendingChat ignorado — emergência já encerrada emergencyId=\(emergencyId)")
            container.pendingChatId = nil
            return
        }
        guard chatNavigatedId != emergencyId else { return }
        
        chatNavigatedId = emergencyId
        resolvedChatId = nil
        
        // Navigate to chat in home tab
        selectedTab = .home
        homeNavigationPath.append(AppRoute.chat(emergencyId))
        container.pendingChatId = nil
    }
}
