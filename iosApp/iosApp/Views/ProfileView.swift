import SwiftUI
import shared
import FirebaseAuth

struct ProfileView: View {
    @EnvironmentObject var container: AppContainer
    @AppStorage("theme_preference") private var themePreference: String = "system"
    @State private var showEditSheet = false
    @State private var name = ""
    @State private var phone = ""
    @State private var allergies = ""
    @State private var healthNotes = ""
    @State private var emergencyName = ""
    @State private var emergencyPhone = ""
    @State private var emergencyRelationship = ""
    @State private var hasGerd = false
    @State private var hasSleepApnea = false
    @State private var hasRhinitis = false
    @State private var hasObesity = false
    @State private var hasFoodAllergy = false
    @State private var hasNsaidAllergy = false
    @State private var hasInhalantAllergy = false
    @State private var hasWheelchair = false
    @State private var hasLowVision = false
    @State private var hasSpecialCondition = false
    // Crises graves (GINA): a data só é renovada quando a pessoa mexe/confirma a
    // contagem, porque ela cobre os 12 meses anteriores à data em que foi informada.
    @State private var severeCount = 0
    @State private var severeTouched = false
    @State private var severeUpdatedAt: Int64 = 0
    @State private var everIcu = false
    @State private var birthYear = "" // só dígitos; "" = não informado
    @State private var sex = ""       // ProfileSex.FEMALE / MALE; "" = não informado
    @State private var stateUf = ""   // sigla da UF; "" = não informado
    @State private var city = ""
    @State private var showPhotoComingSoon = false

    var body: some View {
        let state = container.profile.state
        
        ScrollView {
            LazyVStack(spacing: 16) {
                if state == nil || state!.isLoading {
                    LoadingCard()
                } else if let profile = state?.profile {
                    // Hero Section
                    HeroGradientCard {
                        VStack(spacing: 16) {
                            ZStack(alignment: .bottomTrailing) {
                                Circle()
                                    .fill(Color.white)
                                    .frame(width: 80, height: 80)
                                    .overlay {
                                        Image(systemName: "person.fill")
                                            .font(.system(size: 32))
                                            .foregroundColor(.afiPrimary)
                                    }
                                Button(action: { showPhotoComingSoon = true }) {
                                    Circle()
                                        .fill(Color.white)
                                        .frame(width: 28, height: 28)
                                        .overlay {
                                            Image(systemName: "camera.fill")
                                                .font(.system(size: 13))
                                                .foregroundColor(.afiPrimary)
                                        }
                                        .shadow(color: .black.opacity(0.15), radius: 2, x: 0, y: 1)
                                }
                                .accessibilityLabel("Alterar foto do perfil")
                            }

                            VStack(spacing: 8) {
                                Text(profile.name) // Using name instead of displayName
                                    .font(.title2)
                                    .fontWeight(.bold)
                                    .foregroundColor(.white)
                                
                                if profile.isHealthProfessional {
                                    StatusBadge(text: "Profissional de Saúde", status: .success)
                                }
                                
                                Text(profile.email)
                                    .font(.subheadline)
                                    .foregroundColor(.white.opacity(0.8))
                            }
                        }
                    }

                    
                    agendaDeSaudeSection(profile: profile)
                }

                themeCard

                if let error = state?.error {
                    ErrorCard(message: error)
                }
                
                if let success = state?.successMessage {
                    AfilaxyCard {
                        HStack {
                            Image(systemName: "checkmark.circle.fill")
                                .foregroundColor(.green)
                            Text(success)
                                .foregroundColor(.green)
                        }
                    }
                }
            }
            .padding(.horizontal, 16)
            .padding(.bottom, 100)
        }
        .navigationTitle("Meu Perfil")
        .navigationBarTitleDisplayMode(.inline)
        .onAppear {
            // ProfileViewModel.init() runs before Firebase Auth restores the session on iOS.
            // Force a reload here — auth is always ready when a tab's view appears.
            if container.profile.state?.profile == nil {
                container.profile.vm?.loadProfile()
            }
        }
        .sheet(isPresented: $showEditSheet) {
            EditProfileSheet(
                name: $name, phone: $phone,
                allergies: $allergies, healthNotes: $healthNotes,
                emergencyName: $emergencyName, emergencyPhone: $emergencyPhone,
                emergencyRelationship: $emergencyRelationship,
                hasGerd: $hasGerd, hasSleepApnea: $hasSleepApnea, hasRhinitis: $hasRhinitis,
                hasObesity: $hasObesity,
                hasFoodAllergy: $hasFoodAllergy, hasNsaidAllergy: $hasNsaidAllergy,
                hasInhalantAllergy: $hasInhalantAllergy,
                hasWheelchair: $hasWheelchair, hasLowVision: $hasLowVision,
                hasSpecialCondition: $hasSpecialCondition,
                severeCount: $severeCount, severeTouched: $severeTouched,
                severeUpdatedAt: severeUpdatedAt, everIcu: $everIcu,
                birthYear: $birthYear,
                sex: $sex, stateUf: $stateUf, city: $city,
                onSave: saveProfile
            )
        }
        .alert("Upload de foto em breve", isPresented: $showPhotoComingSoon) {
            Button("OK", role: .cancel) {}
        }
    }

