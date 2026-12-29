package com.afilaxy.app.ui.screens

import android.app.Activity
import android.content.Intent
import androidx.compose.foundation.Image
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.graphics.Brush
import androidx.compose.material.icons.outlined.VisibilityOff
import androidx.compose.material.icons.outlined.Visibility
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.foundation.text.input.TextObfuscationMode
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Email
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material.icons.filled.Share
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.FileProvider
import androidx.credentials.CredentialManager
import androidx.credentials.CustomCredential
import androidx.credentials.GetCredentialRequest
import androidx.credentials.exceptions.GetCredentialCancellationException
import androidx.credentials.exceptions.GetCredentialException
import com.afilaxy.app.R
import com.afilaxy.app.security.InputSanitizer
import com.afilaxy.app.util.FcmHelper
import com.afilaxy.domain.repository.AuthRepository
import com.afilaxy.presentation.login.LoginViewModel
import com.afilaxy.util.FileLogger
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.auth.OAuthProvider
import com.google.android.libraries.identity.googleid.GetSignInWithGoogleOption
import com.google.android.libraries.identity.googleid.GoogleIdTokenCredential
import com.google.android.libraries.identity.googleid.GoogleIdTokenParsingException
import kotlinx.coroutines.launch
import org.koin.androidx.compose.koinViewModel
import org.koin.compose.koinInject

/**
 * Tela de Login
 * Conectada ao LoginViewModel compartilhado (KMM)
 */
