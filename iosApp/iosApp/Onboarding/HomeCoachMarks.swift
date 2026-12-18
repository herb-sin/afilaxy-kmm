import SwiftUI

/// Um alvo do tour de boas-vindas: o texto exibido e o id (usado tanto para o
/// ScrollViewReader quanto para casar com os bounds reportados via PreferenceKey).
struct CoachMarkTarget: Identifiable {
    let id: String
    let title: String
    let description: String
}

/// Bounds (em coordenadas globais, da tela) de cada alvo já medido.
/// Chave = CoachMarkTarget.id.
struct CoachMarkBoundsPreferenceKey: PreferenceKey {
    static var defaultValue: [String: CGRect] = [:]
    static func reduce(value: inout [String: CGRect], nextValue: () -> [String: CGRect]) {
        value.merge(nextValue()) { _, new in new }
    }
}

/// Estado do tour de boas-vindas da Home. Como a Home usa `LazyVStack`, um alvo mais abaixo
/// na tela só é medido depois de rolarmos até ele — por isso `advance()` primeiro pede a
/// rolagem (via `pendingScrollID`, observado pela view) e só troca de passo quando o alvo
/// seguinte de fato reportar um tamanho real. Um alvo que nunca existe nesta sessão
/// (ex.: card de check-in fora da janela horária) é pulado automaticamente.
@MainActor
final class HomeCoachMarkState: ObservableObject {
    let targets: [CoachMarkTarget]

    @Published private(set) var currentIndex: Int = 0
    @Published private(set) var isActive: Bool = false
    @Published private(set) var pendingScrollID: String? = nil
    private var bounds: [String: CGRect] = [:]

    init(targets: [CoachMarkTarget]) {
        self.targets = targets
    }

    var currentTarget: CoachMarkTarget? {
        guard isActive, targets.indices.contains(currentIndex) else { return nil }
        return targets[currentIndex]
    }

    var currentBounds: CGRect? {
        currentTarget.flatMap { bounds[$0.id] }
    }

    /// Durante o tour, avisa a tela a cada mudança: o recorte acompanha o alvo se a lista
    /// rolar ou se um card carregar depois e empurrar o alvo. Fora do tour, não redesenha nada.
    func reportBounds(id: String, rect: CGRect) {
        guard bounds[id] != rect else { return }
        if isActive { objectWillChange.send() }
        bounds[id] = rect
    }

    /// Volta ao início, sem medidas. O estado vive no ContentView e sobrevive ao logout: sem
    /// isso, um novo login reaproveitaria o passo e as posições da sessão anterior.
    func reset() {
        dismiss()
        currentIndex = 0
        bounds = [:]
    }

    /// Espera a Home terminar de montar antes de rolar: pedida no mesmo instante em que a tela
    /// aparece, a rolagem não acontecia e o "Solicitar Ajuda" ficava atrás da barra de abas.
    func start() {
        guard !targets.isEmpty else { return }
        isActive = true
        Task {
            try? await Task.sleep(nanoseconds: 500_000_000)
            guard isActive else { return }
            probe(from: 0)
        }
    }

    func dismiss() {
        isActive = false
        pendingScrollID = nil
    }

    /// Avança para o próximo passo, ou encerra o tour se o atual já é o último.
    func advance() {
        guard isActive else { return }
        if currentIndex >= targets.count - 1 {
            dismiss()
        } else {
            probe(from: currentIndex + 1)
        }
    }

    /// Pede rolagem até `index` e, após um curto intervalo (tempo de rolar + medir),
    /// confirma o passo se o alvo existir de verdade; senão tenta o próximo.
    private func probe(from index: Int) {
        var next = index
        pendingScrollID = targets[next].id
        Task {
            try? await Task.sleep(nanoseconds: 350_000_000)
            while next < targets.count {
                let id = targets[next].id
                if let rect = bounds[id], rect.width > 1, rect.height > 1 {
                    currentIndex = next
                    return
                }
                next += 1
                if next < targets.count {
                    pendingScrollID = targets[next].id
                    try? await Task.sleep(nanoseconds: 350_000_000)
                }
            }
            dismiss()
        }
    }
}

/// Anexe a uma view da Home para que ela participe do tour como alvo identificado por [id].
extension View {
    func coachMarkTarget(_ id: String, state: HomeCoachMarkState) -> some View {
        self
            .id(id)
            .background(
                GeometryReader { geo in
                    Color.clear.preference(
                        key: CoachMarkBoundsPreferenceKey.self,
                        value: [id: geo.frame(in: .global)]
                    )
                }
            )
    }
}