    @ViewBuilder
    private var themeCard: some View {
        AfilaxyCard {
            VStack(alignment: .leading, spacing: 12) {
                HStack(spacing: 8) {
                    Image(systemName: "paintbrush.fill").foregroundColor(.afiPrimary)
                    Text("Aparência").font(.headline).fontWeight(.semibold)
                }
                Divider()
                HStack(spacing: 8) {
                    ForEach([("system", "Sistema"), ("light", "Claro"), ("dark", "Escuro")], id: \.0) { value, label in
                        Button(action: { themePreference = value }) {
                            Text(label)
                                .font(.subheadline)
                                .fontWeight(themePreference == value ? .semibold : .regular)
                                .frame(maxWidth: .infinity)
                                .padding(.vertical, 8)
                                .background(themePreference == value ? Color.afiPrimary : Color(UIColor.secondarySystemBackground))
                                .foregroundColor(themePreference == value ? .white : .primary)
                                .cornerRadius(8)
                        }
                    }
                }
            }
        }
    }

    @ViewBuilder
    private func agendaDeSaudeSection(profile: UserProfile) -> some View {
        AfilaxyCard {
            VStack(alignment: .leading, spacing: 14) {
                // Cabeçalho
                HStack {
                    Image(systemName: "calendar.badge.clock").foregroundColor(.afiPrimary)
                    Text("Meu Perfil").font(.headline).fontWeight(.semibold)
                    Spacer()
                    Button {
                        populateFields(from: profile)
                        showEditSheet = true
                    } label: {
                        Image(systemName: "pencil.circle").font(.title3).foregroundColor(.afiPrimary)
                    }
                    .accessibilityLabel("Editar perfil")
                }
                Divider()
                VStack(spacing: 12) {
                    // Contato + Protocolo lado a lado
                    HStack(spacing: 12) {
                        let contactValue: String = {
                            let name = profile.emergencyContact?.name ?? ""
                            let phone = profile.emergencyContact?.phone ?? ""
                            if !name.isEmpty && !phone.isEmpty { return "\(name)\n\(phone)" }
                            if !name.isEmpty { return name }
                            if !phone.isEmpty { return phone }
                            return "Não informado"
                        }()
                        InfoGridItem(title: "Contato de Emergência", value: contactValue, icon: "phone.fill", accentColor: .afiError)
                        NavigationLink(destination: HelpView()) {
                            InfoGridItem(title: "Protocolo de Crise", value: "Ver passos", icon: "list.clipboard.fill", accentColor: .afiWarning)
                        }.buttonStyle(.plain)
                    }
                    NavigationLink(value: AppRoute.actTest) {
                        InfoGridItem(title: "Teste de Controle da Asma (ACT)", value: "Avalie as últimas 4 semanas", icon: "checklist", accentColor: .afiPrimary)
                    }.buttonStyle(.plain)
                }

                Divider()
                // Ocorrências recentes
                Text("Ocorrências Recentes").font(.subheadline).fontWeight(.semibold).foregroundColor(.secondary)
                let recent = Array((container.history.state?.filteredHistory ?? []).prefix(3))
                if recent.isEmpty {
                    Text("Nenhuma ocorrência registrada").font(.caption).foregroundColor(.secondary).padding(.vertical, 4)
                } else {
                    ForEach(recent, id: \.id) { item in AgendaHistoryRow(item: item) }
                }
                NavigationLink(value: AppRoute.history) {
                    HStack {
                        Image(systemName: "clock.arrow.circlepath").font(.caption)
                        Text("Ver histórico completo").font(.subheadline)
                        Spacer()
                        Image(systemName: "chevron.right").font(.caption)
                    }.foregroundColor(.afiPrimary).padding(.vertical, 2)
                }

                Divider()
                // Configurações: privacidade, exportar dados e excluir conta (LGPD / App Store 5.1.1(v))
                NavigationLink(value: AppRoute.settings) {
                    HStack {
                        Image(systemName: "gearshape.fill").font(.caption)
                        Text("Configurações e privacidade").font(.subheadline)
                        Spacer()
                        Image(systemName: "chevron.right").font(.caption)
                    }.foregroundColor(.afiPrimary).padding(.vertical, 2)
                }
            }
        }
    }

