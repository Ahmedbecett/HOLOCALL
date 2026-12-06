package com.holocall.app.presentation.navigation

import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.navigation.NavHostController
import androidx.navigation.NavType
import androidx.navigation.navArgument
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import com.holocall.app.presentation.call.CallActivity
import com.holocall.app.presentation.navigation.route.AuthRoutes
import com.holocall.app.presentation.navigation.route.MainRoutes
import com.holocall.app.presentation.splash.SplashScreen
import com.holocall.app.presentation.welcome.WelcomeScreen
import com.holocall.auth.presentation.login.LoginScreen
import com.holocall.auth.presentation.login.LoginViewModel
import com.holocall.auth.presentation.register.RegisterScreen
import com.holocall.auth.presentation.register.RegisterViewModel
import com.holocall.calls.presentation.CallsScreen
import com.holocall.calls.presentation.CallsViewModel
import com.holocall.ai.presentation.AiCompanionScreen
import com.holocall.contacts.presentation.ContactsScreen
import com.holocall.contacts.presentation.ContactsViewModel
import com.holocall.home.presentation.HomeScreen
import com.holocall.home.presentation.HomeViewModel
import com.holocall.messages.presentation.MessagesScreen
import com.holocall.messages.presentation.MessagesViewModel
import com.holocall.profile.presentation.AvatarCreationScreen
import com.holocall.profile.presentation.AvatarCustomizationScreen
import com.holocall.profile.presentation.AvatarPreviewScreen
import com.holocall.profile.presentation.ProfileScreen
import com.holocall.profile.presentation.ProfileViewModel
import com.holocall.profile.presentation.PublicProfileScreen
import com.holocall.profile.presentation.PublicProfileViewModel
import com.holocall.settings.presentation.SettingsScreen
import com.holocall.settings.presentation.SettingsViewModel
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first

/**
 * Main navigation host for the HOLOCALL application.
 * Manages all navigation between screens. Every screen gets its Hilt
 * ViewModel injected here so the UI is fully API-backed.
 */
