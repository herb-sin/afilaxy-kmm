import SwiftUI
import FirebaseFirestore
import FirebaseAuth
import CoreLocation
import shared

/// Mensagem do chat como a tela usa. Localização: `isLocation` com coordenadas só enquanto a
/// emergência está ativa (o servidor apaga ao encerrar).
private struct ChatLine {
    let id: String
    let senderId: String
    let senderName: String
    let text: String
    let timestamp: Date
    var isLocation = false
    var latitude: Double?
    var longitude: Double?
}

/// Mesmo formato gravado pelo shared (ChatMessage.TYPE_LOCATION / LOCATION_MESSAGE_TEXT).
private enum ChatLocation {
    static let type = "location"
    static let text = "📍 Localização compartilhada"
    /// Leitura mais antiga que isso levaria o ajudante ao lugar errado.
    static let maxAge: TimeInterval = 120
}

struct ChatView: View {
    let emergencyId: String
    @EnvironmentObject var container: AppContainer
    @State private var messages: [ChatLine] = []
    @State private var isSharingLocation = false
    @State private var locationError: String?
    @State private var messageText = ""
    @State private var listener: ListenerRegistration? = nil
    @State private var statusListener: ListenerRegistration? = nil
    @State private var showResolveDialog = false
    @State private var isResolved = false
    @State private var resolvedByOther = false
    @State private var didResolveLocally = false
    @State private var samuCalled = false
    // Cartão SOS: tela cheia para ser mostrada a alguém próximo
    // que possa ligar ao SAMU 192 em nome do usuário em crise.
    @State private var showSamuCard = false
    @State private var showRatingSheet = false
    @State private var reviewedId: String? = nil
    @State private var isRequester = false
    @Environment(\.dismiss) private var dismiss

    private var currentUserId: String? { Auth.auth().currentUser?.uid }
    private var resolvedBannerText: String {
        resolvedByOther ? "✅ Emergência encerrada pela outra parte" : "✅ Emergência encerrada"
    }

