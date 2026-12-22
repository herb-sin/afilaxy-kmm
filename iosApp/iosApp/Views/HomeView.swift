import SwiftUI
import CoreLocation
import FirebaseFirestore
import FirebaseAuth
import shared

struct HomeView: View {
    /// Âncora do topo da Home, usada para voltar ao início quando o tour termina.
    private static let topScrollID = "homeTop"

    @EnvironmentObject var container: AppContainer
    @Environment(\.dismiss) private var dismiss
    @Binding var navigationPath: NavigationPath  // recebe homeNavigationPath do ContentView
    @ObservedObject var coachState: HomeCoachMarkState  // tour; o véu é desenhado no ContentView
    @State private var showLogoutAlert = false
    @State private var helperToggle = false
    @State private var isTogglingHelper = false
    @State private var helperIntendedValue = false  // valor visual enquanto opção está pendente
    // Consentimento LGPD persistido entre sessões (UserDefaults via @AppStorage)
    @AppStorage("helperMapConsentGiven") private var helperMapConsentGiven = false
    @AppStorage("nps_shown") private var npsShown = false
    // Data em que o check-in matinal/noturno foi concluído (formato "yyyy-MM-dd").
    // Persiste entre sessões — o banner não reaparece no mesmo dia.
    @AppStorage("checkin_morning_done_date") private var morningDoneDate = ""
    @AppStorage("checkin_evening_done_date") private var eveningDoneDate = ""
    @State private var showHelperConsentAlert = false
    @State private var showHelperErrorAlert = false
    @State private var helperErrorMessage = ""
    @State private var showNps = false
    // Segura o card pós-crise na tela depois da última resposta (a fila já esvaziou),
    // para mostrar a orientação da etapa 2. Ver PostCrisisCardView.
    @State private var postCrisisFollowUpOpen = false
    @StateObject private var actWrapper: ActViewModelWrapper = {
        if let vm = ViewModelProvider.shared.getActViewModel() {
            return ActViewModelWrapper(vm)
        }
        return ActViewModelWrapper.empty()
    }()
    @State private var weeklyCount: Int = -1     // -1 = ainda carregando
    // Total acumulado de todas as semanas — nunca zera na virada de semana ISO.
    // Exibido no pill do WeeklyStatusCard para que o usuário veja seu histórico real.
    @State private var totalEmergencies: Int = -1
    @State private var showPharmacyMap = false
    @State private var showReportExport = false
    @State private var statsListener: ListenerRegistration? = nil
    // Localização para o RiskWidget — nil enquanto não obtida ou sem permissão
    @State private var riskLocation: CLLocationCoordinate2D? = nil
    #if DEBUG
    @State private var showLogShareSheet = false
    @State private var logShareItems: [URL] = []
    @State private var showClearLogsAlert = false
    #endif

    /// String "yyyy-MM-dd" para hoje — usada como chave de comparação do check-in.
    private var todayKey: String {
        let f = DateFormatter()
        f.dateFormat = "yyyy-MM-dd"
        return f.string(from: Date())
    }

