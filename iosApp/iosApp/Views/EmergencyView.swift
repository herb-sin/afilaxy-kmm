import SwiftUI
import CoreLocation
import FirebaseFirestore
import shared

struct EmergencyView: View {
    @EnvironmentObject var container: AppContainer
    @StateObject private var locationManager = LocationManager.shared
    @State private var statusListener: ListenerRegistration? = nil
    @State private var chatNavigated = false
    @State private var secondsLeft: Int = 180
    @State private var countdownTimer: Timer? = nil

    @State private var isCancelling = false
    @State private var lastEmergencyId: String? = nil
    @State private var selectedSeverity: String? = nil
    @State private var showCancelAlert = false
    @State private var showLocationDeniedAlert = false

    var body: some View {
        guard let state = container.emergency.state else {
            return AnyView(ProgressView().frame(maxWidth: .infinity, maxHeight: .infinity))
        }
        return AnyView(emergencyBody(state: state))
    }

    private func requestLocationAndCreateEmergency() {
        FileLogger.shared.write(level: "INFO", tag: "EmergencyView", message: "requestLocationAndCreateEmergency hasPermission=\(locationManager.hasPermission) hasLocation=\(locationManager.currentLocation != nil)")

        // Limpa emergências pendentes de outros — usuário está criando a própria emergência
        container.pendingIncomingEmergencies.removeAll()

        // Para o observador Firestore ANTES de criar a emergência.
        // Sem isso, uma race condition permite que o observador (iniciado ao ativar o helper mode)
        // capture a própria emergência antes de o ViewModel atualizar o estado.
        container.stopObservingNearbyEmergencies()

        // CRÍTICO: cancela qualquer ativação de helper mode em andamento.
        LocationManagerBridge.shared.cancelPendingHelperActivation()

        // Desativa helper mode ao solicitar ajuda
        if container.emergency.state?.isHelperMode == true {
            LocationManagerBridge.shared.disableHelperMode()
            container.emergency.setHelperMode(false)
        }
        if locationManager.hasPermission {
            LocationManagerBridge.shared.start()
            if locationManager.currentLocation != nil {
                FileLogger.shared.write(level: "INFO", tag: "EmergencyView", message: "using cached location — calling onCreateEmergency")
                recordEmergencyTimestamps()
                container.emergency.vm?.onCreateEmergency()
            } else {
                FileLogger.shared.write(level: "INFO", tag: "EmergencyView", message: "no cached location — fetching async")
                Task {
                    _ = await locationManager.fetchCurrentLocation()
                    await MainActor.run {
                        FileLogger.shared.write(level: "INFO", tag: "EmergencyView", message: "async fetch done — calling onCreateEmergency")
                        recordEmergencyTimestamps()
                        container.emergency.vm?.onCreateEmergency()
                    }
                }
            }
        } else {
            FileLogger.shared.write(level: "WARN", tag: "EmergencyView", message: "no permission — requesting WhenInUse")
            locationManager.requestWhenInUse()
            Task {
                try? await Task.sleep(nanoseconds: 1_000_000_000)
                await MainActor.run {
                    guard locationManager.hasPermission else {
                        FileLogger.shared.write(level: "WARN", tag: "EmergencyView", message: "permission denied after wait — aborting emergency creation")
                        showLocationDeniedAlert = true
                        return
                    }
                    FileLogger.shared.write(level: "INFO", tag: "EmergencyView", message: "permission granted — calling onCreateEmergency after wait")
                    recordEmergencyTimestamps()
                    container.emergency.vm?.onCreateEmergency()
                }
            }
        }
    }

    // Timestamps para o momento da pesquisa de recomendação (NPS): a primeira emergência
    // define quando ela pode aparecer; a última impede que apareça logo depois de uma crise.
    // Antes só o caminho com localização em cache gravava a primeira.
    private func recordEmergencyTimestamps() {
        let nowMs = String(Int64(Date().timeIntervalSince1970 * 1000))
        if UserDefaults.standard.string(forKey: "first_emergency_at") == nil {
            UserDefaults.standard.set(nowMs, forKey: "first_emergency_at")
        }
        UserDefaults.standard.set(nowMs, forKey: "last_emergency_at")
    }

    // Cancela emergência via Firestore nativo — evita SIGABRT do KMM no iOS
    private func cancelEmergencyNative(emergencyId: String, status: String = "cancelled") {
        Firestore.firestore()
            .collection("emergency_requests")
            .document(emergencyId)
            .updateData(["active": false, "status": status])
        container.emergency.clearEmergencyStateSwift(cancelledId: emergencyId)
        isCancelling = false
    }

