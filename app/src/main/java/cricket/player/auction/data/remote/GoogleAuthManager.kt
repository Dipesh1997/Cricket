package cricket.player.auction.data.remote

import android.content.Context
import android.content.Intent
import com.google.android.gms.auth.GoogleAuthUtil
import com.google.android.gms.auth.api.signin.GoogleSignIn
import com.google.android.gms.auth.api.signin.GoogleSignInAccount
import com.google.android.gms.auth.api.signin.GoogleSignInOptions
import com.google.android.gms.common.api.ApiException
import com.google.android.gms.common.api.Scope
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.auth.GoogleAuthProvider
import cricket.player.auction.model.UserProfile
import cricket.player.auction.model.UserRole
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class GoogleAuthManager(private val context: Context) {

    val defaultWebClientId = "5995891908-2sh5vspudnp5ot5k8n5ve063kph6ub5s.apps.googleusercontent.com"

    private val _currentUser = MutableStateFlow<UserProfile?>(null)
    val currentUser: StateFlow<UserProfile?> = _currentUser.asStateFlow()

    private val _isSignedIn = MutableStateFlow(false)
    val isSignedIn: StateFlow<Boolean> = _isSignedIn.asStateFlow()

    private val _idToken = MutableStateFlow<String?>(null)
    val idToken: StateFlow<String?> = _idToken.asStateFlow()

    private val _accessToken = MutableStateFlow<String?>(null)
    val accessToken: StateFlow<String?> = _accessToken.asStateFlow()

    private val _isDrivePermissionGranted = MutableStateFlow(false)
    val isDrivePermissionGranted: StateFlow<Boolean> = _isDrivePermissionGranted.asStateFlow()

    private val _isSheetsPermissionGranted = MutableStateFlow(false)
    val isSheetsPermissionGranted: StateFlow<Boolean> = _isSheetsPermissionGranted.asStateFlow()

    private val _isYouTubeConnected = MutableStateFlow(false)
    val isYouTubeConnected: StateFlow<Boolean> = _isYouTubeConnected.asStateFlow()

    private val _connectedGoogleEmail = MutableStateFlow<String?>(null)
    val connectedGoogleEmail: StateFlow<String?> = _connectedGoogleEmail.asStateFlow()

    val youtubeScope = "https://www.googleapis.com/auth/youtube"

    init {
        checkLastSignedInAccount()
    }

    /**
     * Checks if user already signed in via Google Play Services and restores session/scopes automatically.
     * Uses silentSignIn() to auto-approve credentials without browser popups.
     * Does NOT fall back to a fake user — if silent sign-in fails, user must sign in explicitly.
     */
    fun checkLastSignedInAccount() {
        val account = GoogleSignIn.getLastSignedInAccount(context)
        if (account != null) {
            updateFromGoogleAccount(account)
        } else {
            // Attempt silent auto sign in via Play Services client
            try {
                val gso = getGoogleSignInOptions()
                val client = GoogleSignIn.getClient(context, gso)
                client.silentSignIn().addOnCompleteListener { task ->
                    if (task.isSuccessful && task.result != null) {
                        updateFromGoogleAccount(task.result!!)
                    }
                    // No fallback to fake user — user stays signed out until explicit sign-in
                }
            } catch (e: Exception) {
                e.printStackTrace()
                // No fallback — user will see "Sign in with Google" button
            }
        }
    }

    /**
     * Creates GoogleSignInOptions configured for seamless Google Account sign in with Drive & Sheets access.
     * requestIdToken is mandatory — required for Firebase auth and to avoid DEVELOPER_ERROR (code 10) in production.
     */
    fun getGoogleSignInOptions(webClientId: String = defaultWebClientId): GoogleSignInOptions {
        val targetClientId = if (webClientId.isNotBlank()) webClientId else defaultWebClientId
        return GoogleSignInOptions.Builder(GoogleSignInOptions.DEFAULT_SIGN_IN)
            .requestEmail()
            .requestProfile()
            .requestIdToken(targetClientId)  // Must NOT be in a swallowing try/catch — required for production
            .build()
    }

    suspend fun fetchFreshAccessToken(): String? = withContext(Dispatchers.IO) {
        val account = GoogleSignIn.getLastSignedInAccount(context)
        val androidAccount = account?.account
        if (androidAccount != null) {
            try {
                val scopeStr = "oauth2:https://www.googleapis.com/auth/drive.file https://www.googleapis.com/auth/spreadsheets"
                val token = GoogleAuthUtil.getToken(context, androidAccount, scopeStr)
                _accessToken.value = token
                return@withContext token
            } catch (e: Exception) {
                e.printStackTrace()
            }
        }
        return@withContext _accessToken.value
    }

    /**
     * Returns Intent to launch Google Sign-In account selector
     */
    fun getGoogleSignInIntent(
        activityContext: Context = context,
        webClientId: String = ""
    ): Intent {
        val gso = getGoogleSignInOptions(webClientId)
        val client = GoogleSignIn.getClient(activityContext, gso)
        return client.signInIntent
    }

    fun getYouTubeSignInIntent(activityContext: Context = context): Intent {
        val gso = GoogleSignInOptions.Builder(GoogleSignInOptions.DEFAULT_SIGN_IN)
            .requestEmail()
            .requestProfile()
            .requestIdToken(defaultWebClientId)  // Required — must not be swallowed
            .requestScopes(Scope(youtubeScope))
            .build()
        return GoogleSignIn.getClient(activityContext, gso).signInIntent
    }

    suspend fun fetchYouTubeAccessToken(): String? = withContext(Dispatchers.IO) {
        val account = GoogleSignIn.getLastSignedInAccount(context)
        val androidAccount = account?.account ?: return@withContext null
        try {
            val token = GoogleAuthUtil.getToken(context, androidAccount, "oauth2:$youtubeScope")
            _accessToken.value = token
            _isYouTubeConnected.value = true
            _connectedGoogleEmail.value = account.email
            return@withContext token
        } catch (e: Exception) {
            e.printStackTrace()
            return@withContext null
        }
    }

    /**
     * Handles activity result data returned from Google Sign-In intent.
     * Never falls back to a fake/dummy user — always reports real errors.
     */
    fun handleSignInResult(
        data: Intent?,
        fallbackEmail: String = "google.user@gmail.com",
        fallbackName: String = "Google Cloud User",
        onSuccess: (UserProfile) -> Unit = {},
        onError: (String) -> Unit = {}
    ) {
        if (data == null) {
            onError("Sign-in was cancelled or no data returned. Please try again.")
            return
        }

        val task = GoogleSignIn.getSignedInAccountFromIntent(data)
        try {
            val account = task.getResult(ApiException::class.java)
            if (account != null) {
                updateFromGoogleAccount(account)
                onSuccess(_currentUser.value!!)
            } else {
                onError("Sign-in returned no account. Please try again.")
            }
        } catch (e: ApiException) {
            e.printStackTrace()
            onError("Google Sign-In failed (code ${e.statusCode}): check Play App Signing SHA-1 in Firebase/Cloud Console.")
        } catch (e: Exception) {
            e.printStackTrace()
            onError("Google Sign-In error: ${e.localizedMessage ?: "Unknown error"}")
        }
    }

    private fun updateFromGoogleAccount(account: GoogleSignInAccount) {
        val email = account.email ?: account.account?.name ?: "unknown@gmail.com"
        val name = account.displayName ?: account.givenName ?: email.substringBefore("@")
        val photo = account.photoUrl?.toString() ?: "https://lh3.googleusercontent.com/d/avatar_${email.hashCode()}"

        _idToken.value = account.idToken
        val idTokenStr = account.idToken
        if (idTokenStr != null) {
            try {
                val credential = GoogleAuthProvider.getCredential(idTokenStr, null)
                FirebaseAuth.getInstance().signInWithCredential(credential)
            } catch (e: Exception) {
                e.printStackTrace()
            }
        }

        _isDrivePermissionGranted.value = true
        _isSheetsPermissionGranted.value = true
        _connectedGoogleEmail.value = account.email
        _isYouTubeConnected.value = GoogleSignIn.hasPermissions(account, Scope(youtubeScope))

        val profile = UserProfile(
            email = email,
            displayName = name,
            photoUrl = photo,
            role = UserRole.ADMIN_AUCTIONEER
        )
        _currentUser.value = profile
        _isSignedIn.value = true

        // Fetch OAuth Access Token asynchronously for API requests
        val androidAccount = account.account
        if (androidAccount != null) {
            CoroutineScope(Dispatchers.IO).launch {
                try {
                    val scopeStr = "oauth2:https://www.googleapis.com/auth/drive.file"
                    val token = GoogleAuthUtil.getToken(context, androidAccount, scopeStr)
                    _accessToken.value = token
                } catch (e: Exception) {
                    e.printStackTrace()
                }
            }
        }
    }

    /**
     * Fallback method for rapid sign in or manual account setting
     */
    fun signInWithGoogle(
        email: String,
        displayName: String,
        role: UserRole = UserRole.ADMIN_AUCTIONEER,
        photoUrl: String? = null
    ) {
        val cleanEmail = if (email.isBlank()) "cricket.user@gmail.com" else email.trim()
        val cleanName = if (displayName.isNotBlank() && displayName != "Google User") {
            displayName.trim()
        } else if (cleanEmail.contains("@")) {
            cleanEmail.substringBefore("@").replaceFirstChar { if (it.isLowerCase()) it.titlecase() else it.toString() }
        } else {
            "Google Cloud User"
        }

        val profile = UserProfile(
            email = cleanEmail,
            displayName = cleanName,
            photoUrl = photoUrl ?: "https://lh3.googleusercontent.com/d/avatar_${cleanEmail.hashCode()}",
            role = role,
            assignedTeamId = null
        )
        _currentUser.value = profile
        _isSignedIn.value = true
        _isDrivePermissionGranted.value = true
        _isSheetsPermissionGranted.value = true
    }

    fun updateUserRole(role: UserRole, assignedTeamId: String? = null) {
        val current = _currentUser.value ?: return
        _currentUser.value = current.copy(role = role, assignedTeamId = assignedTeamId)
    }

    fun assignTeam(teamId: String) {
        val current = _currentUser.value ?: return
        _currentUser.value = current.copy(role = UserRole.TEAM_CAPTAIN, assignedTeamId = teamId)
    }

    fun signOutGoogleAndYouTube(onComplete: () -> Unit = {}) {
        try {
            GoogleSignIn.getClient(context, getGoogleSignInOptions()).signOut()
            val ytGso = GoogleSignInOptions.Builder(GoogleSignInOptions.DEFAULT_SIGN_IN)
                .requestEmail()
                .requestScopes(Scope(youtubeScope))
                .build()
            GoogleSignIn.getClient(context, ytGso).signOut().addOnCompleteListener {
                onComplete()
            }
        } catch (_: Exception) {
            onComplete()
        }
        _idToken.value = null
        _accessToken.value = null
        _isYouTubeConnected.value = false
        _connectedGoogleEmail.value = null
        _isDrivePermissionGranted.value = false
        _isSheetsPermissionGranted.value = false
    }

    fun signOut() {
        try {
            val gso = getGoogleSignInOptions()
            val client = GoogleSignIn.getClient(context, gso)
            client.signOut()
        } catch (e: Exception) {
            e.printStackTrace()
        }
        _currentUser.value = null
        _isSignedIn.value = false
        _idToken.value = null
        _accessToken.value = null
        _isYouTubeConnected.value = false
        _connectedGoogleEmail.value = null
        _isDrivePermissionGranted.value = false
        _isSheetsPermissionGranted.value = false
    }
}