@Composable
fun LoginScreen(
    onLoginSuccess: () -> Unit,
    onRegisterClick: () -> Unit,
    viewModel: LoginViewModel = koinViewModel()
) {
    val state by viewModel.state.collectAsState()
    val focusManager = LocalFocusManager.current
    val authRepository: AuthRepository = koinInject()
    val coroutineScope = rememberCoroutineScope()
    val context = LocalContext.current

    var passwordVisible by remember { mutableStateOf(false) }
    // Senha num TextFieldState (API dos campos seguros), só em memória — sem rememberSaveable,
    // para não ir ao estado salvo do Android. Cada mudança segue para o ViewModel.
    val passwordState = remember { TextFieldState(state.password) }
    LaunchedEffect(passwordState) {
        snapshotFlow { passwordState.text.toString() }.collect { typed ->
            if (typed != viewModel.currentState().password) viewModel.onPasswordChange(typed)
        }
    }
    var resetEmailSent by remember { mutableStateOf(false) }
    var resetError by remember { mutableStateOf<String?>(null) }

    // 5 taps no logo → abre viewer de logs de diagnóstico (oculto de usuários)
    var logoTapCount by remember { mutableStateOf(0) }
    var showLogViewer by remember { mutableStateOf(false) }

    val credentialManager = remember { CredentialManager.create(context) }

    // Login com Google pelo Credential Manager. A opção do botão ("Fazer login com o Google")
    // sempre mostra a escolha de conta, mesmo que já haja uma sessão Google no aparelho.
    fun signInWithGoogle() {
        val request = GetCredentialRequest.Builder()
            .addCredentialOption(
                GetSignInWithGoogleOption.Builder(context.getString(R.string.default_web_client_id)).build()
            )
            .build()
        coroutineScope.launch {
            try {
                val credential = credentialManager.getCredential(context, request).credential
                if (credential is CustomCredential &&
                    credential.type == GoogleIdTokenCredential.TYPE_GOOGLE_ID_TOKEN_CREDENTIAL
                ) {
                    val idToken = GoogleIdTokenCredential.createFrom(credential.data).idToken
                    viewModel.onGoogleSignInResult(idToken, null)
                } else {
                    viewModel.onGoogleSignInError("Google Sign-In retornou uma credencial inesperada")
                }
            } catch (e: GetCredentialCancellationException) {
                // Usuário fechou o seletor: sem mensagem de erro
            } catch (e: GoogleIdTokenParsingException) {
                viewModel.onGoogleSignInError("Google Sign-In falhou (resposta inválida)")
            } catch (e: GetCredentialException) {
                viewModel.onGoogleSignInError("Google Sign-In falhou (${e::class.simpleName})")
            }
        }
    }
    
    LaunchedEffect(state.isLoggedIn) {
        if (state.isLoggedIn) {
            FcmHelper.requestFcmToken(authRepository)
            onLoginSuccess()
        }
    }
    
    // Mesmo desenho do iOS: logo, frase, campos num cartão e links abaixo dele.
    val fieldShape = RoundedCornerShape(12.dp)
    Scaffold { paddingValues ->
        BoxWithConstraints(
            modifier = Modifier
                .fillMaxSize()
                .background(
                    Brush.verticalGradient(
                        listOf(
                            MaterialTheme.colorScheme.primary.copy(alpha = 0.10f),
                            MaterialTheme.colorScheme.background
                        )
                    )
                )
                .padding(paddingValues)
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState())
                    // Depois do verticalScroll: centraliza quando cabe e rola quando não cabe
                    .heightIn(min = maxHeight)
                    .padding(horizontal = 24.dp, vertical = 32.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center
            ) {
                // Logo — 5 taps abrem o viewer de logs de diagnóstico
                Image(
                    painter = painterResource(R.drawable.afilaxy_logo),
                    contentDescription = "Afilaxy",
                    modifier = Modifier
                        .height(96.dp)
                        .fillMaxWidth()
                        .clickable(
                            indication = null,
                            interactionSource = remember { MutableInteractionSource() }
                        ) {
                            logoTapCount++
                            if (logoTapCount >= 5) {
                                showLogViewer = true
                                logoTapCount = 0
                            }
                        }
                )

                if (showLogViewer) {
                    LogViewerSheet(onDismiss = { showLogViewer = false })
                }

                Spacer(modifier = Modifier.height(12.dp))

                Text(
                    text = stringResource(R.string.login_tagline),
                    style = MaterialTheme.typography.bodyLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = TextAlign.Center
                )

                Spacer(modifier = Modifier.height(24.dp))

                OutlinedCard(
                    shape = RoundedCornerShape(16.dp),
                    colors = CardDefaults.outlinedCardColors(containerColor = MaterialTheme.colorScheme.surface),
                    modifier = Modifier.widthIn(max = 480.dp).fillMaxWidth()
                ) {
                    Column(modifier = Modifier.padding(20.dp)) {
                        // Campo de Email
                        OutlinedTextField(
                            value = state.email,
                            onValueChange = viewModel::onEmailChange,
                            label = { Text(stringResource(R.string.login_email)) },
                            leadingIcon = { Icon(Icons.Outlined.Email, contentDescription = null) },
                            keyboardOptions = KeyboardOptions(
                                keyboardType = KeyboardType.Email,
                                imeAction = ImeAction.Next
                            ),
                            keyboardActions = KeyboardActions(
                                onNext = { focusManager.moveFocus(FocusDirection.Down) }
                            ),
                            singleLine = true,
                            enabled = !state.isLoading,
                            shape = fieldShape,
                            modifier = Modifier.fillMaxWidth()
                        )

                        Spacer(modifier = Modifier.height(16.dp))

                        // Campo de Senha
                        OutlinedSecureTextField(
                            state = passwordState,
                            label = { Text(stringResource(R.string.login_password)) },
                            leadingIcon = { Icon(Icons.Outlined.Lock, contentDescription = null) },
                            trailingIcon = {
                                IconButton(onClick = { passwordVisible = !passwordVisible }) {
                                    Icon(
                                        imageVector = if (passwordVisible) Icons.Outlined.VisibilityOff else Icons.Outlined.Visibility,
                                        contentDescription = if (passwordVisible) "Ocultar senha" else "Mostrar senha"
                                    )
                                }
                            },
                            textObfuscationMode = if (passwordVisible) TextObfuscationMode.Visible else TextObfuscationMode.Hidden,
                            keyboardOptions = KeyboardOptions(
                                keyboardType = KeyboardType.Password,
                                imeAction = ImeAction.Done
                            ),
                            onKeyboardAction = {
                                focusManager.clearFocus()
                                viewModel.onLoginClick()
                            },
                            enabled = !state.isLoading,
                            shape = fieldShape,
                            modifier = Modifier.fillMaxWidth()
                        )

                        // Mensagem de erro
                        if (state.error != null) {
                            Spacer(modifier = Modifier.height(8.dp))
                            Text(
                                text = friendlyLoginError(state.error ?: ""),
                                color = MaterialTheme.colorScheme.error,
                                style = MaterialTheme.typography.bodySmall
                            )
                        }

                        Spacer(modifier = Modifier.height(20.dp))

                        // Botão de Login
                        Button(
                            onClick = {
                                val sanitizedEmail = InputSanitizer.sanitizeEmail(state.email)
                                if (!InputSanitizer.isValidEmail(sanitizedEmail)) {
                                    // Validação será feita pelo ViewModel
                                }
                                viewModel.onLoginClick()
                            },
                            enabled = !state.isLoading && state.email.isNotBlank() && state.password.isNotBlank(),
                            shape = fieldShape,
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(52.dp)
                        ) {
                            if (state.isLoading) {
                                CircularProgressIndicator(
                                    modifier = Modifier.size(24.dp),
                                    color = MaterialTheme.colorScheme.onPrimary
                                )
                            } else {
                                Text(
                                    text = stringResource(R.string.login_button),
                                    style = MaterialTheme.typography.titleMedium
                                )
                            }
                        }

                        Spacer(modifier = Modifier.height(12.dp))

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            HorizontalDivider(modifier = Modifier.weight(1f))
                            Text(
                                text = "  ou  ",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            HorizontalDivider(modifier = Modifier.weight(1f))
                        }

                        Spacer(modifier = Modifier.height(12.dp))

                        OutlinedButton(
                            onClick = { signInWithGoogle() },
                            enabled = !state.isLoading,
                            shape = fieldShape,
                            colors = ButtonDefaults.outlinedButtonColors(contentColor = MaterialTheme.colorScheme.onSurface),
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(52.dp)
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.Center
                            ) {
                                Image(
                                    painter = painterResource(R.drawable.ic_google_g),
                                    contentDescription = null,
                                    modifier = Modifier.size(20.dp)
                                )
                                Spacer(modifier = Modifier.width(10.dp))
                                Text(
                                    text = "Entrar com Google",
                                    style = MaterialTheme.typography.titleMedium
                                )
                            }
                        }

                        Spacer(modifier = Modifier.height(8.dp))

                        OutlinedButton(
                            onClick = {
                                val activity = context as? Activity ?: return@OutlinedButton
                                val provider = OAuthProvider.newBuilder("apple.com").apply {
                                    scopes = listOf("email", "name")
                                    addCustomParameter("locale", "pt_BR")
                                }.build()
                                // Android web-flow: Firebase handles OAuth+PKCE internally.
                                // After success the user is already signed into Firebase —
                                // only createSession() is needed; no second signInWithCredential call.
                                FirebaseAuth.getInstance()
                                    .startActivityForSignInWithProvider(activity, provider)
                                    .addOnSuccessListener {
                                        coroutineScope.launch {
                                            authRepository.createSession()
                                            FcmHelper.requestFcmToken(authRepository)
                                            onLoginSuccess()
                                        }
                                    }
                                    .addOnFailureListener { /* User cancelled or error — no action needed */ }
                            },
                            enabled = !state.isLoading,
                            shape = fieldShape,
                            colors = ButtonDefaults.outlinedButtonColors(contentColor = MaterialTheme.colorScheme.onSurface),
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(52.dp)
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.Center
                            ) {
                                Icon(
                                    painter = painterResource(R.drawable.ic_apple_logo),
                                    contentDescription = null,
                                    modifier = Modifier.size(20.dp)
                                )
                                Spacer(modifier = Modifier.width(10.dp))
                                Text(
                                    text = "Entrar com Apple",
                                    style = MaterialTheme.typography.titleMedium
                                )
                            }
                        }
                    }
                }

                Spacer(modifier = Modifier.height(16.dp))

                // Botão de Registro
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        text = "Não tem uma conta?",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    TextButton(
                        onClick = onRegisterClick,
                        enabled = !state.isLoading
                    ) {
                        Text("Criar conta", fontWeight = FontWeight.SemiBold)
                    }
                }

                // Esqueci minha senha
                TextButton(
                    onClick = {
                        val email = state.email.trim()
                        if (email.isBlank()) {
                            resetError = "Digite seu e-mail acima para recuperar a senha."
                            return@TextButton
                        }
                        coroutineScope.launch {
                            authRepository.sendPasswordResetEmail(email)
                                .onSuccess { resetEmailSent = true; resetError = null }
                                .onFailure {
                                    resetError = "Não foi possível enviar o email. Verifique o endereço."
                                    resetEmailSent = false
                                }
                        }
                    },
                    enabled = !state.isLoading
                ) {
                    Text(
                        text = "Esqueci minha senha",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }

                // Feedback de redefinição de senha
                if (resetEmailSent) {
                    Spacer(modifier = Modifier.height(8.dp))
                    Card(
                        colors = CardDefaults.cardColors(
                            containerColor = MaterialTheme.colorScheme.primaryContainer
                        )
                    ) {
                        Text(
                            text = "✅ E-mail de redefinição enviado! Veja sua caixa de entrada e, se não achar, a de spam.",
                            modifier = Modifier.padding(12.dp),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onPrimaryContainer,
                            textAlign = TextAlign.Center
                        )
                    }
                }

                if (resetError != null) {
                    Spacer(modifier = Modifier.height(8.dp))
                    Text(
                        text = resetError ?: "",
                        color = MaterialTheme.colorScheme.error,
                        style = MaterialTheme.typography.bodySmall,
                        textAlign = TextAlign.Center
                    )
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun LogViewerSheet(onDismiss: () -> Unit) {
    val context = LocalContext.current
    val sheetState = rememberBottomSheetState(
        initialValue = SheetValue.Hidden,
        enabledValues = setOf(SheetValue.Hidden, SheetValue.Expanded),
    )
    var logContent by remember { mutableStateOf("Carregando...") }

    LaunchedEffect(Unit) {
        val files = FileLogger.getAllLogs()
        logContent = if (files.isEmpty()) {
            "(nenhum log disponível)"
        } else {
            files.joinToString("\n--- arquivo anterior ---\n") { it.readText() }
        }
    }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
    ) {
        Column(modifier = Modifier.fillMaxWidth()) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "Logs de diagnóstico",
                    style = MaterialTheme.typography.titleMedium,
                    modifier = Modifier.weight(1f)
                )
                IconButton(onClick = {
                    val uris = FileLogger.getAllLogs().mapNotNull { file ->
                        runCatching {
                            FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
                        }.getOrNull()
                    }
                    if (uris.isNotEmpty()) {
                        val intent = Intent(Intent.ACTION_SEND_MULTIPLE).apply {
                            type = "text/plain"
                            putParcelableArrayListExtra(Intent.EXTRA_STREAM, ArrayList(uris))
                            putExtra(Intent.EXTRA_SUBJECT, "Afilaxy Logs")
                            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                        }
                        context.startActivity(Intent.createChooser(intent, "Exportar logs Afilaxy"))
                    }
                }) {
                    Icon(Icons.Default.Share, contentDescription = "Compartilhar logs")
                }
            }
            HorizontalDivider()
            Text(
                text = logContent,
                fontFamily = FontFamily.Monospace,
                fontSize = 11.sp,
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = 480.dp)
                    .verticalScroll(rememberScrollState())
                    .padding(16.dp)
            )
            Spacer(modifier = Modifier.windowInsetsBottomHeight(WindowInsets.navigationBars))
        }
    }
}