    private func startCountdown(expiresAt: Int64?) {
        // Não reinicia se já está rodando com o mesmo expiry
        guard countdownTimer == nil else { return }
        let expiry: Date
        if let ms = expiresAt, ms > 0 {
            expiry = Date(timeIntervalSince1970: Double(ms) / 1000)
        } else {
            expiry = Date().addingTimeInterval(180)
        }
        let initial = max(0, Int(expiry.timeIntervalSinceNow))
        secondsLeft = initial
        if initial == 0 {
            guard !isCancelling else { return }
            isCancelling = true
            FileLogger.shared.write(level: "INFO", tag: "EmergencyView", message: "countdown already expired on start — auto cancel")
            if let eid = container.emergency.state?.emergencyId as? String {
                cancelEmergencyNative(emergencyId: eid)
            }
            return
        }
        countdownTimer = Timer.scheduledTimer(withTimeInterval: 1.0, repeats: true) { _ in
            let remaining = max(0, Int(expiry.timeIntervalSinceNow))
            DispatchQueue.main.async {
                secondsLeft = remaining
                if remaining == 0 {
                    countdownTimer?.invalidate()
                    countdownTimer = nil
                    guard !chatNavigated, !isCancelling else { return }
                    isCancelling = true
                    FileLogger.shared.write(level: "INFO", tag: "EmergencyView", message: "countdown expired — auto cancel")
                    if let eid = container.emergency.state?.emergencyId as? String {
                        cancelEmergencyNative(emergencyId: eid)
                    }
                }
            }
        }
    }

    private func startStatusObserver(emergencyId: String) {
        statusListener?.remove()
        statusListener = Firestore.firestore()
            .collection("emergency_requests")
            .document(emergencyId)
            .addSnapshotListener { snapshot, _ in
                guard let data = snapshot?.data(),
                      let status = data["status"] as? String,
                      status == "matched" else { return }
                DispatchQueue.main.async {
                    FileLogger.shared.write(level: "INFO", tag: "EmergencyView", message: "status=matched — navigating to chat emergencyId=\(emergencyId)")
                    statusListener?.remove()
                    statusListener = nil
                    // Para o countdown — emergência foi aceita, não deve expirar
                    countdownTimer?.invalidate()
                    countdownTimer = nil
                    chatNavigated = true
                    container.navigateToChat(emergencyId: emergencyId)
                }
            }
    }

