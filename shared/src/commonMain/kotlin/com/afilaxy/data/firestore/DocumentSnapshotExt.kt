package com.afilaxy.data.firestore

import dev.gitlive.firebase.firestore.DocumentSnapshot

/**
 * Lê um campo do documento e devolve null quando ele não existe ou tem um tipo
 * incompatível (ex.: número gravado como Double por uma versão antiga e lido como Long).
 *
 * Centraliza o `try { doc.get<T?>(campo) } catch { null }` que se repetia nos repositórios.
 * Use só para campos opcionais: um campo obrigatório que vem null deve ser tratado por quem
 * chama, não mascarado aqui.
 */
@Suppress("SwallowedException") // campo ausente/incompatível é o caso esperado, não um erro
inline fun <reified T> DocumentSnapshot.getOrNull(field: String): T? =
    try {
        get<T?>(field)
    } catch (e: Exception) {
        null
    }
