import SwiftUI
import FirebaseMessaging
import FirebaseAuth
import FirebaseFirestore
import GoogleSignIn
import AuthenticationServices
import CryptoKit

struct LoginView: View {
    let onLoginSuccess: () -> Void
    @EnvironmentObject var container: AppContainer

    @State private var email = ""
    @State private var password = ""
    @State private var showPassword = false
    @State private var showRegister = false
    @State private var resetSent = false
    @State private var resetError: String? = nil
    @State private var isSendingReset = false
    @State private var currentNonce: String?
    @StateObject private var appleCoordinator = AppleSignInCoordinator()
    @State private var appleController: ASAuthorizationController?
    @State private var showLogs = false
    // Distingue "usuário acabou de logar" de "sessão já existente restaurada ao abrir o
    // app" — ambos disparam container.auth.$state com isAuthenticated=true, mas só o
    // primeiro deve contar como login para o tour de boas-vindas (ver onLoginSuccess).
    @State private var loginAttempted = false

    var body: some View {
        NavigationStack {
            GeometryReader { geo in
                ScrollView {
                    VStack(spacing: 24) {
                        header
                        formCard
                        footer
                    }
                    .padding(.horizontal, 24)
                    .padding(.vertical, 32)
                    .frame(maxWidth: 480)
                    .frame(maxWidth: .infinity, minHeight: geo.size.height)
                }
                .scrollDismissesKeyboard(.interactively)
            }
            .background(
                LinearGradient(
                    colors: [Color.afiPrimary.opacity(0.10), Color.afiBackground],
                    startPoint: .top,
                    endPoint: .bottom
                )
                .ignoresSafeArea()
            )
            .navigationBarHidden(true)
            .sheet(isPresented: $showRegister) {
                NavigationStack { RegisterView() }
            }
        }
        .sheet(isPresented: $showLogs) { LogViewerSheet() }
        .onReceive(container.auth.$state) { s in
            if s?.isAuthenticated == true {
                // Salva FCM token no login — garante que o token está associado ao uid atual
                // (o callback messaging:didReceiveRegistrationToken só dispara quando o token é novo)
                if let token = Messaging.messaging().fcmToken,
                   let uid = Auth.auth().currentUser?.uid {
                    Firestore.firestore().collection("users").document(uid)
                        .setData(["fcmToken": token], merge: true)
                }
                // loginAttempted só é true se o usuário tocou em Entrar/Google/Apple nesta
                // tela — sem essa checagem, uma sessão já existente sendo restaurada ao
                // abrir o app (LoginView aparece por uma fração de segundo antes do auto
                // redirect) também disparava onLoginSuccess(), reexibindo o tour de
                // boas-vindas toda vez que o app era reaberto, mesmo sem logout.
                if loginAttempted {
                    loginAttempted = false
                    onLoginSuccess()
                }
            }
        }
        .onAppear {
            appleCoordinator.onSuccess = { identityToken, nonce, fullName in
                container.auth.vm?.onAppleSignInResult(identityToken: identityToken, nonce: nonce, fullName: fullName)
            }
            appleCoordinator.onError = { message in
                container.auth.vm?.updateError(message: message)
            }
        }
    }

    // MARK: - Layout (mesmo desenho do Android: logo, frase, campos num cartão, links abaixo)

    private var isLoading: Bool { container.auth.state?.isLoading == true }

    private var header: some View {
        VStack(spacing: 12) {
            // 5 toques no logo abrem os logs de diagnóstico
            Image("afilaxy-logo")
                .resizable()
                .scaledToFit()
                .frame(height: 96)
                .accessibilityLabel("Afilaxy")
                .onTapGesture(count: 5) { showLogs = true }
            Text("A rede de quem tem asma")
                .font(.body)
                .foregroundColor(.afiOnSurfaceVariant)
        }
    }

