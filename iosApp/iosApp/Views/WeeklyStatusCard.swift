import SwiftUI

/// Card hero da HomeView com status semanal de saúde baseado em pedidos de emergência.
/// Lê `user_stats/{uid}.weeklyCount[weekKey]` via Firestore (HomeView) e recebe
/// o valor já resolvido via `weeklyCount`.
struct WeeklyStatusCard: View {
    let weeklyCount: Int  // -1 = carregando, 0 = nenhum, 1+
    // Total acumulado de todas as semanas — nunca zera na virada ISO.
    // -1 enquanto carrega (exibe skeleton junto com weeklyCount=-1).
    var totalEmergencies: Int = -1
    /// Ações do alerta de asma possivelmente não controlada (3+ pedidos na semana).
    var onOpenAct: (() -> Void)? = nil
    var onOpenReport: (() -> Void)? = nil
    var onExportLogs: (() -> Void)? = nil
    var onClearLogs: (() -> Void)? = nil

    private var config: StatusConfig { StatusConfig.from(count: weeklyCount) }

    var body: some View {
        ZStack {
            // Background gradient
            LinearGradient(
                colors: config.gradientColors,
                startPoint: .topLeading,
                endPoint: .bottomTrailing
            )
            .clipShape(RoundedRectangle(cornerRadius: 20))

            // Decorative circles
            GeometryReader { geo in
                Circle()
                    .fill(Color.white.opacity(0.06))
                    .frame(width: 140, height: 140)
                    .offset(x: geo.size.width - 60, y: -40)
                Circle()
                    .fill(Color.white.opacity(0.04))
                    .frame(width: 80, height: 80)
                    .offset(x: geo.size.width - 30, y: 60)
            }
            .clipped()

            // Content
            VStack(alignment: .leading, spacing: 16) {
                // Top row
                HStack(alignment: .top) {
                    Image(systemName: config.icon)
                        .font(.title)
                        .foregroundColor(.white)
                        .symbolRenderingMode(.hierarchical)

                    Spacer()

                    // Semana badge
                    Text("Esta semana")
                        .font(.caption2.bold())
                        .foregroundColor(.white.opacity(0.7))
                        .padding(.horizontal, 10)
                        .padding(.vertical, 5)
                        .background(Color.white.opacity(0.15))
                        .clipShape(Capsule())
                }

                // Status message
                if weeklyCount == -1 {
                    // Skeleton loader
                    VStack(alignment: .leading, spacing: 8) {
                        RoundedRectangle(cornerRadius: 4)
                            .fill(Color.white.opacity(0.3))
                            .frame(height: 18)
                            .frame(maxWidth: .infinity)
                        RoundedRectangle(cornerRadius: 4)
                            .fill(Color.white.opacity(0.2))
                            .frame(height: 14)
                            .frame(maxWidth: 200)
                    }
                    .redacted(reason: .placeholder)
                } else {
                    Text(config.headline)
                        .font(.title3.bold())
                        .foregroundColor(.white)
                        .multilineTextAlignment(.leading)
                        .fixedSize(horizontal: false, vertical: true)

                    Text(config.body)
                        .font(.subheadline)
                        .foregroundColor(.white.opacity(0.88))
                        .multilineTextAlignment(.leading)
                        .fixedSize(horizontal: false, vertical: true)
                }

                // Count pill (só se carregou)
                if weeklyCount >= 0 {
                    let total = totalEmergencies >= 0 ? totalEmergencies : weeklyCount
                    let pillText: String = {
                        if total == 0 { return "nenhum pedido ainda" }
                        if total == 1 && weeklyCount == 1 { return "1 pedido · 1 esta semana" }
                        if total == 1 { return "1 pedido no total" }
                        if weeklyCount > 0 { return "\(total) no total · \(weeklyCount) esta semana" }
                        return "\(total) no total"
                    }()
                    HStack(spacing: 6) {
                        Image(systemName: "waveform.path.ecg")
                            .font(.caption2)
                        Text(pillText)
                            .font(.caption.bold())
                    }
                    .foregroundColor(.white.opacity(0.9))
                    .padding(.horizontal, 12)
                    .padding(.vertical, 6)
                    .background(Color.white.opacity(0.18))
                    .clipShape(Capsule())
                }

                // Pelo GINA, sintomas ou uso do resgate mais de 2 vezes por semana já indicam
                // asma não controlada. A partir de 3 pedidos, o card troca o acolhimento por um
                // alerta com ação. Espelha HomeWelcomeCard (HomeScreenNew.kt).
                if weeklyCount >= 3 {
                    VStack(spacing: 8) {
                        if let onOpenAct {
                            Button(action: onOpenAct) {
                                Text("Fazer o Teste de Controle da Asma")
                                    .font(.subheadline.weight(.semibold))
                                    .frame(maxWidth: .infinity)
                                    .padding(.vertical, 11)
                                    .foregroundColor(config.gradientColors.last ?? .red)
                                    .background(Color.white)
                                    .clipShape(RoundedRectangle(cornerRadius: 12))
                            }
                            .buttonStyle(.plain)
                        }
                        if let onOpenReport {
                            Button(action: onOpenReport) {
                                Text("Gerar relatório para o médico")
                                    .font(.subheadline.weight(.semibold))
                                    .frame(maxWidth: .infinity)
                                    .padding(.vertical, 11)
                                    .foregroundColor(.white)
                                    .background(
                                        RoundedRectangle(cornerRadius: 12)
                                            .stroke(Color.white.opacity(0.7), lineWidth: 1)
                                    )
                            }
                            .buttonStyle(.plain)
                        }
                    }
                }
            }
            .padding(20)
        }
        .frame(maxWidth: .infinity)
        .shadow(color: config.shadowColor, radius: 12, x: 0, y: 6)
        .overlay(alignment: .topTrailing) {
            // Botões de log — discretos no canto superior direito, só em debug
            #if DEBUG
            HStack(spacing: 2) {
                if let onClearLogs {
                    Button(action: onClearLogs) {
                        Image(systemName: "trash")
                            .font(.system(size: 12))
                            .foregroundColor(.white.opacity(0.45))
                            .frame(width: 28, height: 28)
                    }
                    .accessibilityLabel("Apagar logs")
                }
                if let onExportLogs {
                    Button(action: onExportLogs) {
                        Image(systemName: "square.and.arrow.up")
                            .font(.system(size: 12))
                            .foregroundColor(.white.opacity(0.55))
                            .frame(width: 28, height: 28)
                    }
                    .accessibilityLabel("Exportar logs")
                }
            }
            .padding(8)
            #endif
        }
    }
}