private fun friendlyLoginError(raw: String): String {
    val msg = raw.lowercase()
    return when {
        // Credenciais inválidas E conta inexistente viram a MESMA mensagem: branches
        // separados permitiam enumerar contas cadastradas ("Nenhuma conta encontrada com
        // esse e-mail." vs "Senha incorreta.") — ataques de account enumeration.
        msg.contains("password is invalid") ||
        msg.contains("wrong password") ||
        msg.contains("invalid credential") ||
        msg.contains("auth credential is incorrect") ||
        msg.contains("no user record") ||
        msg.contains("user not found") ||
        msg.contains("there is no user") ->
            "E-mail ou senha incorretos."

        msg.contains("badly formatted") ||
        msg.contains("invalid email") ||
        msg.contains("email address is badly") ->
            "Endereço de e-mail inválido."

        msg.contains("network error") ||
        msg.contains("network request failed") ||
        msg.contains("unable to resolve host") ->
            "Sem conexão com a internet. Verifique sua rede."

        msg.contains("too many requests") ||
        msg.contains("too many attempts") ||
        msg.contains("temporarily disabled") ->
            "Muitas tentativas. Aguarde alguns minutos e tente novamente."

        msg.contains("weak password") ->
            "Senha muito fraca. Use ao menos 6 caracteres."

        msg.contains("email already in use") ->
            "Este e-mail já está cadastrado. Faça login ou recupere sua senha."

        msg.contains("user disabled") ->
            "Esta conta foi desativada. Entre em contato com o suporte."

        else -> "Erro ao entrar. Verifique suas credenciais e tente novamente."
    }
}