    @ViewBuilder
    private func emergencyBody(state: EmergencyState) -> some View {
        List {
            if state.hasActiveEmergency {
                Section {
                    Label("Emergência Ativa", systemImage: "exclamationmark.triangle.fill")
                        .foregroundColor(.red)
                    if state.currentEmergency?.assignedHelperId == nil && !chatNavigated {
                        HStack { ProgressView(); Text("Aguardando helper...").foregroundColor(.secondary) }
                        let minutes = secondsLeft / 60
                        let seconds = secondsLeft % 60
                        Text(String(format: "Expira em %d:%02d", minutes, seconds))
                            .font(.headline)
                            .foregroundColor(secondsLeft <= 30 ? .red : .orange)
                            .monospacedDigit()
                    }

                    // Seletor de gravidade (pós-criação, enquanto aguarda)
                    if state.currentEmergency?.assignedHelperId == nil && !chatNavigated {
                        if let eid = container.emergency.state?.emergencyId as? String, !eid.isEmpty {
                            VStack(alignment: .leading, spacing: 8) {
                                Text("Qual a gravidade?")
                                    .font(.caption)
                                    .foregroundColor(.secondary)
                                HStack(spacing: 8) {
                                    SeverityChipView("🟡", "Leve", "leve", selectedSeverity) {
                                        selectedSeverity = "leve"
                                        updateSeverity(emergencyId: eid, severity: "leve")
                                    }
                                    SeverityChipView("🟠", "Moderada", "moderada", selectedSeverity) {
                                        selectedSeverity = "moderada"
                                        updateSeverity(emergencyId: eid, severity: "moderada")
                                    }
                                    SeverityChipView("🔴", "Grave", "grave", selectedSeverity) {
                                        selectedSeverity = "grave"
                                        updateSeverity(emergencyId: eid, severity: "grave")
                                    }
                                }
                            }
                        }
                    }
                    if chatNavigated {
                        Button {
                            if let eid = container.emergency.state?.emergencyId as? String {
                                container.navigateToChat(emergencyId: eid)
                            }
                        } label: {
                            Label("Ir ao Chat", systemImage: "message.fill")
                                .frame(maxWidth: .infinity)
                        }
                        .buttonStyle(.borderedProminent)
                    }
                    Button("Cancelar Emergência", role: .destructive) {
                        guard !isCancelling else { return }
                        isCancelling = true
                        FileLogger.shared.write(level: "INFO", tag: "EmergencyView", message: "cancelEmergency tapped")
                        countdownTimer?.invalidate()
                        countdownTimer = nil
                        statusListener?.remove()
                        statusListener = nil
                        if let eid = container.emergency.state?.emergencyId as? String { cancelEmergencyNative(emergencyId: eid) }
                    }
                }
            } else {
                Section {
                    Button {
                        requestLocationAndCreateEmergency()
                    } label: {
                        // Durante a criação o botão só ficava desabilitado, sem indicação nenhuma —
                        // sem conexão, parecia que o toque não tinha feito nada.
                        if state.isCreatingEmergency {
                            HStack(spacing: 10) {
                                ProgressView().tint(.white)
                                Text("Enviando pedido…")
                            }
                            .frame(maxWidth: .infinity).foregroundColor(.white).padding(.vertical, 8)
                        } else {
                            Label("Criar Emergência", systemImage: "exclamationmark.triangle.fill")
                                .frame(maxWidth: .infinity).foregroundColor(.white).padding(.vertical, 8)
                        }
                    }
                    .disabled(state.isCreatingEmergency || state.isLoading)
                    .listRowBackground(Color.red)
                }

                if state.creationOffline { EmergencyOfflineNoticeSection() }
            }

            // SAMU sempre ao alcance: ligar não depende de internet. Esta tela não tinha
            // nenhum atalho para o 192, nem enquanto aguardava um ajudante.
            SamuCallSection()

            let helpers: [Helper] = Array(state.nearbyHelpers)
            if !helpers.isEmpty {
                Section("Helpers Próximos") {
                    ForEach(helpers.indices, id: \.self) { i in
                        let helper = helpers[i]
                        HStack {
                            Image(systemName: "person.fill").foregroundColor(.accentColor)
                            VStack(alignment: .leading) {
                                Text(helper.name).font(.headline)
                                Text(String(format: "%.1f km", helper.distance))
                                    .font(.caption).foregroundColor(.secondary)
                            }
                        }
                    }
                }
            }

            if let error = state.error, !state.creationOffline {
                Section { Text(error).foregroundColor(.red).font(.caption) }
            }
        }
        .navigationTitle("Emergência")
        .navigationBarTitleDisplayMode(.inline)
        // Bloqueia o swipe-back e o botão Voltar enquanto a emergência estiver ativa.
        // Sem isso, o usuário pode voltar à home acidentalmente e perder o countdown.
        .navigationBarBackButtonHidden(state.hasActiveEmergency)
        .toolbar {
            if state.hasActiveEmergency {
                ToolbarItem(placement: .navigationBarLeading) {
                    Button {
                        // O único jeito de sair é cancelar a emergência (botão na lista)
                        // ou aguardar o match/expiração. Exibe alerta explicativo.
                        showCancelAlert = true
                    } label: {
                        Image(systemName: "chevron.left")
                    }
                    .accessibilityLabel("Voltar")
                    .accessibilityHint("Para sair, cancele o pedido de ajuda ou aguarde o fim do prazo")
                }
            }
        }
        .alert("Localização necessária", isPresented: $showLocationDeniedAlert) {
            Button("OK", role: .cancel) {}
            Button("Configurações") {
                if let url = URL(string: UIApplication.openSettingsURLString) {
                    UIApplication.shared.open(url)
                }
            }
        } message: {
            Text("Para solicitar ajuda, permita o acesso à localização em Ajustes > Privacidade > Serviços de Localização.")
        }
        .alert("Voltar cancela a emergência?", isPresented: $showCancelAlert) {
            Button("Ficar no countdown", role: .cancel) {}
            Button("Cancelar Emergência", role: .destructive) {
                guard !isCancelling else { return }
                isCancelling = true
                countdownTimer?.invalidate()
                countdownTimer = nil
                statusListener?.remove()
                statusListener = nil
                if let eid = container.emergency.state?.emergencyId as? String {
                    cancelEmergencyNative(emergencyId: eid)
                }
            }
        } message: {
            Text("Se voltar agora, sua solicitação de ajuda será cancelada.")
        }
        .onAppear {
            FileLogger.shared.write(level: "INFO", tag: "EmergencyView", message: "appeared hasActiveEmergency=\(state.hasActiveEmergency) isHelperMode=\(state.isHelperMode)")
            guard state.hasActiveEmergency, !chatNavigated else { return }
            guard let ms = state.emergencyExpiresAt?.int64Value, ms > 0 else { return }
            let expiry = Date(timeIntervalSince1970: Double(ms) / 1000)
            // Reinicia o countdown se o timer foi destruído pelo onDisappear temporário
            // e o estado já está estável (não virão mais objectWillChange para recriá-lo)
            if countdownTimer == nil && expiry > Date() {
                startCountdown(expiresAt: ms)
            }
            // Auto-cancela se a emergência expirou enquanto a view estava fora de tela
            guard expiry <= Date(),
                  let eid = state.emergencyId as? String,
                  eid == lastEmergencyId else { return }
            FileLogger.shared.write(level: "INFO", tag: "EmergencyView", message: "onAppear: emergency already expired — auto cancel")
            guard !isCancelling else { return }
            isCancelling = true
            cancelEmergencyNative(emergencyId: eid)
        }
        .onDisappear {
            // NÃO remove o statusListener aqui.
            // Se outra view for empurrada sobre EmergencyView (ex: EmergencyResponseView
            // do in-app alert), onDisappear dispara mas a view ainda está na stack.
            // Remover o listener aqui impede detectar o match enquanto não visível.
            // O @State preserva o listener enquanto a view está na NavigationStack.
            // A limpeza explícita acontece no botão cancelar e após chatNavigated=true.
            countdownTimer?.invalidate()
            countdownTimer = nil
        }
        .onReceive(container.emergency.$state) { newState in
            guard let s = newState else { return }
            if !s.hasActiveEmergency {
                chatNavigated = false
                return
            }
            guard let eid = s.emergencyId else { return }
            // Nova emergência detectada — reseta todo o estado local
            if eid != lastEmergencyId {
                lastEmergencyId = eid
                chatNavigated = false
                isCancelling = false
                countdownTimer?.invalidate()
                countdownTimer = nil
                statusListener?.remove()
                statusListener = nil
                // O acompanhamento pós-crise não depende mais de chaves locais: a Home lê os
                // pedidos sem resposta direto do emergency_requests (ver PostCrisisCardView).
            }
            guard !chatNavigated else { return }
            if statusListener == nil {
                FileLogger.shared.write(level: "INFO", tag: "EmergencyView", message: "emergency confirmed by server emergencyId=\(eid)")
                startStatusObserver(emergencyId: eid)
            }
            let expiresAt = s.emergencyExpiresAt?.int64Value ?? 0
            if expiresAt > 0 {
                startCountdown(expiresAt: expiresAt)
            } else {
                // Fallback: campo ausente ou tipo incompatível — inicia countdown local de 3 min
                FileLogger.shared.write(level: "WARN", tag: "EmergencyView", message: "emergencyExpiresAt nil/zero — usando fallback local emergencyId=\(eid)")
                startCountdown(expiresAt: nil)
            }
        }
    }
}