    var body: some View {
        VStack(spacing: 0) {
            ScrollViewReader { proxy in
                ScrollView {
                    LazyVStack(spacing: 8) {
                        ForEach(messages, id: \.id) { msg in
                            if msg.senderId == "system" {
                                // Mensagens de sistema: centralizadas, sem bubble
                                Text(msg.text)
                                    .font(.caption)
                                    .foregroundColor(.secondary)
                                    .padding(.horizontal, 16)
                                    .padding(.vertical, 4)
                                    .background(Color(.systemGray6))
                                    .cornerRadius(8)
                                    .frame(maxWidth: .infinity)
                                    .padding(.horizontal)
                                    .id(msg.id)
                            } else {
                                MessageBubble(
                                    text: msg.text,
                                    senderName: msg.senderName,
                                    isCurrentUser: msg.senderId == currentUserId,
                                    location: msg.isLocation ? LocationLink(latitude: msg.latitude, longitude: msg.longitude) : nil
                                )
                                .id(msg.id)
                            }
                        }
                    }
                    .padding()
                }
                .onChange(of: messages.count) { _ in
                    if let last = messages.last { proxy.scrollTo(last.id, anchor: .bottom) }
                }
            }

            // Banner de emergência encerrada
            if isResolved {
                HStack {
                    Text(resolvedBannerText)
                        .font(.subheadline)
                        .foregroundColor(.secondary)
                        .frame(maxWidth: .infinity, alignment: .leading)
                    // Quando a outra parte encerrou: botão direto sem "Continuar no Chat"
                    if resolvedByOther {
                        Button("Encerrar") { dismissAndClearState() }
                            .font(.subheadline.bold())
                    }
                }
                .padding(.horizontal, 16)
                .padding(.vertical, 8)
                .frame(maxWidth: .infinity)
                .background(Color(.systemGray6))
            }

            Divider()

            HStack(spacing: 8) {
                shareLocationButton
                TextField(isResolved ? "Emergência encerrada" : "Digite uma mensagem...", text: $messageText)
                    .textFieldStyle(.roundedBorder)
                    .disabled(isResolved)
                Button {
                    sendMessage()
                } label: {
                    Image(systemName: "paperplane.fill")
                }
                .accessibilityLabel("Enviar mensagem")
                .disabled(messageText.trimmingCharacters(in: .whitespaces).isEmpty || isResolved)
            }
            .padding(8)
        }
        .navigationTitle("Chat de Emergência")
        .navigationBarTitleDisplayMode(.inline)
        .navigationBarBackButtonHidden(true)
        .toolbar {
            ToolbarItem(placement: .navigationBarLeading) {
                Button {
                    if resolvedByOther { dismissAndClearState() }
                    else { showResolveDialog = true }
                } label: {
                    Image(systemName: "chevron.left")
                }
                .accessibilityLabel("Voltar")
            }
            // Botão SAMU — só visível para o requester (quem está em crise)
            if !isResolved && isRequester {
                ToolbarItem(placement: .navigationBarTrailing) {
                    Button {
                        markSamuCalled()    // grava samuCalled no Firestore
                        showSamuCard = true // abre cartão tela cheia
                    } label: {
                        Text(samuCalled ? "🚑 acionado" : "🚑 SAMU")
                            .font(.subheadline)
                            .foregroundColor(samuCalled ? .secondary : .red)
                    }
                }
            }
            if !resolvedByOther {
                ToolbarItem(placement: .navigationBarTrailing) {
                    Button("Resolver") { showResolveDialog = true }
                }
            }
        }
        .alert("Localização", isPresented: Binding(get: { locationError != nil }, set: { if !$0 { locationError = nil } })) {
            Button("OK", role: .cancel) {}
        } message: { Text(locationError ?? "") }
        .alert("Encerrar Emergência", isPresented: $showResolveDialog) {
            Button("Resolver", role: .destructive) { resolveEmergency() }
            Button("Continuar no Chat", role: .cancel) {}
        } message: { Text("A outra parte será avisada que a emergência foi encerrada.") }
        .onAppear {
            startListening()
            fetchParticipants()
        }        .onDisappear {
            listener?.remove()
            listener = nil
            statusListener?.remove()
            statusListener = nil
        }
        .sheet(isPresented: $showRatingSheet) {
            RatingSheetView(
                onSubmit: { rating, comment in
                    submitReview(reviewedId: reviewedId, rating: rating, comment: comment)
                    showRatingSheet = false
                    // Só navega de volta após o rating ser enviado
                    dismissAndClearState()
                },
                onSkip: {
                    showRatingSheet = false
                    // Só navega de volta quando o usuário escolhe pular
                    dismissAndClearState()
                }
            )
        }
        // Cartão SOS — tela cheia de alto contraste para ser mostrada a um bystander
        .fullScreenCover(isPresented: $showSamuCard) {
            SamuCardView(
                userName: Auth.auth().currentUser?.displayName ?? "Usuário",
                onDismiss: { showSamuCard = false }
            )
        }
    }