    var body: some View {
        // NOTA: ContentView já envolve HomeView em NavigationStack(path: $homeNavigationPath).
        // Não usar NavigationView nem NavigationStack aqui — aninhamento triplica os
        // níveis de navegação e oculta os itens de toolbar desta view na barra errada.
        ScrollViewReader { scrollProxy in
        ScrollView {
            LazyVStack(spacing: 20) {
                // Hero Section
                heroSection
                    .id(Self.topScrollID)

                // Risk Widget — visível apenas se localização disponível
                if riskLocation != nil || container.risk.state?.isLoading == true {
                    RiskWidgetView(riskState: container.risk.state)
                }

                // Acompanhamento pós-crise — card (não alerta) para nunca bloquear o "Solicitar Ajuda"
                if showPostCrisisCard {
                    postCrisisCard
                }

                // Check-in Card — matinal (até 14h) ou noturno (a partir das 18h)
                checkInCard
                    .coachMarkTarget("checkin", state: coachState)

                // Emergency Button
                emergencyButton
                    .coachMarkTarget("emergency", state: coachState)

                // Helper Mode Toggle
                helperModeCard
                    .coachMarkTarget("helper", state: coachState)
                    .onChange(of: container.emergency.state?.isHelperMode) { newValue in
                        guard !isTogglingHelper else { return }
                        helperIntendedValue = newValue == true
                    }

                // Pending Emergencies (if any)
                if !container.pendingIncomingEmergencies.isEmpty {
                    pendingEmergenciesSection
                }

                // Lembrete do ACT — nunca feito, ou último resultado com 28+ dias
                // (janela retrospectiva do instrumento é de 4 semanas).
                if isActReminderDue {
                    actReminderCard
                }

                // Pesquisa de recomendação (NPS) — card, não folha: a folha cobria o
                // "Solicitar Ajuda". Some durante um pedido ou acompanhamento pós-crise.
                if showNps && container.emergency.state?.hasActiveEmergency != true && !showPostCrisisCard {
                    NpsCardView(
                        onSubmit: { score in
                            npsShown = true
                            showNps = false
                            submitNps(score: score)
                        },
                        onSkip: {
                            npsShown = true
                            showNps = false
                        }
                    )
                }

                // Support Links
                supportLinksSection
            }
            .padding()
        }
        .onPreferenceChange(CoachMarkBoundsPreferenceKey.self) { newBounds in
            for (id, rect) in newBounds { coachState.reportBounds(id: id, rect: rect) }
        }
        .onChange(of: coachState.pendingScrollID) { id in
            guard let id else { return }
            withAnimation { scrollProxy.scrollTo(id, anchor: .center) }
        }
        // Ao terminar o tour ("Entendi" ou "Pular"), volta ao topo: o último passo deixava a
        // Home parada no meio da lista, no Modo Ajudante.
        .onChange(of: coachState.isActive) { active in
            guard !active else { return }
            withAnimation { scrollProxy.scrollTo(Self.topScrollID, anchor: .top) }
        }
        .background(Color.afiBackground)
        .navigationBarTitleDisplayMode(.inline)
        .toolbar {
            ToolbarItem(placement: .navigationBarTrailing) {
                Button(role: .destructive) {
                    showLogoutAlert = true
                } label: {
                    Label("Sair", systemImage: "rectangle.portrait.and.arrow.right")
                        .foregroundColor(.afiError)
                }
            }
        }
        .alert("Sair", isPresented: $showLogoutAlert) {
            Button("Cancelar", role: .cancel) {}
            Button("Sair", role: .destructive) {
                performLogout()
            }
        } message: {
            Text("Deseja realmente sair?")
        }
        // Dialog LGPD: exibido apenas na primeira ativação do Modo Ajudante
        .alert("Uso da sua localização no Modo Ajudante", isPresented: $showHelperConsentAlert) {
            Button("Concordar e Continuar") {
                helperMapConsentGiven = true
                activateHelperMode()
            }
            Button("Cancelar", role: .cancel) {
                helperIntendedValue = false  // reverte o toggle
                isTogglingHelper = false
            }
        } message: {
            Text(
                "Usamos sua posição aproximada (±100 m), inclusive em segundo plano, para avisar " +
                "você de pedidos de ajuda próximos.\nQuem pede ajuda vê só seu nome e a distância " +
                "aproximada, nunca sua posição.\nEla é apagada quando você desliga o modo."
            )
        }
        .alert("Erro ao ativar Modo Ajudante", isPresented: $showHelperErrorAlert) {
            Button("OK", role: .cancel) {}
        } message: {
            Text(helperErrorMessage)
        }
        .onAppear {
            fetchWeeklyStatus()
            checkNps()
            // Pedidos sem resposta pós-crise (60 min a 48 h), lidos do emergency_requests.
            container.emergency.vm?.loadPendingPostCrisis()
            actWrapper.loadLatest()
            fetchLocationForRisk()
            CheckInDoneSync.syncToday()
            helperIntendedValue = container.emergency.state?.isHelperMode == true
            // Dispara sempre que o usuário acabou de concluir login/cadastro nesta sessão
            // (PostLoginTourFlag.pending não é persistido — ver documentação da classe).
            if PostLoginTourFlag.pending {
                PostLoginTourFlag.pending = false
                coachState.start()
            }
        }
        .onDisappear { statsListener?.remove() }
        .sheet(isPresented: $showReportExport) {
            HealthReportExportView()
        }
        .sheet(isPresented: $showPharmacyMap) {
            NavigationStack {
                MapView(pharmacyMode: true)
                    .environmentObject(container)
                    .toolbar {
                        ToolbarItem(placement: .cancellationAction) {
                            Button("Fechar") { showPharmacyMap = false }
                        }
                    }
            }
        }
        #if DEBUG
        .sheet(isPresented: $showLogShareSheet) {
            ActivityShareSheet(items: logShareItems) {
                showLogShareSheet = false
            }
        }
        #endif
        } // end ScrollViewReader
    }
    
