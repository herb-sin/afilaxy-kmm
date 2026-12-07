import SwiftUI

/// Pesquisa de recomendação (NPS) exibida como card na Home, abaixo do "Solicitar Ajuda".
/// Era uma folha (sheet), que cobria o botão de emergência até ser fechada.
struct NpsCardView: View {
    var onSubmit: (Int) -> Void
    var onSkip: () -> Void
    @State private var selected = -1

    var body: some View {
        AfilaxyCard {
            VStack(alignment: .leading, spacing: 12) {
                Text("Você recomendaria o Afilaxy?")
                    .font(.headline)

                VStack(alignment: .leading, spacing: 6) {
                    HStack(spacing: 6) {
                        ForEach(0...5, id: \.self) { i in npsButton(i) }
                    }
                    HStack(spacing: 6) {
                        ForEach(6...10, id: \.self) { i in npsButton(i) }
                    }
                }

                HStack {
                    Text("0 = pouco provável")
                    Spacer()
                    Text("10 = com certeza")
                }
                .font(.caption)
                .foregroundColor(.secondary)

                HStack(spacing: 16) {
                    Spacer()
                    Button("Agora não") { onSkip() }
                        .foregroundColor(.secondary)
                    Button("Enviar") { onSubmit(selected) }
                        .buttonStyle(.borderedProminent)
                        .disabled(selected < 0)
                }
            }
        }
    }

    // Todas as notas com a mesma cor: colorir por faixa (detrator/neutro/promotor) revela a
    // classificação do NPS e puxa a resposta.
    @ViewBuilder
    private func npsButton(_ score: Int) -> some View {
        let isSelected = score == selected
        Button { selected = score } label: {
            Text("\(score)")
                .font(.subheadline).bold()
                .frame(width: 40, height: 40)
                .background(
                    RoundedRectangle(cornerRadius: 8)
                        .fill(isSelected ? Color.accentColor : Color(.secondarySystemFill))
                )
                .foregroundColor(isSelected ? .white : .primary)
        }
        .buttonStyle(.plain)
    }
}