    private var formCard: some View {
        VStack(alignment: .leading, spacing: 16) {
            fieldLabel("Email")
            inputBox(icon: "envelope") {
                TextField("seu@email.com", text: $email)
                    .textInputAutocapitalization(.never)
                    .autocorrectionDisabled()
                    .keyboardType(.emailAddress)
                    .textContentType(.emailAddress)
            }

            fieldLabel("Senha")
            inputBox(icon: "lock") {
                Group {
                    if showPassword {
                        TextField("Digite sua senha", text: $password)
                            .textInputAutocapitalization(.never)
                            .autocorrectionDisabled()
                    } else {
                        SecureField("Digite sua senha", text: $password)
                    }
                }
                .textContentType(.password)
                Button { showPassword.toggle() } label: {
                    Image(systemName: showPassword ? "eye.slash" : "eye")
                        .foregroundColor(.afiOnSurfaceVariant)
                }
                .accessibilityLabel(showPassword ? "Ocultar senha" : "Mostrar senha")
            }

            if let error = container.auth.state?.error {
                Text(friendlyError(error))
                    .font(.footnote)
                    .foregroundColor(Color(.systemRed))
            }

            let canLogin = !email.isBlank && !password.isBlank
            Button(action: login) {
                Group {
                    if isLoading {
                        ProgressView().progressViewStyle(CircularProgressViewStyle(tint: .white))
                    } else {
                        Text("Entrar").fontWeight(.semibold)
                    }
                }
                .frame(maxWidth: .infinity, minHeight: 52)
                .background(Color.afiPrimary)
                .foregroundColor(.afiOnPrimary)
                .cornerRadius(12)
                .opacity(canLogin || isLoading ? 1 : 0.5)
            }
            .disabled(isLoading || !canLogin)
            .padding(.top, 4)

            HStack {
                Rectangle().frame(height: 1).foregroundColor(Color(.separator))
                Text("ou").font(.footnote).foregroundColor(.afiOnSurfaceVariant).fixedSize()
                Rectangle().frame(height: 1).foregroundColor(Color(.separator))
            }

            Button(action: signInWithGoogle) {
                socialLabel {
                    Image("google-g")
                        .resizable()
                        .scaledToFit()
                        .frame(width: 18, height: 18)
                    Text("Entrar com Google").fontWeight(.semibold)
                }
            }
            .disabled(isLoading)

            Button(action: signInWithApple) {
                socialLabel {
                    Image(systemName: "apple.logo")
                        .font(.system(size: 18, weight: .medium))
                    Text("Entrar com Apple").fontWeight(.semibold)
                }
            }
            .disabled(isLoading)
        }
        .padding(20)
        .background(Color.afiSurfaceContainerHigh)
        .cornerRadius(16)
        .overlay(RoundedRectangle(cornerRadius: 16).stroke(Color(.separator), lineWidth: 0.5))
    }

    private var footer: some View {
        VStack(spacing: 12) {
            HStack(spacing: 4) {
                Text("Não tem uma conta?").foregroundColor(.afiOnSurfaceVariant)
                Button { showRegister = true } label: {
                    Text("Criar conta").fontWeight(.semibold).foregroundColor(.afiPrimaryText)
                }
            }
            .font(.subheadline)

            Button(action: sendPasswordReset) {
                if isSendingReset {
                    ProgressView()
                } else {
                    Text("Esqueci minha senha")
                        .font(.footnote)
                        .foregroundColor(.afiOnSurfaceVariant)
                }
            }
            .disabled(isSendingReset)

            if resetSent {
                Text("✅ E-mail de redefinição enviado! Veja sua caixa de entrada e, se não achar, a de spam.")
                    .font(.caption)
                    .foregroundColor(Color(.systemGreen))
                    .multilineTextAlignment(.center)
            }
            if let err = resetError {
                Text(err).font(.caption).foregroundColor(Color(.systemRed)).multilineTextAlignment(.center)
            }
        }
    }

    private func fieldLabel(_ text: String) -> some View {
        Text(text)
            .font(.subheadline.weight(.semibold))
            .foregroundColor(.afiOnSurface)
            .padding(.bottom, -8)
    }

    private func inputBox<Content: View>(icon: String, @ViewBuilder content: () -> Content) -> some View {
        HStack(spacing: 12) {
            Image(systemName: icon)
                .foregroundColor(.afiOnSurfaceVariant)
                .frame(width: 20)
            content()
        }
        .padding(.horizontal, 14)
        .frame(minHeight: 52)
        .background(Color.afiSurface)
        .cornerRadius(12)
        .overlay(RoundedRectangle(cornerRadius: 12).stroke(Color(.systemGray3), lineWidth: 1))
    }