    // MARK: - Hero Section

    private var heroSection: some View {
        #if DEBUG
        WeeklyStatusCard(
            weeklyCount: weeklyCount,
            totalEmergencies: totalEmergencies,
            onOpenAct: { navigationPath.append(AppRoute.actTest) },
            onOpenReport: { showReportExport = true },
            onExportLogs: {
                let urls = FileLogger.shared.getAllLogFileURLs()
                guard !urls.isEmpty else { return }
                logShareItems = urls
                showLogShareSheet = true
            },
            onClearLogs: {
                showClearLogsAlert = true
            }
        )
        .alert("Limpar logs?", isPresented: $showClearLogsAlert) {
            Button("Limpar", role: .destructive) { FileLogger.shared.clearAllLogs() }
            Button("Cancelar", role: .cancel) {}
        } message: {
            Text("Todos os arquivos de log serão apagados.")
        }
        #else
        WeeklyStatusCard(
            weeklyCount: weeklyCount,
            totalEmergencies: totalEmergencies,
            onOpenAct: { navigationPath.append(AppRoute.actTest) },
            onOpenReport: { showReportExport = true }
        )
        #endif
    }

    // MARK: - Check-in Card
    @ViewBuilder
    private var checkInCard: some View {
        let hour = Calendar.current.component(.hour, from: Date())
        let today = todayKey
        // Janelas do check-in em HomeRules (shared), as mesmas do Android.
        let slot = HomeRules.shared.checkInTypeFor(
            hour: Int32(hour), morningDone: morningDoneDate == today, eveningDone: eveningDoneDate == today)
        if slot == .morning {
            // Matinal: humor, energia e sono (oculta se já respondido hoje)
            checkInCardContent(icon: "sun.max.fill", title: "Check-in Matinal",
                               subtitle: "Como foi sua noite e manhã?", type: "MORNING")
        } else if slot == .evening {
            // Noturno: pergunta sobre crise (oculta se já respondido hoje)
            checkInCardContent(icon: "moon.fill", title: "Check-in Noturno",
                               subtitle: "Como foi seu dia?", type: "EVENING")
        }
        // 14h–18h ou check-in já feito hoje: não exibe card
    }

    private func checkInCardContent(icon: String, title: String, subtitle: String, type: String) -> some View {
        Button {
            navigationPath.append(AppRoute.checkIn(type))
        } label: {
            HStack(spacing: 14) {
                IconBox(icon: icon, background: .afiSurface)
                VStack(alignment: .leading, spacing: 2) {
                    // Hífen que não quebra: com letra grande, saía "Check-" numa linha e "in" na outra.
                    Text(title.replacingOccurrences(of: "-", with: "\u{2011}"))
                        .font(.subheadline.bold())
                        .foregroundColor(.afiOnSurface)
                    Text(subtitle)
                        .font(.caption)
                        .foregroundColor(.afiOnSurfaceVariant)
                }
                Spacer()
                // Tamanho fixo: o texto ao lado quebra entre palavras, nunca o "Responder" letra a letra.
                Text("Responder")
                    .fixedSize()
                    .font(.subheadline.weight(.semibold))
                    .foregroundColor(.afiPrimaryText)
                    .padding(.horizontal, 14)
                    .padding(.vertical, 8)
                    .background(Color.afiSurface)
                    .cornerRadius(12)
            }
            .padding(16)
            .background(Color.afiPrimary.opacity(0.12))
            .clipShape(RoundedRectangle(cornerRadius: 16))
        }
        .buttonStyle(PlainButtonStyle())
    }

