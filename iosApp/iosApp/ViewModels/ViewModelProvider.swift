import Foundation
import shared
import FirebaseAuth
import FirebaseFirestore
import Combine

// MARK: - AuthViewModelWrapper
class AuthViewModelWrapper: ObservableObject {
    private let viewModel: AuthViewModel?
    @Published var state: AuthState?
    private var observer: StateFlowObserver<AuthState>?
    private var cancellable: AnyCancellable?

    init(_ viewModel: AuthViewModel) {
        self.viewModel = viewModel
        let obs = StateFlowObserver<AuthState>(viewModel.state)
        self.observer = obs
        self.state = obs.value
        self.cancellable = obs.$value
            .receive(on: DispatchQueue.main)
            .sink { [weak self] newState in self?.state = newState }
    }

    static func empty() -> AuthViewModelWrapper { AuthViewModelWrapper() }
    private init() { self.viewModel = nil }

    var vm: AuthViewModel? { viewModel }

    func signOutSwift() {
        // Apaga o fcmToken (e o sessionId) do perfil ANTES de deslogar — a escrita precisa
        // da sessão ativa para passar nas regras. Sem isso, este aparelho seguia recebendo
        // as notificações da conta depois do logout. Best-effort: desloga mesmo sem rede,
        // no máximo 3 s depois (o servidor também remove tokens repetidos entre contas).
        guard let uid = FirebaseAuth.Auth.auth().currentUser?.uid else {
            try? FirebaseAuth.Auth.auth().signOut()
            return
        }
        var didSignOut = false
        let finish = {
            guard !didSignOut else { return }
            didSignOut = true
            try? FirebaseAuth.Auth.auth().signOut()
        }
        Firestore.firestore().collection("users").document(uid).updateData([
            "fcmToken": FieldValue.delete(),
            "sessionId": ""
        ]) { _ in DispatchQueue.main.async(execute: finish) }
        DispatchQueue.main.asyncAfter(deadline: .now() + 3, execute: finish)
    }
}

// MARK: - EmergencyViewModelWrapper
class EmergencyViewModelWrapper: ObservableObject {
    private let viewModel: EmergencyViewModel?
    @Published var state: EmergencyState?
    private var observer: StateFlowObserver<EmergencyState>?
    private var cancellable: AnyCancellable?

    init(_ viewModel: EmergencyViewModel) {
        self.viewModel = viewModel
        let obs = StateFlowObserver<EmergencyState>(viewModel.state)
        self.observer = obs
        self.state = obs.value
        self.cancellable = obs.$value
            .receive(on: DispatchQueue.main)
            .sink { [weak self] newState in self?.state = newState }
    }

    static func empty() -> EmergencyViewModelWrapper { EmergencyViewModelWrapper() }
    private init() { self.viewModel = nil }

    var vm: EmergencyViewModel? { viewModel }

    func freezeSwift() {
        // 1. Cancela os coroutines KMM PRIMEIRO — sem isso, um evento Firestore em voo
        //    ainda tenta executar _state.update após o logout → SIGABRT (build 299 e 300)
        viewModel?.cancelAllObservations()
        // 2. Para a pipeline Combine — não mais atualizações no @Published state
        cancellable?.cancel()
        cancellable = nil
        // 3. Remove a referência ao StateFlowObserver — libera a coleta do KMM StateFlow
        observer = nil
        // 4. Reseta o estado local do ViewModel
        viewModel?.onClearEmergencyState()
    }

    /// Atualiza isHelperMode no shared ViewModel.
    /// Antes estava vazio — o toggle nunca refletia o estado correto no iOS.
    func setHelperMode(_ enabled: Bool) {
        viewModel?.onToggleHelperMode(enable: enabled)
    }

