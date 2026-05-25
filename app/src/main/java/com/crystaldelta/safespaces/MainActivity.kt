package com.crystaldelta.safespaces

import android.os.Bundle
import android.webkit.CookieManager
import android.widget.Toast
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.fragment.app.FragmentActivity
import androidx.navigation.NavHostController
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import com.crystaldelta.safespaces.ui.theme.SafeSpacesTheme
import com.crystaldelta.safespaces.utils.BiometricResult
import com.crystaldelta.safespaces.utils.BiometricUtils
import com.crystaldelta.safespaces.utils.Route
import com.crystaldelta.safespaces.utils.SecureCookieStore
import com.crystaldelta.safespaces.view.HomeScreen
import com.crystaldelta.safespaces.view.SplashScreen
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class MainActivity : FragmentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            SafeSpacesTheme {
                MyApp()
            }
        }
    }
}

@Composable
fun MyApp() {
    val navController: NavHostController = rememberNavController()
    val snackBarHostState = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()

    Scaffold(
        modifier = Modifier.imePadding(),
        snackbarHost = {
            SnackbarHost(snackBarHostState)
        },
    ) { paddingValues ->
        NavHost(
            navController = navController,
            startDestination = Route.SPLASH,
            modifier = Modifier.padding(paddingValues),
        ) {
            composable(Route.SPLASH) {
                SplashScreen {
                    navController.navigate(Route.HOME) {
                        popUpTo(Route.SPLASH) { inclusive = true }
                    }
                }
            }

            composable(Route.HOME) {
                val context = LocalContext.current
                var showHome by remember { mutableStateOf(false) }
                // Whether biometric has been triggered already (avoid re-trigger on recompose)
                var biometricTriggered by remember { mutableStateOf(false) }

                // Helper to clear session and show home
                fun clearAndShowHome(message: String) {
                    scope.launch {
                        SecureCookieStore.clearCookies(context)
                        CookieManager.getInstance().removeAllCookies(null)
                        CookieManager.getInstance().flush()
                        Toast.makeText(context, message, Toast.LENGTH_LONG).show()
                        showHome = true
                    }
                }

                LaunchedEffect(Unit) {
                    // Check if a stored session exists AND is still valid (not expired)
                    val sessionValid = SecureCookieStore.isSessionValid(context)

                    if (!sessionValid) {
                        // Expired or missing — wipe everything so the WebView starts fresh at login
                        SecureCookieStore.clearCookies(context)
                        CookieManager.getInstance().removeAllCookies(null)
                        CookieManager.getInstance().flush()
                        showHome = true
                        return@LaunchedEffect
                    }

                    // Valid session — gate behind biometrics
                    if (BiometricUtils.canAuthenticate(context) && !biometricTriggered) {
                        biometricTriggered = true

                        // BiometricPrompt MUST be called on the main thread
                        withContext(Dispatchers.Main) {
                            BiometricUtils.authenticate(
                                context = context,
                                onResult = { result ->
                                    when (result) {
                                        BiometricResult.SUCCESS -> {
                                            showHome = true
                                        }

                                        BiometricResult.CANCELLED_BY_USER,
                                        BiometricResult.FALLBACK,
                                        -> {
                                            clearAndShowHome("Authentication cancelled. Please sign in again.")
                                        }

                                        BiometricResult.LOCKED -> {
                                            clearAndShowHome("Biometric locked. Please sign in again.")
                                        }

                                        BiometricResult.NOT_ENROLLED -> {
                                            clearAndShowHome("Biometric not set up. Please enable in Settings and sign in again.")
                                        }

                                        BiometricResult.NOT_AVAILABLE -> {
                                            clearAndShowHome("Biometric not available. Please log in manually.")
                                        }

                                        BiometricResult.PASSCODE_NOT_SET -> {
                                            clearAndShowHome("Device passcode required. Please log in manually.")
                                        }

                                        BiometricResult.FAILED -> {
                                            clearAndShowHome("Authentication failed. Please sign in again.")
                                        }
                                    }
                                },
                            )
                        }
                    } else if (!BiometricUtils.canAuthenticate(context)) {
                        // No biometric available — skip biometric, load directly
                        showHome = true
                    }
                }

                if (showHome) {
                    HomeScreen()
                }
            }
        }
    }
}