    // MARK: - Fetch weekly stats (listener em tempo real)
    private func fetchWeeklyStatus() {
        guard let uid = Auth.auth().currentUser?.uid else {
            FileLogger.shared.write(level: "WARN", tag: "HomeView", message: "fetchWeeklyStatus: uid nil")
            return
        }

        statsListener?.remove()
        weeklyCount = -1

        // Compute last-7-day date keys in UTC to match Cloud Function's dailyCount format.
        // Must use UTC calendar for date arithmetic — Calendar.current uses local timezone
        // and could produce the wrong date key at midnight in timezones behind UTC.
        var utcCal = Calendar(identifier: .gregorian)
        utcCal.timeZone = TimeZone(identifier: "UTC")!
        let sdf: DateFormatter = {
            let f = DateFormatter()
            f.dateFormat = "yyyy-MM-dd"
            f.timeZone = TimeZone(identifier: "UTC")
            f.locale = Locale(identifier: "en_US_POSIX")
            return f
        }()
        let last7Days: [String] = (0..<7).map { daysAgo in
            let date = utcCal.date(byAdding: .day, value: -daysAgo, to: Date()) ?? Date()
            return sdf.string(from: date)
        }
        FileLogger.shared.write(level: "DEBUG", tag: "HomeView",
            message: "fetchWeeklyStatus uid=\(uid) last7Days=\(last7Days.first ?? "?")")

        statsListener = Firestore.firestore()
            .collection("user_stats")
            .document(uid)
            .addSnapshotListener { snapshot, error in
                if let error = error {
                    FileLogger.shared.write(level: "WARN", tag: "HomeView", message: "stats error: \(error.localizedDescription)")
                    weeklyCount = 0
                    return
                }
                guard let data = snapshot?.data() else {
                    weeklyCount = 0; return
                }

                // Rolling 7-day sum from dailyCount (falls back to ISO weeklyCount for older records)
                if let daily = data["dailyCount"] as? [String: Any] {
                    let rolling = last7Days.reduce(0) { sum, dateKey in
                        sum + ((daily[dateKey] as? NSNumber)?.intValue ?? 0)
                    }
                    weeklyCount = rolling
                } else {
                    // Fallback: ISO week (legacy records before dailyCount was added)
                    var cal = Calendar(identifier: .iso8601)
                    cal.timeZone = TimeZone(identifier: "UTC")!
                    let weekKey = String(format: "%d-W%02d",
                        cal.component(.yearForWeekOfYear, from: Date()),
                        cal.component(.weekOfYear, from: Date()))
                    let weekly = data["weeklyCount"] as? [String: Any]
                    weeklyCount = (weekly?[weekKey] as? NSNumber)?.intValue ?? 0
                }

                let rawTotal = data["totalEmergencies"] as? NSNumber
                totalEmergencies = rawTotal?.intValue ?? 0
                FileLogger.shared.write(level: "DEBUG", tag: "HomeView",
                    message: "stats resolved rolling7d=\(weeklyCount) total=\(totalEmergencies)")
            }
    }
    
    // MARK: - Emergency Button
    private var emergencyButton: some View {
        let state = container.emergency.state
        let isActive = state?.hasActiveEmergency == true
        
        return EmergencyButton(
            title: isActive ? "Emergência Ativa" : "Solicitar Ajuda",
            isActive: isActive
        ) {
            if isActive,
               (state?.emergencyStatus as? String) == "matched",
               let eid = state?.emergencyId as? String {
                // Emergência já aceita — vai direto ao chat sem passar pelo EmergencyView
                navigationPath.append(AppRoute.chat(eid))
            } else {
                // Abre EmergencyView (criação ou countdown enquanto status == "waiting")
                navigationPath.append(AppRoute.emergency)
            }
        }
    }
    