    private func socialLabel<Content: View>(@ViewBuilder content: () -> Content) -> some View {
        HStack(spacing: 8) { content() }
            .foregroundColor(.afiOnSurface)
            .frame(maxWidth: .infinity, minHeight: 52)
            .background(Color.afiSurface)
            .cornerRadius(12)
            .overlay(RoundedRectangle(cornerRadius: 12).stroke(Color(.systemGray3), lineWidth: 1))
    }

    private func login() {
        loginAttempted = true
        container.auth.vm?.onLogin(email: email, password: password)
    }

    private func signInWithGoogle() {
        loginAttempted = true
        guard let rootVC = UIApplication.shared.connectedScenes
            .compactMap({ $0 as? UIWindowScene })
            .first?.keyWindow?.rootViewController else { return }

        GIDSignIn.sharedInstance.signIn(withPresenting: rootVC) { result, error in
            if let error = error {
                let nsErr = error as NSError
                let msg = error.localizedDescription
                FileLogger.shared.write(level: "ERROR", tag: "LoginView",
                    message: "GIDSignIn falhou domain=\(nsErr.domain) code=\(nsErr.code) msg=\(msg)")
                if msg.contains("account-exists") || msg.contains("different-credential") || msg.contains("17012") {
                    container.auth.vm?.updateError(message: "Esta conta foi criada com email e senha. Faça login com email e senha.")
                } else if !msg.contains("canceled") && !msg.contains("cancel") {
                    container.auth.vm?.updateError(message: "Erro ao entrar com Google. Tente novamente.")
                }
                return
            }
            guard let result = result,
                  let idToken = result.user.idToken?.tokenString else {
                FileLogger.shared.write(level: "ERROR", tag: "LoginView", message: "GIDSignIn: result ou idToken nulo")
                container.auth.vm?.updateError(message: "Não foi possível obter credenciais do Google.")
                return
            }
            let accessToken = result.user.accessToken.tokenString
            FileLogger.shared.write(level: "INFO", tag: "LoginView", message: "GIDSignIn ok, chamando onGoogleSignInResult")
            container.auth.vm?.onGoogleSignInResult(idToken: idToken, accessToken: accessToken)
        }
    }

    private func signInWithApple() {
        loginAttempted = true
        let nonce = randomNonceString()
        currentNonce = nonce
        appleCoordinator.currentNonce = nonce

        let request = ASAuthorizationAppleIDProvider().createRequest()
        request.requestedScopes = [.fullName, .email]
        request.nonce = sha256(nonce)

        // Mantém referência forte — sem isso o ARC libera o controller antes
        // dos delegates dispararem e o sheet da Apple nunca aparece.
        let controller = ASAuthorizationController(authorizationRequests: [request])
        controller.delegate = appleCoordinator
        controller.presentationContextProvider = appleCoordinator
        appleController = controller
        controller.performRequests()
    }

    private func sendPasswordReset() {
        let trimmed = email.trimmingCharacters(in: .whitespaces)
        guard !trimmed.isEmpty else {
            resetError = "Digite seu e-mail acima para recuperar a senha."
            return
        }
        isSendingReset = true
        resetError = nil
        resetSent = false
        Auth.auth().sendPasswordReset(withEmail: trimmed) { error in
            isSendingReset = false
            if let error = error {
                resetError = "Não foi possível enviar o email. Verifique o endereço."
                _ = error
            } else {
                resetSent = true
            }
        }
    }

    private func friendlyError(_ raw: String) -> String {
        if raw.contains("badly formatted") || raw.contains("invalid-email") { return "E-mail inválido." }
        if raw.contains("no user record") || raw.contains("user-not-found") { return "Usuário não encontrado." }
        if raw.contains("wrong password") || raw.contains("invalid-credential") || raw.contains("INVALID_LOGIN_CREDENTIALS") { return "E-mail ou senha incorretos." }
        if raw.contains("too-many-requests") { return "Muitas tentativas. Tente novamente mais tarde." }
        if raw.contains("network") || raw.contains("Network") || raw.contains("conexão") { return "Sem conexão. Verifique sua internet." }
        if raw.contains("disabled") || raw.contains("not allowed") || raw.contains("OPERATION_NOT_ALLOWED") { return "Login social não configurado. Contate o suporte." }
        return "Erro ao entrar. Tente novamente."
    }