/// Véu da tela inteira com um recorte arredondado sobre o alvo (preencher com a regra par-ímpar).
private struct SpotlightShape: Shape {
    let hole: CGRect?

    func path(in rect: CGRect) -> Path {
        var path = Path(rect)
        if let hole {
            path.addRoundedRect(in: hole, cornerSize: CGSize(width: 16, height: 16))
        }
        return path
    }
}

/// Overlay de "spotlight": escurece a tela inteira e destaca o alvo atual, com um balão de
/// texto e navegação (Pular / Próximo/Entendi). Enquanto o alvo ainda não foi medido
/// (rolagem em andamento), mostra apenas o véu escuro, mantendo o passo anterior visível
/// até o próximo estar pronto (ver `HomeCoachMarkState.probe`).
///
/// Fica sobre o TabView (ContentView), e não dentro da Home: de lá o véu não alcançava a barra
/// de status, o botão Sair nem a barra de abas.
struct HomeCoachMarkOverlay: View {
    @ObservedObject var state: HomeCoachMarkState

    private let holePadding: CGFloat = 10
    private let bubbleGap: CGFloat = 12

    var body: some View {
        ZStack {
            if state.isActive {
                veil
                bubble
            }
        }
        .animation(.easeInOut(duration: 0.25), value: state.isActive)
        .animation(.easeInOut(duration: 0.25), value: state.currentIndex)
        // Saiu da Home (ex.: chegou um pedido de ajuda): o tour acaba, não volta depois.
        .onDisappear { state.dismiss() }
    }

    private var veil: some View {
        GeometryReader { screen in
            let shape = SpotlightShape(hole: holeRect(in: screen))
            shape
                .fill(Color.black.opacity(0.72), style: FillStyle(eoFill: true))
                // O recorte deixa o toque passar: "Solicitar Ajuda" funciona durante o tour.
                .contentShape(shape, eoFill: true)
                .onTapGesture { state.advance() }
        }
        .ignoresSafeArea()
        .transition(.opacity)
    }

    /// Balão do lado do alvo com mais espaço, ancorado na borda do recorte: cresce para longe
    /// do alvo e não o cobre, mesmo com letras grandes.
    @ViewBuilder
    private var bubble: some View {
        GeometryReader { screen in
            if let hole = holeRect(in: screen), let step = state.currentTarget {
                let spaceBelow = screen.size.height - hole.maxY
                let isBelow = spaceBelow >= hole.minY

                CoachMarkBubble(
                    index: state.currentIndex,
                    count: state.targets.count,
                    title: step.title,
                    description: step.description,
                    isLastStep: state.currentIndex == state.targets.count - 1,
                    onSkip: { state.dismiss() },
                    onNext: { state.advance() }
                )
                .padding(.horizontal, 20)
                .padding(.top, isBelow ? hole.maxY + bubbleGap : 0)
                .padding(.bottom, isBelow ? 0 : spaceBelow + hole.height + bubbleGap)
                .frame(width: screen.size.width, height: screen.size.height, alignment: isBelow ? .top : .bottom)
            }
        }
        .transition(.opacity)
    }

    /// Recorte em volta do alvo, convertido das coordenadas globais para as de `proxy`.
    private func holeRect(in proxy: GeometryProxy) -> CGRect? {
        guard let target = state.currentBounds else { return nil }
        let origin = proxy.frame(in: .global).origin
        return target
            .offsetBy(dx: -origin.x, dy: -origin.y)
            .insetBy(dx: -holePadding, dy: -holePadding)
    }
}

private struct CoachMarkBubble: View {
    let index: Int
    let count: Int
    let title: String
    let description: String
    let isLastStep: Bool
    let onSkip: () -> Void
    let onNext: () -> Void

    var body: some View {
        VStack(alignment: .leading, spacing: 8) {
            Text("\(index + 1)/\(count)")
                .font(.caption.bold())
                .foregroundColor(AfilaxyColors.primary)
            Text(title)
                .font(.headline)
                .foregroundColor(.primary)
            Text(description)
                .font(.subheadline)
                .foregroundColor(.secondary)
            HStack {
                Button("Pular", action: onSkip)
                    .font(.subheadline)
                Spacer()
                Button(isLastStep ? "Entendi" : "Próximo", action: onNext)
                    .font(.subheadline.bold())
                    .buttonStyle(.borderedProminent)
                    .tint(AfilaxyColors.primary)
            }
        }
        .padding(20)
        .background(Color(.systemBackground))
        .clipShape(RoundedRectangle(cornerRadius: 20))
        .shadow(radius: 12)
        .onTapGesture { /* consome o toque — não avança ao tocar no próprio balão */ }
    }
}