    // Preenche os campos de edição a partir do perfil atual — chamado de forma
    // determinística ao abrir o formulário (não depende de reagir a um evento
    // assíncrono que pode não chegar a tempo, como a atualização pós-salvamento).
    private func populateFields(from profile: UserProfile) {
        name = profile.name; phone = profile.phone
        allergies = profile.healthData?.allergies.joined(separator: ", ") ?? ""
        healthNotes = profile.healthData?.notes ?? ""
        emergencyName = profile.emergencyContact?.name ?? ""
        emergencyPhone = profile.emergencyContact?.phone ?? ""
        emergencyRelationship = profile.emergencyContact?.relationship ?? ""
        hasGerd = profile.healthData?.hasGerd ?? false
        hasSleepApnea = profile.healthData?.hasSleepApnea ?? false
        hasRhinitis = profile.healthData?.hasRhinitis ?? false
        hasObesity = profile.healthData?.hasObesity ?? false
        hasFoodAllergy = profile.healthData?.hasFoodAllergy ?? false
        hasNsaidAllergy = profile.healthData?.hasNsaidAllergy ?? false
        hasInhalantAllergy = profile.healthData?.hasInhalantAllergy ?? false
        hasWheelchair = profile.healthData?.hasWheelchair ?? false
        hasLowVision = profile.healthData?.hasLowVision ?? false
        hasSpecialCondition = profile.healthData?.hasSpecialCondition ?? false
        severeCount = Int(profile.healthData?.severeExacerbations12m ?? 0)
        severeTouched = false
        severeUpdatedAt = profile.healthData?.severeExacerbationsUpdatedAt ?? 0
        everIcu = profile.healthData?.everIcuOrIntubated ?? false
        let year = Int(profile.healthData?.birthYear ?? 0)
        birthYear = year > 0 ? String(year) : ""
        sex = profile.healthData?.sex ?? ""
        stateUf = profile.healthData?.stateUf ?? ""
        city = profile.healthData?.city ?? ""
    }