// MARK: - Analytics Helpers

extension EmergencyView {
    private func updateSeverity(emergencyId: String, severity: String) {
        Firestore.firestore().collection("emergency_requests").document(emergencyId)
            .updateData(["severity": severity])
    }
}

// MARK: - SeverityChipView

/// Pedido de ajuda não confirmado pelo servidor (sem conexão): orienta a ligar 192.
private struct EmergencyOfflineNoticeSection: View {
    var body: some View {
        Section {
            VStack(alignment: .leading, spacing: 6) {
                Text("Sem conexão: seu pedido de ajuda não foi enviado")
                    .font(.headline)
                Text("Se estiver em crise, ligue 192 agora. Quando a internet voltar, você pode pedir ajuda de novo.")
                    .font(.subheadline)
            }
            .foregroundColor(.red)
            .padding(.vertical, 4)
        }
    }
}

private struct SamuCallSection: View {
    var body: some View {
        Section {
            Button {
                if let url = URL(string: "tel://192") { UIApplication.shared.open(url) }
            } label: {
                Label("Ligar SAMU 192", systemImage: "phone.fill")
                    .frame(maxWidth: .infinity)
            }
        }
    }
}

private struct SeverityChipView: View {
    let emoji: String
    let label: String
    let value: String
    let selected: String?
    let onSelect: () -> Void

    init(_ emoji: String, _ label: String, _ value: String, _ selected: String?, _ onSelect: @escaping () -> Void) {
        self.emoji = emoji; self.label = label; self.value = value
        self.selected = selected; self.onSelect = onSelect
    }

    var isSelected: Bool { selected == value }

    var body: some View {
        Button(action: onSelect) {
            HStack(spacing: 6) {
                Text(emoji).font(.title3)
                Text(label).font(.subheadline).fontWeight(isSelected ? .bold : .regular)
                    .lineLimit(1)
                    .minimumScaleFactor(0.8)
            }
            .frame(maxWidth: .infinity)
            .padding(.horizontal, 8)
            .padding(.vertical, 14)
            .background(
                RoundedRectangle(cornerRadius: 16)
                    .fill(isSelected ? Color.red.opacity(0.18) : Color(.systemGray6))
                    .overlay(
                        RoundedRectangle(cornerRadius: 16)
                            .stroke(isSelected ? Color.red : Color.secondary.opacity(0.4),
                                    lineWidth: isSelected ? 1.5 : 0.5)
                    )
            )
            .foregroundColor(.primary)
        }
        .buttonStyle(.plain)
    }
}