    /// Limpa o estado de emergência local. Garante que hasActiveEmergency e
    /// isHelperMode fiquem false para evitar botão "Ativa" preso.
    func clearEmergencyStateSwift(cancelledId: String? = nil) {
        viewModel?.onClearEmergencyState()
        viewModel?.onToggleHelperMode(enable: false) // garante helper mode limpo
    }
}

// MARK: - HistoryViewModelWrapper
class HistoryViewModelWrapper: ObservableObject {
    private let viewModel: HistoryViewModel?
    @Published var state: HistoryState?
    private var observer: StateFlowObserver<HistoryState>?
    private var cancellable: AnyCancellable?
    private var authHandle: AuthStateDidChangeListenerHandle?

    init(_ viewModel: HistoryViewModel) {
        self.viewModel = viewModel
        let obs = StateFlowObserver<HistoryState>(viewModel.state)
        self.observer = obs
        self.state = obs.value
        self.cancellable = obs.$value
            .receive(on: DispatchQueue.main)
            .sink { [weak self] newState in self?.state = newState }

        // HistoryViewModel.init { loadHistory() } executa antes do Firebase Auth
        // restaurar currentUser → "Usuário não autenticado". Listener faz retry
        // no momento correto, sem depender do timing do TabBar ou onAppear.
        authHandle = Auth.auth().addStateDidChangeListener { [weak self] _, user in
            guard user != nil, self?.state?.history.isEmpty == true else { return }
            FileLogger.shared.write(level: "INFO", tag: "HistoryViewModelWrapper",
                message: "authStateDidChange: user disponível, recarregando histórico")
            self?.viewModel?.loadHistory()
        }
    }

    deinit {
        if let handle = authHandle {
            Auth.auth().removeStateDidChangeListener(handle)
        }
    }

    static func empty() -> HistoryViewModelWrapper { HistoryViewModelWrapper() }
    private init() { self.viewModel = nil }

    var vm: HistoryViewModel? { viewModel }

    func freeze() {
        cancellable?.cancel()
        cancellable = nil
        observer = nil
        if let handle = authHandle {
            Auth.auth().removeStateDidChangeListener(handle)
            authHandle = nil
        }
    }
}

// MARK: - ProfileViewModelWrapper
class ProfileViewModelWrapper: ObservableObject {
    private let viewModel: ProfileViewModel?
    @Published var state: ProfileState?
    private var observer: StateFlowObserver<ProfileState>?
    private var cancellable: AnyCancellable?
    // Handle do listener de Auth — removido em deinit para evitar leak
    private var authHandle: AuthStateDidChangeListenerHandle?

    init(_ viewModel: ProfileViewModel) {
        self.viewModel = viewModel
        let obs = StateFlowObserver<ProfileState>(viewModel.state)
        self.observer = obs
        self.state = obs.value
        self.cancellable = obs.$value
            .receive(on: DispatchQueue.main)
            .sink { [weak self] newState in self?.state = newState }

        // Fix: ProfileViewModel.init { loadProfile() } executa no boot, antes do
        // Firebase Auth iOS restaurar o currentUser persistido em disco (~15s de gap).
        // O ProfileView é uma tab do TabBar → onAppear também dispara antes do Auth.
        // Solução: listener de Auth que recarrega o perfil quando o user fica disponível.
        authHandle = Auth.auth().addStateDidChangeListener { [weak self] _, user in
            guard user != nil, self?.state?.profile == nil else { return }
            FileLogger.shared.write(level: "INFO", tag: "ProfileViewModelWrapper",
                message: "authStateDidChange: user disponível, recarregando perfil")
            self?.viewModel?.loadProfile()
        }
    }

    deinit {
        if let handle = authHandle {
            Auth.auth().removeStateDidChangeListener(handle)
        }
    }

    static func empty() -> ProfileViewModelWrapper { ProfileViewModelWrapper() }
    private init() { self.viewModel = nil }