    private func saveProfile() {
        // Obtém o perfil existente OU constrói um mínimo para contas novas
        // onde o documento Firestore ainda não foi criado (profile == nil).
        let existingProfile = container.profile.state?.profile
        let currentUid = existingProfile?.uid ?? Auth.auth().currentUser?.uid ?? ""
        let currentEmail = existingProfile?.email ?? Auth.auth().currentUser?.email ?? ""

        guard !currentUid.isEmpty else {
            // Sem UID não há como salvar — não deveria ocorrer se o usuário está autenticado
            return
        }

        let updated: UserProfile
        let safeName = name.trimmingCharacters(in: .whitespaces).isEmpty
            ? (existingProfile?.name ?? name)
            : name.trimmingCharacters(in: .whitespaces)

        if let profile = existingProfile {
            updated = profile.doCopy(
                uid: profile.uid, name: safeName, email: profile.email, phone: phone,
                photoUrl: profile.photoUrl,
                healthData: UserHealthData(
                    allergies: split(allergies),
                    medications: profile.healthData?.medications ?? [],
                    conditions: profile.healthData?.conditions ?? [],
                    notes: healthNotes,
                    hasGerd: hasGerd, hasSleepApnea: hasSleepApnea, hasRhinitis: hasRhinitis,
                    hasObesity: hasObesity,
                    hasFoodAllergy: hasFoodAllergy, hasNsaidAllergy: hasNsaidAllergy,
                    hasInhalantAllergy: hasInhalantAllergy,
                    severeExacerbations12m: Int32(severeCount),
                    severeExacerbationsUpdatedAt: severeTouched ? nowMs() : (profile.healthData?.severeExacerbationsUpdatedAt ?? 0),
                    everIcuOrIntubated: everIcu,
                    hasWheelchair: hasWheelchair, hasLowVision: hasLowVision,
                    hasSpecialCondition: hasSpecialCondition,
                    birthYear: Int32(Int(birthYear) ?? 0),
                    sex: sex, stateUf: stateUf, city: city
                ),
                emergencyContact: EmergencyContact(
                    name: emergencyName, phone: emergencyPhone, relationship: emergencyRelationship
                ),
                isHealthProfessional: profile.isHealthProfessional
            )
        } else {
            // Conta nova: cria perfil com os dados preenchidos agora
            updated = UserProfile(
                uid: currentUid,
                name: safeName.isEmpty ? (Auth.auth().currentUser?.displayName ?? "") : safeName,
                email: currentEmail,
                phone: phone,
                photoUrl: nil,
                healthData: UserHealthData(
                    allergies: split(allergies), medications: [], conditions: [], notes: healthNotes,
                    hasGerd: hasGerd, hasSleepApnea: hasSleepApnea, hasRhinitis: hasRhinitis,
                    hasObesity: hasObesity,
                    hasFoodAllergy: hasFoodAllergy, hasNsaidAllergy: hasNsaidAllergy,
                    hasInhalantAllergy: hasInhalantAllergy,
                    severeExacerbations12m: Int32(severeCount),
                    severeExacerbationsUpdatedAt: severeTouched ? nowMs() : 0,
                    everIcuOrIntubated: everIcu,
                    hasWheelchair: hasWheelchair, hasLowVision: hasLowVision,
                    hasSpecialCondition: hasSpecialCondition,
                    birthYear: Int32(Int(birthYear) ?? 0),
                    sex: sex, stateUf: stateUf, city: city
                ),
                emergencyContact: EmergencyContact(
                    name: emergencyName, phone: emergencyPhone, relationship: emergencyRelationship
                ),
                isHealthProfessional: false
            )
        }

        container.profile.vm?.updateProfile(profile: updated)
        showEditSheet = false
    }

    private func nowMs() -> Int64 { Int64(Date().timeIntervalSince1970 * 1000) }

    private func split(_ s: String) -> [String] {
        s.split(separator: ",").map { $0.trimmingCharacters(in: .whitespaces) }.filter { !$0.isEmpty }
    }
}

struct InfoCard: View {
    let title: String
    let items: [(String, String)]
    
    var body: some View {
        AfilaxyCard {
            VStack(alignment: .leading, spacing: 12) {
                Text(title)
                    .font(.subheadline)
                    .fontWeight(.semibold)
                    .foregroundColor(AfilaxyColors.primary)
                
                VStack(alignment: .leading, spacing: 8) {
                    ForEach(items, id: \.0) { item in
                        VStack(alignment: .leading, spacing: 2) {
                            Text(item.0)
                                .font(.caption)
                                .foregroundColor(AfilaxyColors.onSurface.opacity(0.6))
                            Text(item.1)
                                .font(.subheadline)
                                .fontWeight(.medium)
                        }
                    }
                }
            }
        }
    }
}

struct QuickActionRow: View {
    let icon: String
    let title: String
    let subtitle: String
    