    private var helperModeCard: some View {
        let state = container.emergency.state
        let isHelperMode = state?.isHelperMode == true

        let helperBinding = Binding<Bool>(
            get: { helperIntendedValue },
            set: { newValue in
                guard !isTogglingHelper else { return }
                helperIntendedValue = newValue
                if newValue {
                    if helperMapConsentGiven {
                        // Consentimento já dado — ativa diretamente
                        activateHelperMode()
                    } else {
                        // Primeira vez — exibe dialog LGPD antes de qualquer ação
                        showHelperConsentAlert = true
                    }
                } else {
                    deactivateHelperMode()
                }
            }
        )

        return ToggleCard(
            title: "Modo Ajudante",
            subtitle: isHelperMode ? "Você está disponível para ajudar" : "Ative para receber pedidos de ajuda",
            icon: "heart.fill",
            isOn: helperBinding
        ) { _ in } // binding set: já cuida da lógica
    }
    
    // MARK: - Pending Emergencies
    private var pendingEmergenciesSection: some View {
        AfilaxyCard(backgroundColor: .afiErrorContainer) {
            VStack(alignment: .leading, spacing: 12) {
                HStack {
                    Image(systemName: "exclamationmark.triangle.fill")
                        .foregroundColor(.afiError)
                    
                    Text("Emergências Pendentes")
                        .font(.headline)
                        .fontWeight(.bold)
                        .foregroundColor(.afiOnErrorContainer)
                    
                    Spacer()
                }
                
                ForEach(container.pendingIncomingEmergencies, id: \.id) { emergency in
                    PendingEmergencyRow(emergency: emergency) {
                        // Navigate to emergency response — same path as FCM notification
                        NotificationCenter.default.post(
                            name: .init("AfilaxyOpenEmergency"),
                            object: nil,
                            userInfo: ["emergencyId": emergency.id]
                        )
                    } onDismiss: {
                        container.dismissIncomingEmergency(id: emergency.id)
                    }
                }
            }
        }
    }
    
    // MARK: - ACT Reminder
    private var isActReminderDue: Bool {
        HomeRules.shared.isActDue(
            lastActTimestamp: actWrapper.state?.latestResult.map { KotlinLong(value: $0.timestamp) },
            nowMs: Int64(Date().timeIntervalSince1970 * 1000))
    }

    private var actReminderCard: some View {
        Button {
            navigationPath.append(AppRoute.actTest)
        } label: {
            AfilaxyCard {
                HStack(spacing: 14) {
                    Image(systemName: "checklist")
                        .foregroundColor(.afiPrimary)
                    VStack(alignment: .leading, spacing: 2) {
                        Text("Teste de Controle da Asma (ACT)")
                            .font(.subheadline)
                            .fontWeight(.bold)
                            .foregroundColor(.afiTextPrimary)
                        Text("Avalie como sua asma esteve nas últimas 4 semanas")
                            .font(.caption)
                            .foregroundColor(.secondary)
                    }
                    Spacer()
                    Image(systemName: "chevron.right")
                        .font(.caption)
                        .foregroundColor(.secondary)
                }
            }
        }
        .buttonStyle(.plain)
    }
}

// MARK: - Support Links

extension HomeView {
    private var meuControleSubtitle: String {
        guard let act = actWrapper.state?.latestResult else { return "Teste de Controle da Asma" }
        let nowMs = Int64(Date().timeIntervalSince1970 * 1000)
        let days = max(0, Int((nowMs - act.timestamp) / (24 * 60 * 60 * 1000)))
        let whenText = days == 0 ? "hoje" : (days == 1 ? "ontem" : "há \(days) dias")
        return "ACT: \(act.score) pontos · \(act.level.label) · \(whenText)"
    }

    private func sectionTitle(_ text: String) -> some View {
        Text(text)
            .font(.headline)
            .fontWeight(.bold)
            .foregroundColor(.afiTextPrimary)
            .padding(.leading, 4)
    }

