import SwiftUI
import shared

/// Acompanhamento pós-crise como card na Home (substitui os dois `.alert`).
///
/// Por que card e não alerta: um alerta do sistema cobre a Home e deixa o botão
/// "Solicitar Ajuda" fora de alcance; o card nunca bloqueia o SOS. Também elimina o
/// atraso de 0,4 s que existia para encadear dois alertas.
///
/// Fluxo (espelha PostCrisisCard.kt no Android):
///  1. Pergunta, um pedido por vez (mais recente primeiro): precisou de pronto-socorro/UPA
///     ou de internação? Sim / Não / Prefiro não dizer.
///  2. Depois do último pedido da fila, a orientação muda conforme as respostas:
///     algum "Sim" → revisão médica em poucos dias + relatório; só "Não" → ACT (ou
///     relatório, se o ACT está em dia). Só "Prefiro não dizer" → o card some.
///  3. Lista de espera de especialistas parceiros, com consentimento explícito de contato.
struct PostCrisisCardView: View {
    let pending: [PendingPostCrisis]
    let actDue: Bool
    let onAnswer: (_ emergencyId: String, _ visited: Bool) -> Void
    let onDecline: (_ emergencyId: String) -> Void
    let onJoinWaitlist: (_ emergencyId: String?) -> Void
    let onOpenAct: () -> Void
    let onOpenReport: () -> Void
    /// Chamado ao entrar na etapa 2 — a Home mantém o card visível mesmo com a fila vazia.
    let onFollowUpOpen: () -> Void
    let onClose: () -> Void

    private enum Phase { case question, followUp, dismissed }
    private enum WaitlistStep { case idle, consent, done }

    @State private var phase: Phase = .question
    @State private var anyAnswered = false
    @State private var anyVisited = false
    @State private var lastAnsweredId: String? = nil
    @State private var waitlistStep: WaitlistStep = .idle

    var body: some View {
        Group {
            switch phase {
            case .question:
                if let current = pending.first {
                    questionCard(current)
                }
            case .followUp:
                followUpCard
            case .dismissed:
                EmptyView()
            }
        }
        // Um pedido novo entrou na fila depois que o card foi fechado: recomeça o fluxo.
        .onChange(of: pending.first?.emergencyId) { newId in
            guard newId != nil, phase == .dismissed else { return }
            phase = .question
            anyAnswered = false
            anyVisited = false
            lastAnsweredId = nil
            waitlistStep = .idle
        }
    }

    // MARK: - Etapa 1

    private func questionCard(_ current: PendingPostCrisis) -> some View {
        VStack(alignment: .leading, spacing: 10) {
            Text("Sobre seu pedido de ajuda")
                .font(.headline)
                .foregroundColor(.afiOnSecondaryContainer)
            Text(Self.requestLabel(current.requestedAt))
                .font(.caption)
                .foregroundColor(.afiOnSecondaryContainer.opacity(0.75))
            Text("Depois desse pedido, você precisou de pronto-socorro/UPA ou de internação?")
                .font(.subheadline)
                .foregroundColor(.afiOnSecondaryContainer)
                .fixedSize(horizontal: false, vertical: true)

            // Pergunta de pesquisa: as três opções têm o mesmo peso visual de propósito.
            HStack(spacing: 8) {
                answerButton("Sim") { answer(current, visited: true) }
                answerButton("Não") { answer(current, visited: false) }
            }
            answerButton("Prefiro não dizer") { decline(current) }

            let remaining = pending.count - 1
            if remaining > 0 {
                Text(remaining == 1 ? "Mais 1 pedido recente sem resposta"
                                    : "Mais \(remaining) pedidos recentes sem resposta")
                    .font(.caption2)
                    .foregroundColor(.afiOnSecondaryContainer.opacity(0.75))
            }
        }
        .padding(16)
        .frame(maxWidth: .infinity, alignment: .leading)
        .background(Color.afiSecondaryContainer)
        .clipShape(RoundedRectangle(cornerRadius: 16))
    }

    private func answerButton(_ title: String, action: @escaping () -> Void) -> some View {
        Button(action: action) {
            Text(title)
                .font(.subheadline.weight(.semibold))
                .frame(maxWidth: .infinity)
                .padding(.vertical, 10)
                .foregroundColor(.afiPrimary)
                .background(
                    RoundedRectangle(cornerRadius: 10)
                        .stroke(Color.afiPrimary, lineWidth: 1)
                )
        }
        .buttonStyle(.plain)
    }

    private func answer(_ current: PendingPostCrisis, visited: Bool) {
        anyAnswered = true
        anyVisited = anyVisited || visited
        lastAnsweredId = current.emergencyId
        if pending.count == 1 {
            phase = .followUp
            onFollowUpOpen()
        }
        onAnswer(current.emergencyId, visited)
    }

    private func decline(_ current: PendingPostCrisis) {
        if pending.count == 1 {
            phase = anyAnswered ? .followUp : .dismissed
            if anyAnswered { onFollowUpOpen() }
        }
        onDecline(current.emergencyId)
    }

    // MARK: - Etapa 2