    private func resolveEmergency() {
        guard let uid = Auth.auth().currentUser?.uid else { return }
        let displayName = Auth.auth().currentUser?.displayName ?? "Usuário"
        let db = Firestore.firestore()
        let resolvedAtMs = Int64(Date().timeIntervalSince1970 * 1000)
        // Marca como resolvido localmente ANTES de escrever no Firestore —
        // impede que o statusListener reaja ao próprio echo de status=resolved.
        didResolveLocally = true
        // Para o statusListener imediatamente para evitar race-condition durante a animação de pop.
        statusListener?.remove()
        statusListener = nil
        // 1. Escreve mensagem de sistema visível para os dois lados
        // senderId deve ser o uid real (regra do Firestore exige auth.uid == senderId)
        let msgId = UUID().uuidString
        db.collection("emergency_chats")
            .document(emergencyId)
            .collection("messages")
            .document(msgId)
            .setData([
                "id": msgId,
                "emergencyId": emergencyId,
                "senderId": uid,
                "senderName": displayName,
                "message": "✅ \(displayName) encerrou a emergência.",
                "timestamp": FieldValue.serverTimestamp(),
                "isFromHelper": !isRequester
            ])
        // 2. Atualiza status da emergência
        db.collection("emergency_requests")
            .document(emergencyId)
            .updateData(["status": "resolved", "active": false, "resolvedAt": resolvedAtMs])
        container.resolvedEmergencyId = emergencyId
        // NÃO chama clearEmergencyStateSwift aqui — isso colapsa a navegação antes do
        // rating sheet aparecer. A limpeza só acontece em dismissAndClearState(),
        // chamado após o usuário submeter ou pular a avaliação.
        // Mostra avaliação se soubermos quem avaliar.
        if reviewedId != nil {
            showRatingSheet = true
        } else {
            // Sem parceiro conhecido para avaliar: navega de volta imediatamente.
            dismissAndClearState()
        }
    }

    /// Limpa estado e navega de volta à home quando foi a outra parte que encerrou.
    private func dismissAndClearState() {
        container.emergency.clearEmergencyStateSwift(cancelledId: emergencyId)
        NotificationCenter.default.post(
            name: .init("AfilaxyEmergencyResolved"),
            object: nil,
            userInfo: ["emergencyId": emergencyId]
        )
    }

    private func startListening() {
        // Listener de mensagens do chat
        listener = Firestore.firestore()
            .collection("emergency_chats")
            .document(emergencyId)
            .collection("messages")
            .order(by: "timestamp", descending: false)
            .addSnapshotListener { snapshot, _ in
                guard let docs = snapshot?.documents else { return }
                DispatchQueue.main.async {
                    // Ordena client-side como fallback defensivo:
                    // Firestore ordena por tipo antes de valor (Number < Timestamp),
                    // causando agrupamento por plataforma se iOS e Android usarem tipos diferentes.
                    messages = docs.compactMap { doc in
                        let d = doc.data()
                        guard let senderId = d["senderId"] as? String,
                              let senderName = d["senderName"] as? String,
                              let text = d["message"] as? String else { return nil }
                        let ts: Date
                        // Firestore SDK iOS entrega todos os números como NSNumber.
                        // Cast direto `as? Double` falha para Long do Android (NSNumber wrapping Int).
                        // NSNumber.doubleValue converte qualquer tipo numérico de forma segura.
                        if let num = d["timestamp"] as? NSNumber {
                            ts = Date(timeIntervalSince1970: num.doubleValue / 1000)
                        } else if let t = d["timestamp"] as? Timestamp {
                            ts = t.dateValue()
                        } else {
                            ts = Date()
                        }
                        return ChatLine(
                            id: doc.documentID,
                            senderId: senderId,
                            senderName: senderName,
                            text: text,
                            timestamp: ts,
                            isLocation: (d["type"] as? String) == ChatLocation.type,
                            latitude: (d["latitude"] as? NSNumber)?.doubleValue,
                            longitude: (d["longitude"] as? NSNumber)?.doubleValue
                        )
                    }.sorted { $0.timestamp < $1.timestamp }
                }
            }
        // Listener do status da emergência — detecta quando A OUTRA PARTE resolve
        statusListener = Firestore.firestore()
            .collection("emergency_requests")
            .document(emergencyId)
            .addSnapshotListener { snapshot, _ in
                guard let data = snapshot?.data(),
                      let status = data["status"] as? String else { return }
                let wasResolvedByOther = status == "resolved" || status == "finished"
                DispatchQueue.main.async {
                    // Ignora o evento se foi este dispositivo que resolveu —
                    // evita o banner "encerrado pela outra parte" aparecer como ghost.
                    guard !didResolveLocally else { return }
                    if wasResolvedByOther && !isResolved {
                        resolvedByOther = true
                        isResolved = true
                    }
                }
            }
    }