    /// Acesso Rápido (Autocuidado e Comunidade) e Suporte Rápido, com o mesmo desenho do Android.
    private var supportLinksSection: some View {
        VStack(alignment: .leading, spacing: 20) {
            VStack(alignment: .leading, spacing: 8) {
                sectionTitle("Acesso Rápido")
                HStack(spacing: 12) {
                    quickAccessCard(title: "Autocuidado", subtitle: "Saúde e bem-estar",
                                    icon: "figure.mind.and.body") {
                        navigationPath.append(AppRoute.autocuidado)
                    }
                    quickAccessCard(title: "Comunidade", subtitle: "Grupo no WhatsApp",
                                    icon: "person.3.fill") {
                        if let url = URL(string: "https://chat.whatsapp.com/BmSp54ER4hHBeow0KYCedL") {
                            UIApplication.shared.open(url)
                        }
                    }
                }
                .fixedSize(horizontal: false, vertical: true)  // os dois cartões com a mesma altura
            }

            VStack(alignment: .leading, spacing: 8) {
                sectionTitle("Suporte Rápido")
                // Ícones no azul da marca; só o SAMU fica vermelho (emergência).
                AfilaxyCard {
                    VStack(spacing: 12) {
                        SupportLinkRow(
                            title: "SAMU 192",
                            subtitle: "Emergência médica",
                            icon: "phone.fill",
                            color: Color(.systemRed)
                        ) {
                            if let url = URL(string: "tel://192") {
                                UIApplication.shared.open(url)
                            }
                        }
                        Divider()
                        SupportLinkRow(
                            title: "Protocolo de Crise",
                            subtitle: "Passos para emergência",
                            icon: "list.clipboard.fill",
                            color: .afiPrimaryText
                        ) {
                            navigationPath.append(AppRoute.help)
                        }
                        Divider()
                        SupportLinkRow(
                            title: "Relatório de Saúde",
                            subtitle: "Compartilhar com seu médico",
                            icon: "doc.text.fill",
                            color: .afiPrimaryText
                        ) {
                            showReportExport = true
                        }
                        Divider()
                        // Meu Controle — último ACT; a tela do ACT avisa ao refazer antes de 28 dias.
                        SupportLinkRow(
                            title: "Meu Controle",
                            subtitle: meuControleSubtitle,
                            icon: "chart.bar.doc.horizontal.fill",
                            color: .afiPrimaryText
                        ) {
                            navigationPath.append(AppRoute.actTest)
                        }
                        Divider()
                        SupportLinkRow(title: "Como usar sua bombinha", subtitle: "Guia de dispositivos inalatórios (LEDAR/UFAL)",
                                       icon: "lungs.fill", color: .afiPrimaryText) { navigationPath.append(AppRoute.inhalerGuide) }
                        Divider()
                        SupportLinkRow(
                            title: "Farmácias 24h",
                            subtitle: "Encontre medicamentos",
                            icon: "cross.case.fill",
                            color: .afiPrimaryText
                        ) {
                            showPharmacyMap = true
                        }
                    }
                }
            }
        }
    }

    private func quickAccessCard(title: String, subtitle: String, icon: String,
                                 action: @escaping () -> Void) -> some View {
        Button(action: action) {
            AfilaxyCard {
                VStack(alignment: .leading, spacing: 12) {
                    IconBox(icon: icon)
                    VStack(alignment: .leading, spacing: 2) {
                        Text(title)
                            .font(.subheadline.bold())
                            .foregroundColor(.afiTextPrimary)
                        Text(subtitle)
                            .font(.caption)
                            .foregroundColor(.afiTextSecondary)
                    }
                }
                .frame(maxWidth: .infinity, maxHeight: .infinity, alignment: .topLeading)
            }
        }
        .buttonStyle(.plain)
    }
}

// MARK: - Helper Actions

extension HomeView {