    var body: some View {
        HStack {
            Image(systemName: icon)
                .font(.title3)
                .foregroundColor(AfilaxyColors.primary)
                .frame(width: 24)
            
            VStack(alignment: .leading, spacing: 2) {
                Text(title)
                    .font(.subheadline)
                    .fontWeight(.medium)
                Text(subtitle)
                    .font(.caption)
                    .foregroundColor(AfilaxyColors.onSurface.opacity(0.6))
            }
            
            Spacer()
            
            Image(systemName: "chevron.right")
                .font(.caption)
                .foregroundColor(AfilaxyColors.onSurface.opacity(0.4))
        }
        .padding(.vertical, 4)
    }
}

struct EditProfileSheet: View {
    @Binding var name: String
    @Binding var phone: String
    @Binding var allergies: String
    @Binding var healthNotes: String
    @Binding var emergencyName: String
    @Binding var emergencyPhone: String
    @Binding var emergencyRelationship: String
    @Binding var hasGerd: Bool
    @Binding var hasSleepApnea: Bool
    @Binding var hasRhinitis: Bool
    @Binding var hasObesity: Bool
    @Binding var hasFoodAllergy: Bool
    @Binding var hasNsaidAllergy: Bool
    @Binding var hasInhalantAllergy: Bool
    @Binding var hasWheelchair: Bool
    @Binding var hasLowVision: Bool
    @Binding var hasSpecialCondition: Bool
    @Binding var severeCount: Int
    @Binding var severeTouched: Bool
    let severeUpdatedAt: Int64
    @Binding var everIcu: Bool
    @Binding var birthYear: String
    @Binding var sex: String
    @Binding var stateUf: String
    @Binding var city: String
    let onSave: () -> Void

    private var currentYear: Int { Calendar.current.component(.year, from: Date()) }

    /// Opcional: vazio é aceito; preenchido precisa ser um ano possível (regra no shared).
    private var birthYearInvalid: Bool {
        guard !birthYear.isEmpty else { return false }
        return !UserProfileKt.isValidBirthYear(year: Int32(Int(birthYear) ?? 0), currentYear: Int32(currentYear))
    }

    /// Só o ano é conhecido: diferença ≤ 17 garante menos de 18 anos. Avisa, não bloqueia.
    private var isMinor: Bool {
        guard let year = Int(birthYear), !birthYearInvalid else { return false }
        return currentYear - year < 18
    }

    /// Mantém só dígitos, no máximo 4.
    private var birthYearBinding: Binding<String> {
        Binding(get: { birthYear }, set: { newValue in
            birthYear = String(newValue.filter { $0.isASCII && $0.isNumber }.prefix(4))
        })
    }

    private static let dateFormatter: DateFormatter = {
        let f = DateFormatter()
        f.locale = Locale(identifier: "pt_BR")
        f.dateFormat = "dd/MM/yyyy"
        return f
    }()

    /// Mexer na contagem marca como "informado hoje" (ver ProfileView.saveProfile).
    private var severeCountBinding: Binding<Int> {
        Binding(get: { severeCount }, set: { severeCount = $0; severeTouched = true })
    }

    /// Contagem informada há 12 meses ou mais já não cobre o último ano.
    private var severeIsStale: Bool {
        guard severeUpdatedAt > 0, !severeTouched else { return false }
        let nowMs = Int64(Date().timeIntervalSince1970 * 1000)
        return nowMs - severeUpdatedAt >= 365 * 24 * 60 * 60 * 1000
    }