@Composable
fun HolocallNavHost(
    navController: NavHostController = rememberNavController(),
) {
    // Root-cause fix companion: when the token refresh chain decides the
    // session is truly dead, sign out to Welcome with a friendly notice.
    val sessionViewModel: SessionViewModel = hiltViewModel()
    val sessionScope = androidx.compose.runtime.rememberCoroutineScope()
    val context = androidx.compose.ui.platform.LocalContext.current
    androidx.compose.runtime.LaunchedEffect(Unit) {
        sessionViewModel.sessionExpired.collect {
            // If the user is already on an authentication screen there is
            // nothing to sign out of — showing "session expired" there was a
            // confusing, repeating toast.
            val current = navController.currentDestination?.route.orEmpty()
            val authRoutes = setOf(
                AuthRoutes.Splash.route,
                AuthRoutes.Welcome.route,
                AuthRoutes.Login.route,
                AuthRoutes.Register.route,
                AuthRoutes.ForgotPassword.route,
            )
            val alreadySignedOut = current in authRoutes
            if (alreadySignedOut) return@collect

            android.widget.Toast.makeText(
                context,
                "انتهت صلاحية الجلسة (أسبوع كامل) — سجّل الدخول من جديد",
                android.widget.Toast.LENGTH_LONG,
            ).show()
            navController.navigate(AuthRoutes.Welcome.route) {
                popUpTo(0) { inclusive = true }
            }
        }
    }

    // Tapping a message notification cold-starts through Splash. Hold the
    // destination until authentication has resolved, then open the actual chat.
    androidx.compose.runtime.LaunchedEffect(Unit) {
        com.holocall.app.service.NotificationNavigation.target
            .filterNotNull()
            .collect { target ->
                val authRoutes = setOf(
                    AuthRoutes.Splash.route,
                    AuthRoutes.Welcome.route,
                    AuthRoutes.Login.route,
                    AuthRoutes.Register.route,
                    AuthRoutes.ForgotPassword.route,
                    AuthRoutes.PhoneLogin.route,
                )
                navController.currentBackStackEntryFlow.first { entry ->
                    entry.destination.route !in authRoutes
                }
                navController.navigate(
                    MainRoutes.Chat.create(target.conversationId, target.peerId, target.peerName),
                ) { launchSingleTop = true }
                com.holocall.app.service.NotificationNavigation.consume(target)
            }
    }

    // Outgoing-call failures (not friends yet, peer busy, offline) are shown
    // here, above every screen: previously the buttons just did nothing.
    val callSnackbarHost = androidx.compose.runtime.remember { androidx.compose.material3.SnackbarHostState() }
    androidx.compose.runtime.LaunchedEffect(Unit) {
        com.holocall.design.components.CallStartBus.messages.collect { message ->
            callSnackbarHost.showSnackbar(message)
        }
    }

    androidx.compose.foundation.layout.Box(androidx.compose.ui.Modifier.fillMaxSize()) {
    NavHost(
        navController = navController,
        startDestination = AuthRoutes.Splash.route,
    ) {
        // Authentication flow
        composable(AuthRoutes.Splash.route) {
            SplashScreen(
                onNavigateToWelcome = {
                    navController.navigate(AuthRoutes.Welcome.route) {
                        popUpTo(AuthRoutes.Splash.route) { inclusive = true }
                    }
                },
                onNavigateToHome = {
                    navController.navigate(MainRoutes.Home.route) {
                        popUpTo(AuthRoutes.Splash.route) { inclusive = true }
                    }
                },
                checkSession = {
                    // Real session check: tokens on the device → Home.
                    // (Was hard-coded `false`, killing auto-login forever.)
                    sessionViewModel.hasSession()
                },
            )
        }

        composable(AuthRoutes.Welcome.route) {
            WelcomeScreen(
                onLogin = {
                    navController.navigate(AuthRoutes.Login.route)
                },
                onRegister = {
                    navController.navigate(AuthRoutes.Register.route)
                },
            )
        }

        composable(AuthRoutes.Register.route) {
            val registerViewModel: RegisterViewModel = hiltViewModel()
            RegisterScreen(
                viewModel = registerViewModel,
                onRegisterSuccess = {
                    navController.navigate(MainRoutes.Home.route) {
                        popUpTo(AuthRoutes.Welcome.route) { inclusive = true }
                    }
                },
                onNavigateToLogin = {
                    navController.popBackStack()
                },
            )
        }

        composable(AuthRoutes.Login.route) {
            val loginViewModel: LoginViewModel = hiltViewModel()
            LoginScreen(
                viewModel = loginViewModel,
                onLoginSuccess = {
                    navController.navigate(MainRoutes.Home.route) {
                        popUpTo(AuthRoutes.Welcome.route) { inclusive = true }
                    }
                },
                onNavigateToRegister = {
                    navController.navigate(AuthRoutes.Register.route)
                },
                onForgotPassword = {
                    navController.navigate(AuthRoutes.ForgotPassword.route)
                },
                onPhoneLogin = {
                    navController.navigate(AuthRoutes.PhoneLogin.route)
                },
            )
        }

        composable(AuthRoutes.PhoneLogin.route) {
            com.holocall.auth.presentation.login.PhoneLoginScreen(
                onSignedIn = {
                    navController.navigate(MainRoutes.Home.route) {
                        popUpTo(AuthRoutes.Welcome.route) { inclusive = true }
                    }
                },
                onBack = { navController.popBackStack() },
            )
        }


/** Messenger-style tab navigation: single-top over the Home root, state preserved. */
fun navigateToTab(
    navController: androidx.navigation.NavHostController,
    tab: String,
) {
    val route = when (tab) {
        com.holocall.design.components.NavTabs.CONTACTS -> MainRoutes.Contacts.route
        com.holocall.design.components.NavTabs.CALLS -> MainRoutes.Calls.route
        com.holocall.design.components.NavTabs.MESSAGES -> MainRoutes.Messages.route
        com.holocall.design.components.NavTabs.PROFILE -> MainRoutes.Profile.route
        else -> MainRoutes.Home.route
    }
    navController.navigate(route) {
        launchSingleTop = true
        popUpTo(MainRoutes.Home.route) { saveState = true; inclusive = false }
        restoreState = true
    }
}

        // Main app flow
        composable(MainRoutes.Home.route) {
            val homeViewModel: HomeViewModel = hiltViewModel()
            HomeScreen(
                selectedTab = com.holocall.design.components.NavTabs.HOME,
                onNavigateTab = { navigateToTab(navController, it) },
                viewModel = homeViewModel,
                onNavigateToContacts = {
                    navController.navigate(MainRoutes.Contacts.route)
                },
                onNavigateToProfile = {
                    navController.navigate(MainRoutes.Profile.route)
                },
                onNavigateToSettings = {
                    navController.navigate(MainRoutes.Settings.route)
                },
                onOpenMoments = {
                    navController.navigate(MainRoutes.Moments.route)
                },
                onOpenAiCompanion = {
                    navController.navigate(MainRoutes.AiCompanion.route)
                },
                onOpenPublicProfile = { userId ->
                    navController.navigate(MainRoutes.PublicProfile.create(userId))
                },
                onOpenConversation = { conversationId, peerId, peerName ->
                    navController.navigate(MainRoutes.Chat.create(conversationId, peerId, peerName))
                },
            )
        }

        composable(MainRoutes.Contacts.route) {
            val contactsCallViewModel: HomeViewModel = hiltViewModel()
            val contactsViewModel: com.holocall.contacts.presentation.ContactsViewModel = hiltViewModel()
            ContactsScreen(
                selectedTab = com.holocall.design.components.NavTabs.CONTACTS,
                onNavigateTab = { navigateToTab(navController, it) },
                viewModel = hiltViewModel(),
                onStartCall = { contactId, callMode ->
                    // Same flow as Home: create the call on the backend
                    // (row + FCM push), then open the call screen as caller.
                    contactsCallViewModel.startCall(contactId, callMode) { call ->
                        navController.context.startActivity(
                            CallActivity.createIntent(
                                context = navController.context,
                                callId = call.callId,
                                contactId = contactId,
                                contactName = "",
                                callType = callMode,
                                isCaller = true,
                            ),
                        )
                    }
                },
                onStartChat = { contactId ->
                    // Real DM: create-or-reuse the DIRECT conversation, then open it.
                    contactsViewModel.openDirectChat(contactId) { conversationId ->
                        navController.navigate(MainRoutes.Chat.create(conversationId, contactId, ""))
                    }
                },
                onAddFriend = {
                    navController.navigate(MainRoutes.AddFriend.route)
                },
                onGroupCreated = { conversationId, groupName ->
                    navController.navigate(
                        MainRoutes.Chat.create(conversationId, "", groupName),
                    )
                },
                onFriendRequestClick = {
                    navController.navigate(MainRoutes.FriendRequests.route)
                },
                onContactClick = { contactId ->
                    navController.navigate(MainRoutes.PublicProfile.create(contactId))
                },
            )
        }

        composable(MainRoutes.Calls.route) {
            val callsCallViewModel: HomeViewModel = hiltViewModel()
            CallsScreen(
                selectedTab = com.holocall.design.components.NavTabs.CALLS,
                onNavigateTab = { navigateToTab(navController, it) },
                viewModel = hiltViewModel(),
                onCallContact = { contactId, callMode ->
                    callsCallViewModel.startCall(contactId, callMode) { call ->
                        navController.context.startActivity(
                            CallActivity.createIntent(
                                context = navController.context,
                                callId = call.callId,
                                contactId = contactId,
                                contactName = "",
                                callType = callMode,
                                isCaller = true,
                            ),
                        )
                    }
                },
                onNavigateToContacts = {
                    navController.navigate(MainRoutes.Contacts.route)
                },
            )
        }

        composable(MainRoutes.AiCompanion.route) {
            // SYSTEM A — AI 3D companion. Its own space: no contacts, no calls.
            AiCompanionScreen(onBack = { navController.popBackStack() })
        }

        composable(MainRoutes.Messages.route) {
            MessagesScreen(
                selectedTab = com.holocall.design.components.NavTabs.MESSAGES,
                onNavigateTab = { navigateToTab(navController, it) },
                viewModel = hiltViewModel(),
                onOpenConversation = { conversationId, peerId, peerName ->
                    navController.navigate(MainRoutes.Chat.create(conversationId, peerId, peerName))
                },
                onNewMessage = {
                    navController.navigate(MainRoutes.Contacts.route)
                },
            )
        }

        // Chat detail: text + voice notes + location sharing
        composable(
            MainRoutes.Chat.route,
            arguments = listOf(
                androidx.navigation.navArgument("conversationId") {
                    type = androidx.navigation.NavType.StringType
                },
                androidx.navigation.navArgument("peerId") {
                    type = androidx.navigation.NavType.StringType
                    defaultValue = ""
                },
                androidx.navigation.navArgument("peerName") {
                    type = androidx.navigation.NavType.StringType
                    defaultValue = ""
                },
            ),
        ) { backStackEntry ->
            val conversationId = backStackEntry.arguments?.getString("conversationId") ?: ""
            val peerIdArg = backStackEntry.arguments?.getString("peerId") ?: ""
            val peerNameArg = backStackEntry.arguments?.getString("peerName") ?: ""
            val chatCallViewModel: HomeViewModel = hiltViewModel()
            com.holocall.messages.presentation.ChatScreen(
                conversationId = conversationId,
                peerId = peerIdArg,
                peerName = peerNameArg,
                onBack = { navController.popBackStack() },
                onStartCall = { targetPeerId, callMode ->
                    // Real call creation (row + FCM push) then the call screen.
                    chatCallViewModel.startCall(targetPeerId, callMode) { call ->
                        navController.context.startActivity(
                            CallActivity.createIntent(
                                context = navController.context,
                                callId = call.callId,
                                contactId = targetPeerId,
                                contactName = peerNameArg,
                                callType = callMode,
                                isCaller = true,
                            ),
                        )
                    }
                },
                onOpenPeerProfile = { targetPeerId ->
                    navController.navigate(MainRoutes.PublicProfile.create(targetPeerId))
                },
                viewModel = hiltViewModel(),
            )
        }

        composable(
            route = MainRoutes.PublicProfile.route,
            arguments = listOf(navArgument("userId") { type = NavType.StringType }),
        ) { backStackEntry ->
            val userId = backStackEntry.arguments?.getString("userId").orEmpty()
            val profileActionsViewModel: HomeViewModel = hiltViewModel()
            PublicProfileScreen(
                userId = userId,
                onBack = { navController.popBackStack() },
                onMessage = { targetId, name ->
                    profileActionsViewModel.startConversationWith(targetId) { conversationId ->
                        navController.navigate(MainRoutes.Chat.create(conversationId, targetId, name))
                    }
                },
                onStartCall = { targetId, name, callMode ->
                    profileActionsViewModel.startCall(targetId, callMode) { call ->
                        navController.context.startActivity(
                            CallActivity.createIntent(
                                context = navController.context,
                                callId = call.callId,
                                contactId = targetId,
                                contactName = name,
                                callType = callMode,
                                isCaller = true,
                            ),
                        )
                    }
                },
                viewModel = hiltViewModel(),
            )
        }

        composable(MainRoutes.Profile.route) {
            ProfileScreen(
                selectedTab = com.holocall.design.components.NavTabs.PROFILE,
                onNavigateTab = { navigateToTab(navController, it) },
                viewModel = hiltViewModel(),
                onNavigateToContacts = {
                    navController.navigate(MainRoutes.Contacts.route)
                },
                onNavigateToSettings = {
                    navController.navigate(MainRoutes.Settings.route)
                },
                onOpenAvatar = {
                    navController.navigate(MainRoutes.AvatarPreview.route)
                },
                onLogout = {
                    // REAL logout: wipe tokens + cached profile, then Welcome.
                    sessionScope.launch {
                        sessionViewModel.logout()
                        navController.navigate(AuthRoutes.Welcome.route) {
                            popUpTo(0) { inclusive = true }
                        }
                    }
                },
            )
        }

        composable(MainRoutes.Settings.route) {
            // Account switcher (multi-account, Messenger-style) lives here: the
            // sheet lists the accounts kept on this device and swaps the live
            // session through POST /auth/refresh.
            var showAccounts by remember { mutableStateOf(false) }
            val switcherViewModel: com.holocall.settings.presentation.AccountSwitcherViewModel = hiltViewModel()
            val switcherState by switcherViewModel.state.collectAsState()
            val activity = androidx.compose.ui.platform.LocalContext.current as? android.app.Activity
            if (showAccounts) {
                com.holocall.settings.presentation.AccountSwitcherSheet(
                    viewModel = switcherViewModel,
                    onDismiss = { showAccounts = false },
                    onAddAccount = {
                        showAccounts = false
                        navController.navigate(AuthRoutes.Login.route) {
                            launchSingleTop = true
                        }
                    },
                    onSwitched = {
                        showAccounts = false
                        // Recreate the activity so every screen re-reads the new
                        // session instead of half the app using the old tokens.
                        activity?.recreate()
                    },
                )
            }
            SettingsScreen(
                viewModel = hiltViewModel(),
                accountLabel = switcherState.accounts
                    .firstOrNull { it.userId == switcherState.activeUserId }
                    ?.label,
                accountHandle = switcherState.accounts
                    .firstOrNull { it.userId == switcherState.activeUserId }
                    ?.handle,
                onSwitchAccount = { showAccounts = true },
                onOpenPrivacyPolicy = { navController.navigate(MainRoutes.PrivacyPolicy.route) },
                onOpenTerms = { navController.navigate(MainRoutes.Terms.route) },
                onOpenHelp = { navController.navigate(MainRoutes.Help.route) },
                onOpenAbout = { navController.navigate(MainRoutes.About.route) },
                onBack = {
                    navController.popBackStack()
                },
                onLogout = {
                    sessionScope.launch {
                        sessionViewModel.logout()
                        navController.navigate(AuthRoutes.Welcome.route) {
                            popUpTo(0) { inclusive = true }
                        }
                    }
                },
                onDeleteAccount = {
                    // The Settings screen reaches this callback only after the DELETE succeeds.
                    sessionScope.launch {
                        sessionViewModel.logout()
                        navController.navigate(AuthRoutes.Welcome.route) {
                            popUpTo(0) { inclusive = true }
                        }
                    }
                },
                onOpenDevices = { navController.navigate(MainRoutes.Devices.route) },
                onOpenBlocked = { navController.navigate(MainRoutes.Blocked.route) },
            )
        }

        // Stage G: devices & sessions management
        composable(MainRoutes.Devices.route) {
            com.holocall.settings.presentation.DevicesScreen(
                onBack = { navController.popBackStack() },
            )
        }

        // Stage G: blocked users management
        composable(MainRoutes.Blocked.route) {
            com.holocall.settings.presentation.BlockedScreen(
                onBack = { navController.popBackStack() },
            )
        }

        // Legal / informational pages — real content, no dead buttons.
        composable(MainRoutes.PrivacyPolicy.route) {
            com.holocall.settings.presentation.PrivacyPolicyScreen(onBack = { navController.popBackStack() })
        }
        composable(MainRoutes.Terms.route) {
            com.holocall.settings.presentation.TermsOfServiceScreen(onBack = { navController.popBackStack() })
        }
        composable(MainRoutes.Help.route) {
            com.holocall.settings.presentation.HelpScreen(onBack = { navController.popBackStack() })
        }
        composable(MainRoutes.About.route) {
            com.holocall.settings.presentation.AboutScreen(onBack = { navController.popBackStack() })
        }

        // Add Friend: search ALL users + send requests
        composable(MainRoutes.AddFriend.route) {
            com.holocall.contacts.presentation.AddFriendScreen(
                onBack = { navController.popBackStack() },
                viewModel = hiltViewModel(),
            )
        }

        // Friend Requests: accept / reject incoming requests
        composable(MainRoutes.FriendRequests.route) {
            com.holocall.contacts.presentation.FriendRequestsScreen(
                onBack = { navController.popBackStack() },
                viewModel = hiltViewModel(),
            )
        }

        // HOLO MOMENTS: 24h stories (me + accepted friends), all real data
        composable(MainRoutes.Moments.route) {
            val momentsReplyViewModel: HomeViewModel = hiltViewModel()
            com.holocall.home.presentation.MomentsScreen(
                onBack = { navController.popBackStack() },
                onReplyToUser = { userId, username ->
                    // Reply = open (or create) the DIRECT conversation with them.
                    momentsReplyViewModel.startConversationWith(userId) { conversationId ->
                        navController.navigate(
                            MainRoutes.Chat.create(conversationId, userId, username),
                        )
                    }
                },
                viewModel = hiltViewModel(),
            )
        }

        // Forgot / reset password (code by email or app push)
        composable(AuthRoutes.ForgotPassword.route) {
            com.holocall.auth.presentation.forgot.ForgotPasswordScreen(
                onBack = { navController.popBackStack() },
                onDone = {
                    navController.popBackStack(AuthRoutes.Login.route, inclusive = false)
                },
            )
        }

        // Avatar creation flow (photos -> consent -> reconstruction)
        composable(MainRoutes.AvatarCreation.route) {
            AvatarCreationScreen(
                viewModel = hiltViewModel(),
                onBack = {
                    navController.popBackStack()
                },
                onCompleted = {
                    navController.navigate(MainRoutes.AvatarCustomization.route) {
                        popUpTo(MainRoutes.AvatarCreation.route) { inclusive = true }
                    }
                },
            )
        }

        // Clothing / appearance / pose / background selection
        composable(MainRoutes.AvatarCustomization.route) {
            AvatarCustomizationScreen(
                onBack = {
                    navController.popBackStack()
                },
            )
        }

        composable(MainRoutes.AvatarPreview.route) {
            AvatarPreviewScreen(
                onBack = { navController.popBackStack() },
                onCreateAvatar = { navController.navigate(MainRoutes.AvatarCreation.route) },
                onCustomizeAvatar = { navController.navigate(MainRoutes.AvatarCustomization.route) },
                onPreviewInAr = {
                    navController.context.startActivity(
                        android.content.Intent(navController.context, com.holocall.app.presentation.call.HologramPreviewActivity::class.java),
                    )
                },
            )
        }
    }
    androidx.compose.material3.SnackbarHost(
        hostState = callSnackbarHost,
        modifier = androidx.compose.ui.Modifier
            .align(androidx.compose.ui.Alignment.BottomCenter)
            .padding(bottom = 88.dp),
    )
    }
}