    private func sendMessage() {
        let text = messageText.trimmingCharacters(in: .whitespaces)
        guard !text.isEmpty, let uid = currentUserId else { return }
        let name = Auth.auth().currentUser?.displayName ?? Auth.auth().currentUser?.email ?? "Usuário"
        messageText = ""
        let msgId = UUID().uuidString
        // Server timestamp — set by Firestore servers, immune to device clock skew.
        // Eliminates cross-platform ordering issues between iOS and Android.
        Firestore.firestore()
            .collection("emergency_chats")
            .document(emergencyId)
            .collection("messages")
            .document(msgId)
            .setData([
                "id": msgId,
                "emergencyId": emergencyId,
                "senderId": uid,
                "senderName": name,
                "message": text,
                "timestamp": FieldValue.serverTimestamp(),
                "isFromHelper": !isRequester
            ])
    }
}

// MARK: - Localização no chat

extension ChatView {

    private var shareLocationButton: some View {
        Button {
            shareLocation()
        } label: {
            if isSharingLocation {
                ProgressView()
            } else {
                Image(systemName: "location.fill")
            }
        }
        .accessibilityLabel("Compartilhar minha localização")
        .disabled(isResolved || isSharingLocation)
    }

    /// Envia a localização atual como mensagem, por decisão de quem está no chat.
    private func shareLocation() {
        guard !isSharingLocation, !isResolved, let uid = currentUserId else { return }
        isSharingLocation = true
        Task {
            let location = await LocationManager.shared.fetchCurrentLocation()
            await MainActor.run {
                isSharingLocation = false
                guard let location,
                      Date().timeIntervalSince(location.timestamp) <= ChatLocation.maxAge else {
                    locationError = "Não foi possível obter sua localização agora. Confira se ela está ligada e permitida para o Afilaxy e tente de novo."
                    return
                }
                let name = Auth.auth().currentUser?.displayName ?? Auth.auth().currentUser?.email ?? "Usuário"
                let msgId = UUID().uuidString
                Firestore.firestore()
                    .collection("emergency_chats")
                    .document(emergencyId)
                    .collection("messages")
                    .document(msgId)
                    .setData([
                        "id": msgId,
                        "emergencyId": emergencyId,
                        "senderId": uid,
                        "senderName": name,
                        "message": ChatLocation.text,
                        "timestamp": FieldValue.serverTimestamp(),
                        "isFromHelper": !isRequester,
                        "type": ChatLocation.type,
                        "latitude": location.coordinate.latitude,
                        "longitude": location.coordinate.longitude
                    ]) { error in
                        if error != nil {
                            DispatchQueue.main.async {
                                locationError = "Não foi possível enviar a localização. Tente de novo."
                            }
                        }
                    }
            }
        }
    }
}

// MARK: - Helper functions (Analytics)

extension ChatView {

    private func fetchParticipants() {
        guard let currentUid = Auth.auth().currentUser?.uid else { return }
        Firestore.firestore().collection("emergency_requests").document(emergencyId).getDocument { snap, _ in
            guard let d = snap?.data() else { return }
            let requesterId = d["requesterId"] as? String
            let helperId = d["helperId"] as? String
            DispatchQueue.main.async {
                reviewedId = (currentUid == requesterId) ? helperId : requesterId
                isRequester = currentUid == requesterId
            }
        }
    }

    private func markSamuCalled() {
        guard !samuCalled else { return }
        samuCalled = true
        let nowMs = Int64(Date().timeIntervalSince1970 * 1000)
        Firestore.firestore().collection("emergency_requests").document(emergencyId)
            .updateData(["samuCalled": true, "samuCalledAt": nowMs])
    }

