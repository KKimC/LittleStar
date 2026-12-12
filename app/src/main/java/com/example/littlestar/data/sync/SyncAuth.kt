package com.example.littlestar.data.sync

import android.content.Context
import com.google.firebase.FirebaseApp
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.auth.GoogleAuthProvider
import kotlinx.coroutines.tasks.await

/**
 * Firebase 인증 보조. google-services.json이 없으면 모든 기능이 안전하게 비활성 상태가 된다.
 */
class SyncAuth(private val context: Context, private val firebaseApp: FirebaseApp? = null) {

    private fun app(): FirebaseApp? = firebaseApp ?: FirebaseApp.getApps(context).firstOrNull { it.name == FirebaseApp.DEFAULT_APP_NAME }

    fun isConfigured(): Boolean = app() != null

    fun isSignedIn(): Boolean = runCatching {
        val firebaseApp = app() ?: return false
        FirebaseAuth.getInstance(firebaseApp).currentUser != null
    }.getOrDefault(false)

    fun email(): String? = runCatching {
        val firebaseApp = app() ?: return null
        FirebaseAuth.getInstance(firebaseApp).currentUser?.email
    }.getOrNull()

    fun uid(): String? = runCatching {
        val firebaseApp = app() ?: return null
        FirebaseAuth.getInstance(firebaseApp).currentUser?.uid
    }.getOrNull()

    /**
     * google-services.json에 웹 OAuth 클라이언트가 있으면 생성되는
     * `default_web_client_id` 리소스를 컴파일 타임 참조 없이 읽는다.
     */
    fun webClientId(): String? {
        val resId = context.resources.getIdentifier(
            "default_web_client_id", "string", context.packageName
        )
        if (resId == 0) return null
        return runCatching { context.getString(resId) }.getOrNull()
    }

    suspend fun signInWithGoogleIdToken(idToken: String): Result<Unit> = runCatching {
        val firebaseApp = requireNotNull(app()) { "Firebase 설정이 없습니다." }
        val credential = GoogleAuthProvider.getCredential(idToken, null)
        FirebaseAuth.getInstance(firebaseApp).signInWithCredential(credential).await()
        Unit
    }

    fun signOut() {
        runCatching {
            app()?.let { FirebaseAuth.getInstance(it).signOut() }
        }
    }
}
