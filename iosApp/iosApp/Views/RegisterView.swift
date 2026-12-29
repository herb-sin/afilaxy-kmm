import SwiftUI
import shared

struct RegisterView: View {
    @Environment(\.dismiss) var dismiss
    @EnvironmentObject var container: AppContainer
    @State private var name = ""
    @State private var email = ""
    @State private var password = ""
    @State private var confirmPassword = ""
    @State private var showEmailVerification = false

    private var passwordsMatch: Bool { password == confirmPassword }
    // Mesma regra do AuthViewModel (Validator do shared)
    private var passwordValid: Bool { Validator.shared.isValidPassword(password: password) }
    private var isFormValid: Bool {
        !name.isBlank && !email.isBlank && passwordValid && passwordsMatch
    }

    var body: some View {
        let state = container.auth.state
        Form {
            Section {
                TextField("Nome completo", text: $name)
                TextField("Email", text: $email)
                    .textInputAutocapitalization(.never).keyboardType(.emailAddress)
                SecureField("Senha", text: $password)
                SecureField("Confirmar Senha", text: $confirmPassword)
            } footer: {
                Text(Validator.shared.PASSWORD_RULE)
                    .foregroundColor(!password.isEmpty && !passwordValid ? .red : .secondary)
            }
            if !passwordsMatch && !confirmPassword.isEmpty {
                Section { Text("As senhas não coincidem").foregroundColor(.red).font(.caption) }
            }
            // O AuthViewModel já entrega a mensagem pronta em português, sem detalhe técnico.
            if let error = state?.error {
                Section { Text(error).foregroundColor(.red).font(.caption) }
            }
            Section {
                Button(action: register) {
                    if state?.isLoading == true { ProgressView().frame(maxWidth: .infinity) }
                    else { Text("Criar Conta").frame(maxWidth: .infinity) }
                }
                .disabled(!isFormValid || state?.isLoading == true)
            } footer: {
                Text("O Afilaxy é destinado, por enquanto, a maiores de 18 anos.")
            }
        }
        .navigationTitle("Criar Conta")
        .navigationBarTitleDisplayMode(.inline)
        .toolbar {
            ToolbarItem(placement: .navigationBarLeading) {
                Button("Cancelar") { dismiss() }
            }
        }
        .onAppear {
            container.auth.vm?.clearError()
        }
        // Sem isso o erro do cadastro reaparece na tela de login como "Erro ao entrar".
        .onDisappear {
            container.auth.vm?.clearError()
        }
        .onReceive(container.auth.$state) { s in
            if s?.isAuthenticated == true {
                showEmailVerification = true
            }
        }
        .fullScreenCover(isPresented: $showEmailVerification) {
            EmailVerificationView(
                userEmail: email,
                onVerified: {
                    showEmailVerification = false
                    dismiss()
                },
                onLogout: {
                    container.auth.vm?.clearError()
                    showEmailVerification = false
                    dismiss()
                }
            )
        }
    }

    private func register() {
        container.auth.vm?.onRegister(email: email, password: password, name: name)
    }
}

private extension String {
    var isBlank: Bool { trimmingCharacters(in: .whitespaces).isEmpty }
}