    var vm: ProfileViewModel? { viewModel }
    func freeze() {
        cancellable?.cancel()
        cancellable = nil
        observer = nil
        if let handle = authHandle {
            Auth.auth().removeStateDidChangeListener(handle)
            authHandle = nil
        }
    }
}

// MARK: - RiskViewModelWrapper
class RiskViewModelWrapper: ObservableObject {
    private let viewModel: RiskViewModel?
    @Published var state: RiskState?
    private var observer: StateFlowObserver<RiskState>?
    private var cancellable: AnyCancellable?

    init(_ viewModel: RiskViewModel) {
        self.viewModel = viewModel
        let obs = StateFlowObserver<RiskState>(viewModel.state)
        self.observer = obs
        self.state = obs.value
        self.cancellable = obs.$value
            .receive(on: DispatchQueue.main)
            .sink { [weak self] newState in self?.state = newState }
    }

    static func empty() -> RiskViewModelWrapper { RiskViewModelWrapper() }
    private init() { self.viewModel = nil }

    func loadRiskScore(latitude: Double, longitude: Double, crises7d: Int32 = -1, crises30d: Int32 = -1) {
        viewModel?.loadRiskScore(latitude: latitude, longitude: longitude, crises7d: crises7d, crises30d: crises30d)
    }

    func freeze() {
        cancellable?.cancel()
        cancellable = nil
        observer = nil
    }
}

// MARK: - CheckInViewModelWrapper
struct EveningCheckInAnswers {
    let selfCareGood: Bool
    let rescueInhalerUses: Int32
    let daytimeBreathingEase: Bool
    let activityAsPlanned: Bool
    var dailyMedication: String? = nil // opcional; a resposta rápida não pergunta
}

class CheckInViewModelWrapper: ObservableObject {
    private let viewModel: CheckInViewModel?
    @Published var state: CheckInState?
    private var observer: StateFlowObserver<CheckInState>?
    private var cancellable: AnyCancellable?

    init(_ viewModel: CheckInViewModel) {
        self.viewModel = viewModel
        let obs = StateFlowObserver<CheckInState>(viewModel.state)
        self.observer = obs
        self.state = obs.value
        self.cancellable = obs.$value
            .receive(on: DispatchQueue.main)
            .sink { [weak self] newState in self?.state = newState }
    }

    static func empty() -> CheckInViewModelWrapper { CheckInViewModelWrapper() }
    private init() { self.viewModel = nil }

    var vm: CheckInViewModel? { viewModel }

    func initialize(type: CheckInType, riskScore: KotlinInt? = nil, aqi: KotlinInt? = nil, temperature: KotlinFloat? = nil, humidity: KotlinFloat? = nil) {
        viewModel?.initialize(type: type, riskScore: riskScore, aqi: aqi, temperature: temperature, humidity: humidity)
    }

    func submitMorning(morningMoodGood: Bool, morningEnergyGood: Bool, nighttimeAwakening: Bool) {
        viewModel?.submitMorningCheckIn(
            morningMoodGood: morningMoodGood, morningEnergyGood: morningEnergyGood,
            nighttimeAwakening: nighttimeAwakening
        )
    }

    func submitEvening(_ answers: EveningCheckInAnswers) {
        viewModel?.submitEveningCheckIn(
            selfCareGood: answers.selfCareGood, rescueInhalerUses: answers.rescueInhalerUses,
            daytimeBreathingEase: answers.daytimeBreathingEase, activityAsPlanned: answers.activityAsPlanned,
            dailyMedication: answers.dailyMedication
        )
    }

    func dismissCriticalCard() {
        viewModel?.dismissCriticalCard()
    }

    func freeze() {
        cancellable?.cancel()
        cancellable = nil
        observer = nil
    }
}

// MARK: - ActViewModelWrapper
class ActViewModelWrapper: ObservableObject {
    private let viewModel: ActViewModel?
    @Published var state: ActState?
    private var observer: StateFlowObserver<ActState>?
    private var cancellable: AnyCancellable?