    var body: some View {
        NavigationStack {
            ScrollView {
                VStack(spacing: 12) {
                    EditProfileSection(icon: "person.fill", title: "Informações Pessoais") {
                        FloatingLabelField(label: "Nome completo", text: $name)
                        FloatingLabelField(label: "Telefone", text: $phone, keyboardType: .phonePad)
                        FloatingLabelField(label: "Ano de nascimento (opcional)", text: birthYearBinding,
                                           keyboardType: .numberPad)
                        if birthYearInvalid {
                            Text("Informe um ano entre 1900 e \(String(currentYear))")
                                .font(.caption2)
                                .foregroundColor(.red)
                        }
                        Text("Aparece no seu relatório de saúde, para o médico saber sua idade.")
                            .font(.caption2)
                            .foregroundColor(.secondary)
                        if isMinor {
                            Text("O Afilaxy é destinado, por enquanto, a maiores de 18 anos.")
                                .font(.caption2)
                                .foregroundColor(.red)
                        }
                        DemographicsFields(sex: $sex, stateUf: $stateUf, city: $city)
                    }

                    EditProfileSection(icon: "cross.case.fill", title: "Comorbidades (opcional)") {
                        ProfileInfoBox("Marque as que se aplicam. Usado para calcular seu nível de risco e no seu relatório. Só entra em pesquisa, sem seu nome, se você autorizar.")
                        Toggle("Refluxo / DRGE", isOn: $hasGerd)
                        Toggle("Apneia do sono", isOn: $hasSleepApnea)
                        Toggle("Rinite alérgica", isOn: $hasRhinitis)
                        Toggle("Obesidade", isOn: $hasObesity)
                        Divider()
                        HStack(spacing: 6) {
                            Image(systemName: "lock.fill").font(.caption2).foregroundColor(.secondary)
                            Text("Dados sensíveis protegidos conforme a LGPD")
                                .font(.caption2)
                                .foregroundColor(.secondary)
                        }
                    }

                    // Crises graves (GINA) — corticoide oral ≥3 dias, pronto-socorro/UPA ou
                    // internação nos últimos 12 meses, e UTI/intubação alguma vez. Alimenta o
                    // piso de risco do motor (espelha ProfileScreenNew.kt).
                    EditProfileSection(icon: "cross.fill", title: "Crises graves (opcional)") {
                        ProfileInfoBox("""
                            Crise grave é a que precisou de corticoide em comprimido ou xarope por 3 dias ou mais, \
                            de pronto-socorro/UPA ou de internação. Usado para calcular seu nível de risco e no seu \
                            relatório. Só entra em pesquisa, sem seu nome, se você autorizar.
                            """)
                        Stepper(value: severeCountBinding, in: 0...12) {
                            Text("Crises graves nos últimos 12 meses: " + (severeCount >= 12 ? "12+" : String(severeCount)))
                        }
                        if severeTouched {
                            Text("Será salvo com a data de hoje.")
                                .font(.caption2)
                                .foregroundColor(.secondary)
                        } else if severeIsStale {
                            Text("Informado há mais de 12 meses — atualize o número ou confirme que continua correto.")
                                .font(.caption2)
                                .foregroundColor(.red)
                            Button("Continua correto") { severeTouched = true }
                                .font(.caption)
                        } else if severeUpdatedAt > 0 {
                            Text("Informado em " + Self.dateFormatter.string(from: Date(timeIntervalSince1970: Double(severeUpdatedAt) / 1000)))
                                .font(.caption2)
                                .foregroundColor(.secondary)
                        }
                        Divider()
                        Toggle("Já precisei de UTI ou intubação por crise respiratória (alguma vez)", isOn: $everIcu)
                    }

                    EditProfileSection(icon: "bandage.fill", title: "Alergias (opcional)") {
                        ProfileInfoBox("Marque as que se aplicam. Usado para calcular seu nível de risco e no seu relatório. Só entra em pesquisa, sem seu nome, se você autorizar.")
                        Toggle("Alergia alimentar confirmada", isOn: $hasFoodAllergy)
                        Toggle("Alergia a anti-inflamatórios (AINEs/aspirina)", isOn: $hasNsaidAllergy)
                        Toggle("Alergia a ácaros, pólen, mofo ou pelos de animais", isOn: $hasInhalantAllergy)
                        Divider()
                        FloatingLabelField(label: "Outras alergias (opcional)", text: $allergies)
                        Text("Visível apenas para você no seu perfil pessoal.")
                            .font(.caption)
                            .foregroundColor(.secondary)
                        Divider()
                        HStack(spacing: 6) {
                            Image(systemName: "lock.fill").font(.caption2).foregroundColor(.secondary)
                            Text("Dados sensíveis protegidos conforme a LGPD")
                                .font(.caption2)
                                .foregroundColor(.secondary)
                        }
                    }

                    EditProfileSection(icon: "questionmark.circle.fill", title: "Informações para quem for te ajudar") {
                        ProfileInfoBox("Mostradas só para quem aceitar seu pedido de ajuda numa emergência.")
                        IconToggleRow(icon: "figure.roll", label: "Uso cadeira de rodas", isOn: $hasWheelchair)
                        IconToggleRow(icon: "eye.slash.fill", label: "Baixa visão ou cegueira", isOn: $hasLowVision)
                        IconToggleRow(
                            icon: nil, label: "Outra condição que exija atenção especial",
                            subtitle: "Descreva no campo de detalhes abaixo", isOn: $hasSpecialCondition
                        )
                        FloatingLabelField(label: "Detalhes complementares (opcional)", text: $healthNotes)
                    }

                    EditProfileSection(icon: "person.2.fill", title: "Contato de Emergência") {
                        FloatingLabelField(label: "Nome", text: $emergencyName)
                        FloatingLabelField(label: "Telefone", text: $emergencyPhone, keyboardType: .phonePad)
                        FloatingLabelField(label: "Parentesco (ex: Mãe)", text: $emergencyRelationship)
                    }

                    Button(action: onSave) {
                        HStack {
                            Image(systemName: "checkmark")
                            Text("Salvar Alterações").fontWeight(.bold)
                        }
                        .frame(maxWidth: .infinity)
                        .frame(height: 52)
                        .background(Color.afiPrimary.opacity(birthYearInvalid ? 0.4 : 1))
                        .foregroundColor(.white)
                        .clipShape(RoundedRectangle(cornerRadius: 14))
                    }
                    .disabled(birthYearInvalid)
                    .padding(.top, 4)
                }
                .padding(16)
            }
            .background(Color.afiBackground)
            .navigationTitle("Editar Perfil")
            .navigationBarTitleDisplayMode(.inline)
        }
    }
}

