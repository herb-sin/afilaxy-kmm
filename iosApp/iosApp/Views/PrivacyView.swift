import SwiftUI

struct PrivacyView: View {
    @Environment(\.dismiss) var dismiss
    @State private var showExportData = false

    var body: some View {
        ScrollView {
            VStack(alignment: .leading, spacing: 20) {
                    Text("Política de Privacidade")
                        .font(.title)
                        .fontWeight(.bold)
                    
                    Text("Última atualização: dezembro de 2026\nVersão completa em afilaxy.com/privacidade")
                        .font(.caption)
                        .foregroundColor(.gray)
                    
                    PrivacySection(
                        title: "1. Informações Coletadas",
                        content: "Coletamos nome, email, localização GPS, mensagens de chat e token FCM."
                    )
                    
                    PrivacySection(
                        title: "2. Uso das Informações",
                        content: "Usamos seus dados para conectar você com helpers, enviar notificações e melhorar o serviço."
                    )
                    
                    PrivacySection(
                        title: "3. Localização",
                        content: """
                            Usamos sua localização quando:
                            • Você pede ajuda: o helper que aceitar recebe a localização exata; os demais usuários, \
                            só a aproximada (~100 m), sem seu nome
                            • Você toca no botão de localização do chat: o outro participante recebe sua \
                            localização exata
                            • O Modo Ajudante está ligado, inclusive em segundo plano: guardamos só a posição \
                            aproximada (~100 m)
                            • O app consulta clima e qualidade do ar: enviamos só a posição aproximada (~100 m), \
                            sem identificar você
                            """
                    )
                    
                    PrivacySection(
                        title: "4. Compartilhamento",
                        content: """
                            Compartilhamos dados apenas:
                            • Com o outro participante da emergência, enquanto ela estiver ativa
                            • Localização aproximada com os serviços de clima e qualidade do ar
                            • Com autoridades, se legalmente exigido
                            • Nunca vendemos seus dados
                            """
                    )
                    
                    PrivacySection(
                        title: "5. Armazenamento",
                        content: "Dados armazenados no Firebase com criptografia e em conformidade com LGPD."
                    )
                    
                    PrivacySection(
                        title: "6. Seus Direitos",
                        content: "Você pode acessar, corrigir, excluir ou exportar seus dados a qualquer momento."
                    )

                    Button("Exportar meus dados") { showExportData = true }
                        .buttonStyle(.borderedProminent)
                        .frame(maxWidth: .infinity)

                    PrivacySection(
                        title: "7. Retenção de Dados",
                        content: """
                            Mantemos dados:
                            • Localização exata: até a emergência encerrar; depois fica só a região (~1 km)
                            • Posição do Modo Ajudante: até você desligar o modo
                            • Emergências e chats: até a exclusão da conta
                            • Logs: até 6 meses
                            """
                    )

                    PrivacySection(
                        title: "8. Segurança",
                        content: "Implementamos autenticação Firebase, HTTPS e monitoramento de segurança."
                    )
                    
                    Text("Em conformidade com a LGPD")
                        .font(.caption)
                        .foregroundColor(.gray)
                        .padding(.top)
                }
                .padding()
        }
        .navigationTitle("Privacidade")
        .navigationBarTitleDisplayMode(.inline)
        .sheet(isPresented: $showExportData) {
            ExportDataView()
        }
    }
}

struct PrivacySection: View {
    let title: String
    let content: String
    
    var body: some View {
        VStack(alignment: .leading, spacing: 8) {
            Text(title)
                .font(.headline)
                .foregroundColor(.red)
            
            Text(content)
                .font(.body)
                .foregroundColor(.primary)
        }
    }
}