// MARK: - Status Config

private struct StatusConfig {
    let icon: String
    let gradientColors: [Color]
    let headline: String
    let body: String
    let pillText: String
    let shadowColor: Color

    private static let frequentCrisesBody =
        "Crises frequentes indicam que a asma pode não estar controlada. Vale conversar com um médico sobre o seu tratamento — o teste e o relatório abaixo ajudam nessa conversa."

    static func from(count: Int) -> StatusConfig {
        switch count {
        case -1:
            return StatusConfig(
                icon: "lungs.fill",
                gradientColors: [Color.afiGradientStart, Color.afiGradientEnd],
                headline: "Carregando...",
                body: "",
                pillText: "",
                shadowColor: Color.afiGradientStart.opacity(0.35)
            )
        case 0:
            return StatusConfig(
                icon: "checkmark.seal.fill",
                gradientColors: [Color.afiGradientStart, Color.afiGradientEnd],
                headline: "Essa semana você não precisou de ajuda.",
                body: "Continue assim — cuidar-se no dia a dia faz a diferença.",
                pillText: "0 pedidos esta semana",
                shadowColor: Color.afiGradientStart.opacity(0.35)
            )
        case 1:
            return StatusConfig(
                icon: "exclamationmark.triangle.fill",
                gradientColors: [Color(hex: "#A06000"), Color(hex: "#BF360C")],
                headline: "Você fez 1 pedido de ajuda esta semana.",
                body: "Alguém parou o que estava fazendo para te ajudar, de graça. Que isso te inspire a cuidar de você e da sua comunidade.",
                pillText: "1 pedido esta semana",
                shadowColor: Color(hex: "#A06000").opacity(0.35)
            )
        // A escala só escurece com a contagem (azul → âmbar → laranja → vermelho →
        // vermelho-escuro): mais pedidos nunca podem parecer mais "leves".
        case 2:
            return StatusConfig(
                icon: "heart.circle.fill",
                gradientColors: [Color(hex: "#E65100"), Color(hex: "#BF360C")],
                headline: "2 pedidos de ajuda esta semana.",
                body: "Você não está só. Se as crises estão ficando frequentes, observe o que pode estar desencadeando e mantenha a bombinha por perto.",
                pillText: "2 pedidos esta semana",
                shadowColor: Color(hex: "#E65100").opacity(0.4)
            )
        case 3:
            return StatusConfig(
                icon: "exclamationmark.octagon.fill",
                gradientColors: [Color(hex: "#C62828"), Color(hex: "#8E0000")],
                headline: "Você já pediu ajuda 3 vezes esta semana.",
                body: frequentCrisesBody,
                pillText: "3 pedidos esta semana",
                shadowColor: Color(hex: "#C62828").opacity(0.45)
            )
        default:
            return StatusConfig(
                icon: "exclamationmark.octagon.fill",
                gradientColors: [Color(hex: "#8E0000"), Color(hex: "#3E0000")],
                headline: "Você já pediu ajuda \(count) vezes esta semana.",
                body: frequentCrisesBody,
                pillText: "\(count) pedidos esta semana",
                shadowColor: Color(hex: "#8E0000").opacity(0.5)
            )
        }
    }
}

