package com.afilaxy.app.ui.screens

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.navigation.NavController
import com.afilaxy.app.navigation.AppRoutes

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PrivacyScreen(navController: NavController) {
    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Política de Privacidade") },
                navigationIcon = {
                    IconButton(onClick = { navController.popBackStack() }) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, "Voltar")
                    }
                }
            )
        }
    ) { padding ->
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            item {
                Text(
                    "Política de Privacidade",
                    style = MaterialTheme.typography.headlineSmall
                )
            }
            
            item {
                Text(
                    "Última atualização: dezembro de 2026\nVersão completa em afilaxy.com/privacidade",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.outline
                )
            }
            
            item {
                PrivacySection(
                    title = "1. Informações Coletadas",
                    content = "Coletamos:\n• Nome e email (cadastro)\n• Localização (veja o item 3)\n• Dados de emergências criadas\n• Mensagens de chat\n• Token FCM para notificações"
                )
            }
            
            item {
                PrivacySection(
                    title = "2. Uso das Informações",
                    content = "Usamos seus dados para:\n• Conectar você com helpers próximos\n• Enviar notificações de emergências\n• Melhorar o serviço e a experiência\n• Garantir segurança da plataforma\n• Pesquisas de saúde pública e modelos preditivos (apenas com consentimento de pesquisa)"
                )
            }
            
            item {
                PrivacySection(
                    title = "3. Localização",
                    content = "Usamos sua localização quando:\n• Você pede ajuda: o helper que aceitar recebe a localização exata; os demais usuários, só a aproximada (~100 m), sem seu nome\n• Você toca no botão de localização do chat: o outro participante recebe sua localização exata\n• O Modo Ajudante está ligado, inclusive em segundo plano: guardamos só a posição aproximada (~100 m)\n• O app consulta clima e qualidade do ar: enviamos só a posição aproximada (~100 m), sem identificar você"
                )
            }
            
            item {
                PrivacySection(
                    title = "4. Compartilhamento de Dados",
                    content = "Compartilhamos dados apenas:\n• Com o outro participante da emergência, enquanto ela estiver ativa\n• Localização aproximada com os serviços de clima e qualidade do ar\n• Com autoridades se legalmente exigido\n• Nunca vendemos seus dados"
                )
            }
            
            item {
                PrivacySection(
                    title = "5. Armazenamento",
                    content = "Dados são armazenados no Firebase (Google Cloud) com:\n• Criptografia em trânsito e repouso\n• Acesso restrito\n• Backups regulares\n• Servidores em conformidade com LGPD"
                )
            }
            
            item {
                PrivacySection(
                    title = "6. Seus Direitos",
                    content = "Você pode:\n• Acessar seus dados\n• Solicitar correção\n• Revogar consentimento\n• Exportar dados\n" +
                        "• Excluir sua conta, em Perfil > Configurações e privacidade > Excluir conta. " +
                        "A exclusão é imediata. Ficam só logs (até 6 meses), dados de pesquisa já separados " +
                        "(se você autorizou) e totais que não identificam ninguém. Sem acesso ao app? " +
                        "Veja afilaxy.com/excluir-conta"
                )
            }

            item {
                Button(
                    onClick = { navController.navigate(AppRoutes.EXPORT_DATA) },
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text("Exportar meus dados")
                }
            }

            item {
                PrivacySection(
                    title = "7. Retenção de Dados",
                    content = "Mantemos dados:\n• Localização exata: até a emergência encerrar; depois fica só a região (~1 km)\n• Posição do Modo Ajudante: até você desligar o modo\n• Emergências e chats: até a exclusão da conta\n• Logs: até 6 meses"
                )
            }
            
            item {
                PrivacySection(
                    title = "8. Cookies e Tecnologias",
                    content = "Usamos:\n• Firebase Analytics (métricas de uso, sem dados de saúde)\n• Você pode desativar nas configurações"
                )
            }
            
            item {
                PrivacySection(
                    title = "9. Segurança",
                    content = "Implementamos:\n• Autenticação Firebase\n• HTTPS em todas comunicações\n• Regras de segurança Firestore\n• Monitoramento de atividades suspeitas"
                )
            }
            
            item {
                PrivacySection(
                    title = "10. Contato",
                    content = "Para exercer seus direitos ou dúvidas:\n• Email: afilaxy@gmail.com\n• Resposta em até 15 dias úteis"
                )
            }
            
            item {
                PrivacySection(
                    title = "11. Analytics & Machine Learning",
                    content = "Analytics: métricas de uso do app (telas abertas, falhas), sem dados de saúde.\n\nPesquisa (consentimento específico, opcional e desligado por padrão): check-ins, testes de controle da asma (ACT), índices de risco, pedidos de ajuda, ano de nascimento, sexo, município e perfil de saúde, identificados só por um código, sem nome, e-mail, mensagens ou localização exata. Usados em pesquisas sobre asma e no desenvolvimento de modelos de previsão de crises.\n\nEsses dados não são anônimos: o código ainda permite ligá-los a você, e por isso só são usados com a sua autorização. Para mapas e publicações, saem apenas totais, sem identificar ninguém.\n\nVocê pode revogar o consentimento de pesquisa a qualquer momento em Perfil > Configurações e privacidade > Privacidade e pedir a eliminação do que já foi separado para pesquisa pelo e-mail afilaxy@gmail.com."
                )
            }

            item {
                HorizontalDivider()
            }
            
            item {
                Text(
                    "Esta política está em conformidade com a LGPD (Lei Geral de Proteção de Dados).",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.outline
                )
            }
        }
    }
}

@Composable
fun PrivacySection(title: String, content: String) {
    Card(
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Text(
                title,
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.primary
            )
            Text(
                content,
                style = MaterialTheme.typography.bodyMedium
            )
        }
    }
}