    private func randomNonceString(length: Int = 32) -> String {
        var randomBytes = [UInt8](repeating: 0, count: length)
        _ = SecRandomCopyBytes(kSecRandomDefault, randomBytes.count, &randomBytes)
        let charset: [Character] = Array("0123456789ABCDEFGHIJKLMNOPQRSTUVXYZabcdefghijklmnopqrstuvwxyz-._")
        return String(randomBytes.map { byte in charset[Int(byte) % charset.count] })
    }

    private func sha256(_ input: String) -> String {
        let inputData = Data(input.utf8)
        let hashedData = SHA256.hash(data: inputData)
        return hashedData.compactMap { String(format: "%02x", $0) }.joined()
    }
}

class AppleSignInCoordinator: NSObject, ObservableObject, ASAuthorizationControllerDelegate, ASAuthorizationControllerPresentationContextProviding {
    var currentNonce: String?
    /// identityToken, nonce e o nome (a Apple só entrega o nome na primeira autorização).
    var onSuccess: ((String, String, String?) -> Void)?
    var onError: ((String) -> Void)?

    func presentationAnchor(for controller: ASAuthorizationController) -> ASPresentationAnchor {
        UIApplication.shared.connectedScenes
            .compactMap { $0 as? UIWindowScene }
            .first?.keyWindow ?? ASPresentationAnchor()
    }

    func authorizationController(controller: ASAuthorizationController, didCompleteWithAuthorization authorization: ASAuthorization) {
        guard let appleIDCredential = authorization.credential as? ASAuthorizationAppleIDCredential,
              let identityTokenData = appleIDCredential.identityToken,
              let identityToken = String(data: identityTokenData, encoding: .utf8),
              let nonce = currentNonce else {
            FileLogger.shared.write(level: "ERROR", tag: "AppleSignIn", message: "Credenciais Apple nulas ou nonce ausente")
            onError?("Não foi possível obter credenciais da Apple. Tente novamente.")
            return
        }
        let nameParts = [appleIDCredential.fullName?.givenName, appleIDCredential.fullName?.familyName]
        let fullName = nameParts
            .compactMap { $0?.trimmingCharacters(in: .whitespaces) }
            .filter { !$0.isEmpty }
            .joined(separator: " ")
        FileLogger.shared.write(level: "INFO", tag: "AppleSignIn", message: "Credenciais Apple obtidas, chamando onAppleSignInResult")
        onSuccess?(identityToken, nonce, fullName.isEmpty ? nil : fullName)
    }

    func authorizationController(controller: ASAuthorizationController, didCompleteWithError error: Error) {
        let nsError = error as NSError
        FileLogger.shared.write(level: "ERROR", tag: "AppleSignIn",
            message: "ASAuthorizationController erro domain=\(nsError.domain) code=\(nsError.code) msg=\(error.localizedDescription)")
        guard nsError.code != 1001 else { return }
        onError?("Erro ao entrar com Apple. Tente novamente.")
    }
}

struct LogViewerSheet: View {
    @Environment(\.dismiss) private var dismiss
    @State private var logContent = ""

    var body: some View {
        NavigationStack {
            ScrollViewReader { proxy in
                ScrollView {
                    Text(logContent)
                        .font(.system(size: 11, design: .monospaced))
                        .frame(maxWidth: .infinity, alignment: .leading)
                        .padding()
                        .id("content")
                }
                .onAppear { proxy.scrollTo("content", anchor: .bottom) }
            }
            .navigationTitle("Logs de diagnóstico")
            .navigationBarTitleDisplayMode(.inline)
            .toolbar {
                ToolbarItem(placement: .navigationBarLeading) {
                    Button("Fechar") { dismiss() }
                }
                ToolbarItem(placement: .navigationBarTrailing) {
                    ShareLink(item: logContent) {
                        Image(systemName: "square.and.arrow.up")
                    }
                    .disabled(logContent.isEmpty)
                }
            }
        }
        .onAppear { loadLogs() }
    }

    private func loadLogs() {
        let urls = FileLogger.shared.getAllLogFileURLs()
        let combined = urls.compactMap { try? String(contentsOf: $0, encoding: .utf8) }.joined(separator: "\n--- arquivo anterior ---\n")
        logContent = combined.isEmpty ? "(nenhum log disponível)" : combined
    }
}

private extension String {
    var isBlank: Bool { trimmingCharacters(in: .whitespaces).isEmpty }
}