    init(_ viewModel: ActViewModel) {
        self.viewModel = viewModel
        let obs = StateFlowObserver<ActState>(viewModel.state)
        self.observer = obs
        self.state = obs.value
        self.cancellable = obs.$value
            .receive(on: DispatchQueue.main)
            .sink { [weak self] newState in self?.state = newState }
    }

    static func empty() -> ActViewModelWrapper { ActViewModelWrapper() }
    private init() { self.viewModel = nil }

    var vm: ActViewModel? { viewModel }

    func loadLatest() { viewModel?.loadLatest() }
    func loadHistory() { viewModel?.loadHistory() }
    func startNewTest() { viewModel?.startNewTest() }
    func clearError() { viewModel?.clearError() }

    /// `answers`: as 5 respostas do ACT na ordem P1–P5 (1 a 5 cada).
    func submitTest(answers: [Int32], oralSteroidCourse4w: Bool, emergencyVisit4w: Bool) {
        guard answers.count == 5 else { return }
        viewModel?.submitTest(
            activityImpairment: answers[0], shortnessOfBreath: answers[1],
            nighttimeSymptoms: answers[2], rescueMedicationUse: answers[3],
            selfRatedControl: answers[4],
            oralSteroidCourse4w: oralSteroidCourse4w, emergencyVisit4w: emergencyVisit4w
        )
    }

    func freeze() {
        cancellable?.cancel()
        cancellable = nil
        observer = nil
    }
}

// MARK: - ViewModelProvider
class ViewModelProvider {
    static let shared = ViewModelProvider()

    func getRiskViewModel() -> RiskViewModel? { safeGetRiskViewModel() }
    func getLoginViewModel() -> LoginViewModel? { safeGetLoginViewModel() }
    func getAuthViewModel() -> AuthViewModel? { safeGetAuthViewModel() }
    func getEmergencyViewModel() -> EmergencyViewModel? { safeGetEmergencyViewModel() }
    func getProfileViewModel() -> ProfileViewModel? { safeGetProfileViewModel() }
    func getHistoryViewModel() -> HistoryViewModel? { safeGetHistoryViewModel() }
    func getCheckInViewModel() -> CheckInViewModel? { safeGetCheckInViewModel() }
    func getActViewModel() -> ActViewModel? { safeGetActViewModel() }


    func getChatViewModel(emergencyId: String) -> ChatViewModel? {
        guard safeGetAuthViewModel() != nil else {
            FileLogger.shared.write(level: "ERROR", tag: "ViewModelProvider", message: "getChatViewModel: Koin não disponível")
            return nil
        }
        do {
            let chatRepo = try KoinHelperKt.getKoin().get(qualifier: nil, parameters: nil) as? ChatRepository
            let authRepo = try KoinHelperKt.getKoin().get(qualifier: nil, parameters: nil) as? AuthRepository
            let emergencyRepo = try KoinHelperKt.getKoin().get(qualifier: nil, parameters: nil) as? EmergencyRepository
            let reviewRepo = try KoinHelperKt.getKoin().get(qualifier: nil, parameters: nil) as? ReviewRepository
            let locationRepo = try KoinHelperKt.getKoin().get(qualifier: nil, parameters: nil) as? LocationRepository
            guard let cr = chatRepo, let ar = authRepo, let er = emergencyRepo, let rr = reviewRepo, let lr = locationRepo else {
                FileLogger.shared.write(level: "ERROR", tag: "ViewModelProvider", message: "getChatViewModel: cast repos falhou")
                return nil
            }
            return ChatViewModel(emergencyId: emergencyId, chatRepository: cr, authRepository: ar, emergencyRepository: er, reviewRepository: rr, locationRepository: lr)
        } catch {
            FileLogger.shared.write(level: "ERROR", tag: "ViewModelProvider", message: "getChatViewModel: \(error.localizedDescription)")
            return nil
        }
    }
}