// MARK: - EditProfileSection (card com ícone em badge circular)

/// Sexo, UF e município (opcionais). Igual ao bloco do Android (ProfileScreenNew).
/// Só entram na pesquisa com o consentimento 2026-12 ou posterior.
struct DemographicsFields: View {
    @Binding var sex: String
    @Binding var stateUf: String
    @Binding var city: String

    /// Limita o tamanho do município (MAX_CITY_LENGTH no shared).
    private var cityBinding: Binding<String> {
        Binding(get: { city }, set: { city = String($0.prefix(Int(UserProfileKt.MAX_CITY_LENGTH))) })
    }

    var body: some View {
        VStack(alignment: .leading, spacing: 8) {
            Picker("Sexo (opcional)", selection: $sex) {
                Text("Prefiro não informar").tag("")
                Text("Feminino").tag(ProfileSex.shared.FEMALE)
                Text("Masculino").tag(ProfileSex.shared.MALE)
            }
            .pickerStyle(.menu)
            Picker("UF onde mora (opcional)", selection: $stateUf) {
                Text("Não informar").tag("")
                ForEach(UserProfileKt.BRAZIL_UFS, id: \.self) { uf in
                    Text(uf).tag(uf)
                }
            }
            .pickerStyle(.menu)
            FloatingLabelField(label: "Município onde mora (opcional)", text: cityBinding)
            Text("Usados em pesquisa só se você ativar a opção de pesquisa científica. Nunca aparecem para outros usuários.")
                .font(.caption2)
                .foregroundColor(.secondary)
        }
    }
}

struct EditProfileSection<Content: View>: View {
    let icon: String
    let title: String
    let content: Content

    init(icon: String, title: String, @ViewBuilder content: () -> Content) {
        self.icon = icon
        self.title = title
        self.content = content()
    }