    /// Obtém localização para alimentar o RiskWidget.
    /// Reutiliza o LocationManager já presente — não solicita nova permissão.
    /// Se a permissão não foi concedida, simplesmente não exibe o widget.
    private func fetchLocationForRisk() {
        // Usa localização cacheada se já disponível (evita delay perceptível)
        if let cached = LocationManager.shared.currentLocation {
            let coord = cached.coordinate
            riskLocation = coord
            container.risk.loadRiskScore(
                latitude: coord.latitude, longitude: coord.longitude,
                crises7d: Int32(weeklyCount >= 0 ? weeklyCount : -1),
                crises30d: Int32(totalEmergencies >= 0 ? totalEmergencies : -1)
            )
            FileLogger.shared.write(level: "DEBUG", tag: "HomeView",
                message: "fetchLocationForRisk: usando cache lat=\(coord.latitude) lon=\(coord.longitude)")
            return
        }
        // Caso contrário, busca assíncrono
        Task {
            let location = await LocationManager.shared.fetchCurrentLocation()
            guard let coord = location?.coordinate, coord.latitude != 0 else {
                FileLogger.shared.write(level: "WARN", tag: "HomeView",
                    message: "fetchLocationForRisk: sem localização disponível — RiskWidget oculto")
                return
            }
            await MainActor.run {
                riskLocation = coord
                container.risk.loadRiskScore(
                    latitude: coord.latitude, longitude: coord.longitude,
                    crises7d: Int32(weeklyCount >= 0 ? weeklyCount : -1),
                    crises30d: Int32(totalEmergencies >= 0 ? totalEmergencies : -1)
                )
                FileLogger.shared.write(level: "DEBUG", tag: "HomeView",
                    message: "fetchLocationForRisk: OK lat=\(coord.latitude) lon=\(coord.longitude)")
            }
        }
    }

    private func activateHelperMode() {
        guard !isTogglingHelper else { return }
        isTogglingHelper = true
        FileLogger.shared.write(level: "INFO", tag: "HomeView", message: "activateHelperMode start")
        LocationManager.shared.requestWhenInUse()
        
        Task {
            let location = await LocationManager.shared.fetchCurrentLocation()
            let lat = location?.coordinate.latitude ?? 0
            let lon = location?.coordinate.longitude ?? 0
            FileLogger.shared.write(level: "INFO", tag: "HomeView", message: "fetchCurrentLocation result: \(lat), \(lon)")
            
            guard LocationManager.shared.hasPermission, lat != 0 else {
                await MainActor.run {
                    FileLogger.shared.write(level: "WARN", tag: "HomeView", message: "No permission or location after fetch")
                    helperIntendedValue = false  // reverte visual se falhou
                    isTogglingHelper = false
                }
                return
            }
            
            LocationManagerBridge.shared.enableHelperMode(lat: lat, lon: lon) { success in
                if success {
                    self.container.emergency.setHelperMode(true)
                    self.container.startObservingNearbyEmergencies(lat: lat, lon: lon)
                    // Ativa background location em modo econômico (100m) para o helper
                    // conseguir detectar emergências mesmo com app em background.
                    // Solicita upgrade WhenInUse→Always com delay para não conflitar
                    // com rerender SwiftUI em andamento (crash se apresentado imediatamente)
                    DispatchQueue.main.asyncAfter(deadline: .now() + 0.6) {
                        LocationManager.shared.startBackgroundUpdating()
                        LocationManager.shared.requestAlwaysIfNeeded()
                    }
                } else {
                    // Falhou ou foi cancelado — reverte o visual e informa o usuário
                    self.helperIntendedValue = false
                    self.helperErrorMessage = "Não foi possível ativar o Modo Ajudante. Verifique sua conexão e tente novamente."
                    self.showHelperErrorAlert = true
                }
                self.isTogglingHelper = false
            }
        }
    }
    
    private func deactivateHelperMode() {
        helperIntendedValue = false
        LocationManagerBridge.shared.cancelPendingHelperActivation()
        LocationManagerBridge.shared.disableHelperMode()
        container.emergency.setHelperMode(false)
        container.stopObservingNearbyEmergencies()
    }
    
    private func performLogout() {
        let state = container.emergency.state

        // Firestore cleanup antes de congelar os ViewModels
        if state?.hasActiveEmergency == true, let eid = state?.emergencyId as? String {
            Firestore.firestore().collection("emergency_requests").document(eid)
                .updateData(["active": false, "status": "cancelled"])
        }

        if state?.isHelperMode == true {
            if let uid = Auth.auth().currentUser?.uid {
                Firestore.firestore().collection("helpers").document(uid).delete()
            }
            LocationManagerBridge.shared.disableHelperMode()
        }

        // Passo 1: limpa o estado Kotlin — pode agendar blocos na main queue via Dispatchers.Main
        container.emergency.clearEmergencyStateSwift()

        // Passo 2: aguarda 0.5s para drenar a main dispatch queue antes de invalidar o
        // contexto Firebase. Sem esse delay, os blocos Kotlin agendados executam APÓS
        // o signOut() e tentam acessar Firebase sem auth válida → SIGABRT.
        // freezeAll() já chama Auth.auth().signOut() internamente — sem duplicação.
        DispatchQueue.main.asyncAfter(deadline: .now() + 0.5) { [weak container] in
            container?.freezeAll()
        }
    }
    
}