    private var followUpCard: some View {
        let visited = anyVisited
        // Ação principal: relatório para quem foi ao PS (revisão em poucos dias) ou quando o
        // ACT está em dia; senão, o ACT.
        let reportFirst = visited || !actDue
        let fg: Color = visited ? .afiOnErrorContainer : .afiOnSecondaryContainer
        return VStack(alignment: .leading, spacing: 12) {
            HStack(spacing: 10) {
                Image(systemName: visited ? "cross.case.fill" : "checklist")
                Text(visited ? "Uma ida ao pronto-socorro pede revisão médica"
                             : "Que bom que não precisou de pronto-socorro")
                    .font(.headline)
                    .fixedSize(horizontal: false, vertical: true)
            }
            .foregroundColor(fg)

            Text(visited
                 ? "Depois de uma crise que precisou de pronto-socorro ou internação, o ideal é passar por uma consulta de revisão nos próximos dias. Leve o seu relatório do Afilaxy. No SUS, comece pela sua UBS: ela pode encaminhar para pneumologia."
                 : actDue
                    ? "Mesmo assim, toda crise é um sinal. O Teste de Controle da Asma mostra em 1 minuto se o seu tratamento pode precisar de ajuste."
                    : "Mesmo assim, toda crise é um sinal. Seu Teste de Controle da Asma está em dia: leve o relatório do Afilaxy na próxima consulta para o médico acompanhar suas crises.")
                .font(.subheadline)
                .foregroundColor(fg)
                .fixedSize(horizontal: false, vertical: true)

            Button(action: reportFirst ? onOpenReport : onOpenAct) {
                Label(reportFirst ? "Gerar relatório para o médico" : "Fazer o Teste de Controle da Asma",
                      systemImage: reportFirst ? "doc.text" : "checklist")
                    .font(.subheadline.weight(.semibold))
                    .frame(maxWidth: .infinity)
                    .padding(.vertical, 12)
                    .foregroundColor(.white)
                    .background(Color.afiPrimary)
                    .clipShape(RoundedRectangle(cornerRadius: 12))
            }
            .buttonStyle(.plain)

            Button(action: reportFirst ? onOpenAct : onOpenReport) {
                Text(reportFirst ? "Fazer o Teste de Controle da Asma" : "Gerar relatório para o médico")
                    .font(.subheadline.weight(.semibold))
                    .frame(maxWidth: .infinity)
                    .padding(.vertical, 12)
                    .foregroundColor(.afiPrimary)
                    .background(RoundedRectangle(cornerRadius: 12).stroke(Color.afiPrimary, lineWidth: 1))
            }
            .buttonStyle(.plain)

            Divider()
            waitlistSection(fg: fg)

            HStack {
                Spacer()
                Button("Fechar") {
                    phase = .dismissed
                    onClose()
                }
                .font(.subheadline)
                .foregroundColor(.afiPrimary)
            }
        }
        .padding(16)
        .frame(maxWidth: .infinity, alignment: .leading)
        .background(visited ? Color.afiErrorContainer : Color.afiSecondaryContainer)
        .clipShape(RoundedRectangle(cornerRadius: 16))
    }

    @ViewBuilder
    private func waitlistSection(fg: Color) -> some View {
        VStack(alignment: .leading, spacing: 6) {
            Label("Especialistas parceiros", systemImage: "stethoscope")
                .font(.subheadline.bold())
                .foregroundColor(fg)
            switch waitlistStep {
            case .idle:
                Text("Ainda estamos formando uma rede de pneumologistas parceiros. Quer receber um aviso quando ela estiver disponível?")
                    .font(.caption)
                    .foregroundColor(fg)
                    .fixedSize(horizontal: false, vertical: true)
                Button("Quero receber aviso") { waitlistStep = .consent }
                    .font(.subheadline.weight(.semibold))
                    .foregroundColor(.afiPrimary)
            case .consent:
                Text("Ao confirmar, você autoriza a equipe Afilaxy a entrar em contato pelo e-mail da sua conta sobre consultas com especialistas. Você pode retirar essa autorização quando quiser escrevendo para afilaxy@gmail.com.")
                    .font(.caption)
                    .foregroundColor(fg)
                    .fixedSize(horizontal: false, vertical: true)
                HStack(spacing: 16) {
                    Button("Confirmar") {
                        onJoinWaitlist(lastAnsweredId)
                        waitlistStep = .done
                    }
                    .font(.subheadline.weight(.semibold))
                    .foregroundColor(.afiPrimary)
                    Button("Cancelar") { waitlistStep = .idle }
                        .font(.subheadline)
                        .foregroundColor(.secondary)
                }
            case .done:
                Text("Pronto! Vamos avisar você por e-mail quando houver especialistas parceiros.")
                    .font(.caption.weight(.semibold))
                    .foregroundColor(fg)
                    .fixedSize(horizontal: false, vertical: true)
            }
        }
    }

    // MARK: - Data do pedido

    /// "Pedido de hoje às 07:12", "de ontem às 22:40" ou "de terça às 07:12".
    static func requestLabel(_ requestedAtMs: Int64) -> String {
        let date = Date(timeIntervalSince1970: TimeInterval(requestedAtMs) / 1000)
        let locale = Locale(identifier: "pt_BR")
        let timeFormatter = DateFormatter()
        timeFormatter.locale = locale
        timeFormatter.dateFormat = "HH:mm"
        let time = timeFormatter.string(from: date)
        let calendar = Calendar.current
        let day: String
        if calendar.isDateInToday(date) {
            day = "hoje"
        } else if calendar.isDateInYesterday(date) {
            day = "ontem"
        } else {
            let dayFormatter = DateFormatter()
            dayFormatter.locale = locale
            dayFormatter.dateFormat = "EEEE"
            day = dayFormatter.string(from: date).components(separatedBy: "-").first ?? ""
        }
        return "Pedido de \(day) às \(time)"
    }
}
