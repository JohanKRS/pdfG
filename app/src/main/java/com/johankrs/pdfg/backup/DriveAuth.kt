package com.johankrs.pdfg.backup

import android.accounts.Account
import android.content.Context
import com.google.android.gms.auth.api.identity.AuthorizationRequest
import com.google.android.gms.auth.api.identity.AuthorizationResult
import com.google.android.gms.auth.api.identity.Identity
import com.google.android.gms.common.api.Scope
import kotlinx.coroutines.tasks.await

/**
 * Autorização do Google Drive pela API oficial do Google Play Services.
 * Não há segredo no código: o Google reconhece o app pelo nome do pacote +
 * SHA-1 da assinatura, cadastrados no Google Cloud do usuário.
 */
object DriveAuth {
    const val SCOPE_DRIVE_FILE = "https://www.googleapis.com/auth/drive.file"

    fun request(account: String?): AuthorizationRequest {
        val b = AuthorizationRequest.builder().setRequestedScopes(listOf(Scope(SCOPE_DRIVE_FILE)))
        if (!account.isNullOrBlank()) b.setAccount(Account(account, "com.google"))
        return b.build()
    }

    suspend fun authorize(ctx: Context, account: String?): AuthorizationResult =
        Identity.getAuthorizationClient(ctx).authorize(request(account)).await()

    /** Token sem interação (para o backup em segundo plano). Nulo se for preciso reconectar. */
    suspend fun tokenSilently(ctx: Context, account: String?): String? {
        val r = authorize(ctx, account)
        return if (r.hasResolution()) null else r.accessToken
    }
}