// MARK: - Supporting Views

struct PendingEmergencyRow: View {
    let emergency: (id: String, name: String)
    let onAccept: () -> Void
    let onDismiss: () -> Void

    var body: some View {
        HStack(spacing: 12) {
            Image(systemName: "exclamationmark.triangle.fill")
                .foregroundColor(.afiError)

            VStack(alignment: .leading, spacing: 2) {
                Text(emergency.name.isEmpty ? "Pessoa precisa de ajuda" : emergency.name)
                    .font(.subheadline)
                    .fontWeight(.medium)
                    .foregroundColor(.afiOnErrorContainer)
                
                Text("Toque para responder")
                    .font(.caption)
                    .foregroundColor(.afiOnErrorContainer.opacity(0.8))
            }
            
            Spacer()
            
            HStack(spacing: 8) {
                Button("Recusar") {
                    onDismiss()
                }
                .font(.caption)
                .foregroundColor(.afiError)
                
                Button("Ajudar") {
                    onAccept()
                }
                .font(.caption)
                .fontWeight(.medium)
                .foregroundColor(.afiSuccess)
            }
        }
        .padding(.vertical, 4)
    }
}

// MARK: - NPS Helpers

extension HomeView {

    /// Uma vez, 7 dias após a primeira emergência e nunca nos 7 dias seguintes a um pedido
    /// de ajuda (perguntar se recomendaria o app logo depois de uma crise é insensível e
    /// distorce a nota). Sem registro da última, vale a primeira — igual ao Android.
    private func checkNps() {
        func timestamp(_ key: String) -> KotlinLong? {
            UserDefaults.standard.string(forKey: key).flatMap { Int64($0) }.map { KotlinLong(value: $0) }
        }
        showNps = HomeRules.shared.isNpsEligible(
            nowMs: Int64(Date().timeIntervalSince1970 * 1000), firstEmergencyAt: timestamp("first_emergency_at"),
            lastEmergencyAt: timestamp("last_emergency_at"), alreadyShown: npsShown)
    }

    private func submitNps(score: Int) {
        guard let uid = Auth.auth().currentUser?.uid else { return }
        let nowMs = Int64(Date().timeIntervalSince1970 * 1000)
        Firestore.firestore().collection("nps_responses").addDocument(data: [
            "userId": uid,
            "score": score,
            "timestamp": nowMs
        ])
    }
}

// MARK: - Post-Crisis Card

extension HomeView {

    /// Nunca durante um pedido ativo: a pergunta é sobre crises que já passaram.
    var showPostCrisisCard: Bool {
        let state = container.emergency.state
        guard state?.hasActiveEmergency != true else { return false }
        return !(state?.pendingPostCrisis.isEmpty ?? true) || postCrisisFollowUpOpen
    }

    var postCrisisCard: some View {
        PostCrisisCardView(
            pending: container.emergency.state?.pendingPostCrisis ?? [],
            actDue: isActReminderDue,
            onAnswer: { id, visited in
                container.emergency.vm?.registerPostCrisisEmergencyVisit(emergencyId: id, visited: visited)
            },
            onDecline: { id in
                container.emergency.vm?.declinePostCrisisEmergencyVisit(emergencyId: id)
            },
            onJoinWaitlist: { id in
                container.emergency.vm?.registerConsultationInterest(source: "post_crisis_card", emergencyId: id)
            },
            onOpenAct: { navigationPath.append(AppRoute.actTest) },
            onOpenReport: { showReportExport = true },
            onFollowUpOpen: { postCrisisFollowUpOpen = true },
            onClose: { postCrisisFollowUpOpen = false }
        )
    }
}
