package jp.healthsync.daily.drive

import android.content.Context
import com.google.android.gms.auth.api.identity.AuthorizationRequest
import com.google.android.gms.auth.api.identity.AuthorizationResult
import com.google.android.gms.auth.api.identity.Identity
import com.google.android.gms.common.api.Scope
import com.google.android.gms.tasks.Tasks
import java.util.concurrent.TimeUnit
import jp.healthsync.daily.location.DRIVE_FILE_SCOPE

sealed class DriveAuthResult {
    data class Token(val accessToken: String) : DriveAuthResult()
    data class NeedsConsent(val result: AuthorizationResult) : DriveAuthResult()
    data class Failed(val message: String) : DriveAuthResult()
}

object DriveAuth {
    fun request(): AuthorizationRequest {
        return AuthorizationRequest.builder()
            .setRequestedScopes(listOf(Scope(DRIVE_FILE_SCOPE)))
            .build()
    }

    fun authorizeBlocking(context: Context): DriveAuthResult {
        return try {
            val result = Tasks.await(
                Identity.getAuthorizationClient(context).authorize(request()),
                30,
                TimeUnit.SECONDS,
            )
            interpret(result)
        } catch (error: Exception) {
            DriveAuthResult.Failed(error.message ?: "Google の認可に失敗しました")
        }
    }

    fun interpret(result: AuthorizationResult): DriveAuthResult {
        if (result.hasResolution()) return DriveAuthResult.NeedsConsent(result)
        val token = result.accessToken
        if (token.isNullOrBlank()) return DriveAuthResult.Failed("Drive のアクセストークンを取得できませんでした")
        return DriveAuthResult.Token(token)
    }

    fun clearToken(context: Context, token: String) {
        try {
            Tasks.await(
                Identity.getAuthorizationClient(context).clearToken(
                    com.google.android.gms.auth.api.identity.ClearTokenRequest.builder()
                        .setToken(token)
                        .build(),
                ),
                15,
                TimeUnit.SECONDS,
            )
        } catch (_: Exception) {
            // Next authorize() will fetch a fresh token.
        }
    }
}