    var body: some View {
        VStack(alignment: .leading, spacing: 10) {
            HStack(spacing: 8) {
                ZStack {
                    Circle().fill(Color.afiPrimary.opacity(0.15))
                    Image(systemName: icon)
                        .font(.system(size: 12, weight: .semibold))
                        .foregroundColor(.afiPrimary)
                }
                .frame(width: 24, height: 24)
                Text(title)
                    .font(.subheadline)
                    .fontWeight(.semibold)
                    .foregroundColor(.afiPrimary)
            }
            Divider()
            VStack(alignment: .leading, spacing: 12) {
                content
            }
        }
        .padding(14)
        .background(Color.afiSurface)
        .cornerRadius(16)
    }
}

// MARK: - FloatingLabelField (label sobe quando focado ou preenchido)

struct FloatingLabelField: View {
    let label: String
    @Binding var text: String
    var keyboardType: UIKeyboardType = .default

    @FocusState private var isFocused: Bool
    private var isFloating: Bool { isFocused || !text.isEmpty }

    var body: some View {
        ZStack(alignment: .leading) {
            RoundedRectangle(cornerRadius: 14)
                .stroke(isFocused ? Color.afiPrimary : Color(.systemGray4), lineWidth: isFocused ? 1.5 : 1)

            TextField("", text: $text)
                .keyboardType(keyboardType)
                .focused($isFocused)
                .padding(.horizontal, 14)
                .padding(.top, isFloating ? 8 : 0)

            Text(label)
                .font(isFloating ? .caption2 : .body)
                .foregroundColor(isFocused ? .afiPrimary : .secondary)
                .padding(.horizontal, isFloating ? 4 : 0)
                .background(isFloating ? Color.afiSurface : Color.clear)
                .padding(.leading, 10)
                .offset(y: isFloating ? -22 : 0)
                .animation(.easeOut(duration: 0.15), value: isFloating)
        }
        .frame(height: 52)
    }
}

// MARK: - ProfileInfoBox (caixa de aviso clara — contexto de uso do dado)

struct ProfileInfoBox: View {
    let text: String

    init(_ text: String) { self.text = text }

    var body: some View {
        Text(text)
            .font(.caption)
            .foregroundColor(.secondary)
            .padding(12)
            .frame(maxWidth: .infinity, alignment: .leading)
            .background(Color.afiPrimary.opacity(0.08))
            .cornerRadius(12)
    }
}

// MARK: - IconToggleRow (toggle com ícone opcional + subtítulo opcional)

struct IconToggleRow: View {
    let icon: String?
    let label: String
    var subtitle: String? = nil
    @Binding var isOn: Bool

    var body: some View {
        Toggle(isOn: $isOn) {
            HStack(spacing: 10) {
                if let icon {
                    ZStack {
                        RoundedRectangle(cornerRadius: 8).fill(Color(.systemGray6))
                        Image(systemName: icon).font(.system(size: 14)).foregroundColor(.secondary)
                    }
                    .frame(width: 28, height: 28)
                }
                VStack(alignment: .leading, spacing: 1) {
                    Text(label).font(.subheadline)
                    if let subtitle {
                        Text(subtitle).font(.caption2).foregroundColor(.secondary)
                    }
                }
            }
        }
    }
}

struct AgendaHistoryRow: View {

    let item: EmergencyHistory

    private var statusInfo: (String, Color) {
        switch item.status {
        case "resolved":  return ("Resolvida", .green)
        case "cancelled": return ("Cancelada", .red)
        case "matched":   return ("Em Atendimento", .orange)
        default:          return (item.status, .secondary)
        }
    }

    private var timeString: String {
        let date = Date(timeIntervalSince1970: TimeInterval(item.timestamp / 1000))
        let f = DateFormatter()
        f.dateFormat = "dd/MM HH:mm"
        return f.string(from: date)
    }

    var body: some View {
        HStack(spacing: 10) {
            Circle().fill(statusInfo.1).frame(width: 8, height: 8)
            VStack(alignment: .leading, spacing: 1) {
                Text(statusInfo.0).font(.caption).fontWeight(.medium).foregroundColor(statusInfo.1)
                Text(timeString).font(.caption2).foregroundColor(.secondary)
            }
            Spacer()
        }
    }
}