    private func submitReview(reviewedId: String?, rating: Int, comment: String?) {
        guard let reviewedId = reviewedId,
              let reviewerId = Auth.auth().currentUser?.uid else { return }
        let nowMs = Int64(Date().timeIntervalSince1970 * 1000)
        var data: [String: Any] = [
            "emergencyId": emergencyId,
            "reviewerId": reviewerId,
            "reviewedId": reviewedId,
            "rating": rating,
            "timestamp": nowMs
        ]
        if let comment = comment { data["comment"] = comment }
        Firestore.firestore().collection("reviews").addDocument(data: data)
    }
}

// MARK: - RatingSheetView

struct RatingSheetView: View {
    var onSubmit: (Int, String?) -> Void
    var onSkip: () -> Void
    @State private var selectedRating = 0
    @State private var comment = ""

    var body: some View {
        NavigationStack {
            VStack(spacing: 24) {
                Text("Como foi o atendimento?")
                    .font(.title3).bold()

                Text("Avalie a pessoa que te ajudou nesta emergência.")
                    .font(.subheadline)
                    .foregroundColor(.secondary)
                    .multilineTextAlignment(.center)

                // Estrelas
                HStack(spacing: 8) {
                    ForEach(1...5, id: \.self) { i in
                        Text(i <= selectedRating ? "⭐" : "☆")
                            .font(.largeTitle)
                            .onTapGesture { selectedRating = i }
                    }
                }

                TextField("Comentário opcional", text: $comment, axis: .vertical)
                    .textFieldStyle(.roundedBorder)
                    .lineLimit(3)
                    .padding(.horizontal)

                Spacer()

                HStack(spacing: 16) {
                    Button("Pular") { onSkip() }
                        .foregroundColor(.secondary)

                    Button("Enviar e Encerrar") {
                        onSubmit(max(1, selectedRating), comment.trimmingCharacters(in: .whitespaces).isEmpty ? nil : comment)
                    }
                    .buttonStyle(.borderedProminent)
                }
                .padding()
            }
            .padding(.top, 24)
            .navigationBarTitleDisplayMode(.inline)
        }
    }
}


/// Coordenadas de uma mensagem de localização; nil quando o servidor já as apagou.
private struct LocationLink {
    let latitude: Double?
    let longitude: Double?

    /// Abre no app Mapas da Apple (com o Google Maps instalado, o usuário pode escolher).
    var mapsURL: URL? {
        guard let latitude, let longitude else { return nil }
        var components = URLComponents(string: "https://maps.apple.com/")
        let point = String(format: "%.6f,%.6f", latitude, longitude)
        components?.queryItems = [
            URLQueryItem(name: "ll", value: point),
            URLQueryItem(name: "q", value: "Localização compartilhada")
        ]
        return components?.url
    }
}

private struct MessageBubble: View {
    let text: String
    let senderName: String
    let isCurrentUser: Bool
    var location: LocationLink?

    var body: some View {
        HStack {
            if isCurrentUser { Spacer() }
            VStack(alignment: isCurrentUser ? .trailing : .leading, spacing: 2) {
                Text(senderName)
                    .font(.caption2)
                    .foregroundColor(.secondary)
                VStack(alignment: .leading, spacing: 4) {
                    Text(text)
                    if let location {
                        if let url = location.mapsURL {
                            Link("Abrir no mapa", destination: url)
                                .font(.subheadline.bold())
                        } else {
                            // O servidor apaga as coordenadas quando a emergência encerra
                            Text("Disponível só durante a emergência")
                                .font(.caption2)
                                .foregroundColor(.secondary)
                        }
                    }
                }
                .padding(10)
                .background(isCurrentUser ? Color.blue.opacity(0.2) : Color.gray.opacity(0.2))
                .cornerRadius(12)
            }
            if !isCurrentUser { Spacer() }
        }
    }
}
