package com.example

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.credentials.CredentialManager
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.example.core.domain.DeviceRole
import com.example.data.local.LocalDevicePreferences
import com.example.feature.auth.AuthScreen
import com.example.feature.auth.RoleSelectionScreen
import com.example.feature.auth.signOutSafely
import com.example.feature.child.ChildDeviceViewModel
import com.example.feature.child.ChildFlowScreen
import com.example.feature.parent.ParentDashboardScreen
import com.example.feature.parent.ParentDashboardViewModel
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.ui.Alignment
import androidx.compose.ui.unit.dp
import com.example.ui.components.EmptyIllustrationCard
import com.example.ui.theme.KidGuardProTheme
import com.google.firebase.Firebase
import com.google.firebase.FirebaseApp
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.auth.FirebaseUser
import com.google.firebase.auth.auth
import kotlinx.coroutines.launch

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        val app = applicationContext as KidGuardApplication
        setContent {
            KidGuardRootApp(app = app)
        }
    }
}

@Composable
private fun KidGuardRootApp(app: KidGuardApplication) {
    val prefs by app.preferencesStore.preferencesFlow.collectAsStateWithLifecycle(
        initialValue = LocalDevicePreferences()
    )
    val context = LocalContext.current
    val firebaseReady = remember(context) { FirebaseApp.getApps(context).isNotEmpty() }

    KidGuardProTheme(themePreference = prefs.themePreference) {
        Surface(modifier = Modifier.fillMaxSize()) {
            if (!firebaseReady) {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .safeDrawingPadding()
                        .padding(24.dp),
                    contentAlignment = Alignment.Center
                ) {
                    EmptyIllustrationCard(
                        title = "Firebase Setup Required",
                        subtitle = "This APK was built without app/google-services.json. Add GOOGLE_SERVICES_JSON in your GitHub Actions repository secrets (and optionally DEBUG_KEYSTORE_BASE64) and re-run the workflow to enable Google Sign-In and family sync."
                    )
                }
                return@Surface
            }

            val scope = rememberCoroutineScope()
            val credentialManager = remember(context) { CredentialManager.create(context) }

            var currentUser by remember { mutableStateOf<FirebaseUser?>(Firebase.auth.currentUser) }
            var isSettingRole by remember { mutableStateOf(false) }

            DisposableEffect(Unit) {
                val listener = FirebaseAuth.AuthStateListener { auth ->
                    currentUser = auth.currentUser
                }
                Firebase.auth.addAuthStateListener(listener)
                onDispose { Firebase.auth.removeAuthStateListener(listener) }
            }

            val user = currentUser
            if (user == null) {
                AuthScreen(
                    onAuthSuccess = {
                        currentUser = Firebase.auth.currentUser
                    }
                )
            } else {
                val uid = user.uid
                key(uid) {
                    when (prefs.role) {
                        DeviceRole.UNSET -> {
                            RoleSelectionScreen(
                                userDisplayName = user.displayName.orEmpty(),
                                userEmail = user.email.orEmpty(),
                                isBusy = isSettingRole,
                                onSelectRole = { selectedRole ->
                                    scope.launch {
                                        isSettingRole = true
                                        app.firestoreRepository.ensureUserAndProfile(selectedRole)
                                        app.preferencesStore.setRole(selectedRole)
                                        isSettingRole = false
                                    }
                                },
                                onSignOut = {
                                    signOutSafely(credentialManager, scope) {
                                        currentUser = null
                                    }
                                }
                            )
                        }

                        DeviceRole.PARENT -> {
                            val parentVm: ParentDashboardViewModel = viewModel(
                                key = "parent_$uid",
                                factory = viewModelFactory {
                                    initializer {
                                        ParentDashboardViewModel(
                                            repository = app.firestoreRepository,
                                            parentUid = uid,
                                        )
                                    }
                                }
                            )
                            ParentDashboardScreen(
                                viewModel = parentVm,
                                userDisplayName = user.displayName.orEmpty(),
                                userEmail = user.email.orEmpty(),
                                themePreference = prefs.themePreference,
                                onChangeTheme = { theme ->
                                    scope.launch { app.preferencesStore.setThemePreference(theme) }
                                },
                                onSwitchRole = {
                                    scope.launch { app.preferencesStore.setRole(DeviceRole.UNSET) }
                                },
                                onSignOut = {
                                    signOutSafely(credentialManager, scope) {
                                        currentUser = null
                                    }
                                }
                            )
                        }

                        DeviceRole.CHILD -> {
                            val childVm: ChildDeviceViewModel = viewModel(
                                key = "child_$uid",
                                factory = viewModelFactory {
                                    initializer {
                                        ChildDeviceViewModel(
                                            app = app,
                                            childUid = uid,
                                        )
                                    }
                                }
                            )
                            ChildFlowScreen(
                                viewModel = childVm,
                                onSwitchToRoleSelection = {
                                    scope.launch { app.preferencesStore.setRole(DeviceRole.UNSET) }
                                },
                                onSignOut = {
                                    signOutSafely(credentialManager, scope) {
                                        currentUser = null
                                    }
                                }
                            )
                        }
                    }
                }
            }
        }
    }
}
