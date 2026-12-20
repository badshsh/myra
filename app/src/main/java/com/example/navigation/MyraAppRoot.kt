/*
 * Copyright © 2026 TOLBD. All Rights Reserved.
 * Owned & Developed by Sabbir Khan (Founder & Sole Owner)
 * Contact: hr019553@gmail.com
 *
 * Proprietary software. See the LICENSE file in the repository root for terms.
 * Third-party libraries, AI models, and external SDKs remain subject to their respective licenses.
 */

package com.example.navigation

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.AccountCircle
import androidx.compose.material.icons.outlined.ChatBubbleOutline
import androidx.compose.material.icons.outlined.GraphicEq
import androidx.compose.material.icons.outlined.History
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material.icons.rounded.AccountCircle
import androidx.compose.material.icons.rounded.ChatBubble
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.Menu
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.NavigationRailItemDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.credentials.CredentialManager
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavDestination.Companion.hasRoute
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import androidx.navigation.toRoute
import com.example.authentication.AuthFlowHost
import com.example.chat.ChatScreen
import com.example.chat.ChatViewModel
import com.example.agent.MuseAgentScreen
import com.example.agent.MuseAgentViewModel
import com.example.codingagent.CodingAgentScreen
import com.example.codingagent.CodingAgentViewModel
import com.example.core.ChatHapticCue
import com.example.core.UiState
import com.example.core.performChatHaptic
import com.example.domain.model.AppSettings
import com.example.firebase.authStateFlow
import com.example.firebase.signOut
import com.example.history.HistoryScreen
import com.example.history.HistoryViewModel
import com.example.imagegen.ImageStudioScreen
import com.example.imagegen.ImageStudioViewModel
import com.example.legal.AboutTolbdScreen
import com.example.legal.LegalPageHost
import com.example.legal.LegalSection
import com.example.legal.LegalViewModel
import com.example.onboarding.OnboardingFlowScreen
import com.example.presentation.components.MyraBackdrop
import com.example.presentation.components.MyraFloatingButton
import com.example.presentation.components.MyraFloatingCircleButton
import com.example.presentation.components.MyraFloatingOutlinedButton
import com.example.presentation.components.MyraGlassCard
import com.example.presentation.components.MyraLogoBadge
import com.example.presentation.splash.SplashScreen
import com.example.settings.EditProfileScreen
import com.example.settings.ProfileScreen
import com.example.settings.ProfileViewModel
import com.example.settings.SettingsDetailHost
import com.example.settings.SettingsHubScreen
import com.example.settings.SettingsSection
import com.example.settings.SettingsViewModel
import com.example.ui.theme.myraColors
import com.example.voice.VoiceScreen
import com.example.voice.VoiceViewModel
import com.google.firebase.Firebase
import com.google.firebase.auth.FirebaseUser
import com.google.firebase.auth.auth
import kotlinx.coroutines.launch

private enum class MyraNavTab(
    val label: String,
    val icon: ImageVector,
    val inactiveIcon: ImageVector,
    val route: Any,
    val testTag: String
) {
    VOICE("Voice", Icons.Rounded.GraphicEq, Icons.Outlined.GraphicEq, VoiceRoute, "nav_tab_voice"),
    CHAT("Chat", Icons.Rounded.ChatBubble, Icons.Outlined.ChatBubbleOutline, ChatRoute, "nav_tab_chat"),
    HISTORY("History", Icons.Rounded.History, Icons.Outlined.History, HistoryRoute, "nav_tab_history"),
    SETTINGS("Settings", Icons.Rounded.Settings, Icons.Outlined.Settings, SettingsHubRoute, "nav_tab_settings"),
    PROFILE("Profile", Icons.Rounded.AccountCircle, Icons.Outlined.AccountCircle, ProfileRoute, "nav_tab_profile")
}

private class RootTransitionState(
    val ready: Boolean,
    val user: FirebaseUser?,
    val isGuestMode: Boolean
) {
    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is RootTransitionState) return false
        return ready == other.ready &&
            user?.uid == other.user?.uid &&
            isGuestMode == other.isGuestMode
    }

    override fun hashCode(): Int {
        var result = ready.hashCode()
        result = 31 * result + (user?.uid?.hashCode() ?: 0)
        result = 31 * result + isGuestMode.hashCode()
        return result
    }
}

@Composable
fun MyraAppRoot(
    launchRequest: MyraLaunchRequest? = null,
    onConsumeLaunchRequest: () -> Unit = {},
    sessionViewModel: MyraSessionViewModel = hiltViewModel()
) {
    var splashCompleted by remember { mutableStateOf(false) }
    val currentUser by Firebase.auth.authStateFlow()
        .collectAsStateWithLifecycle(initialValue = Firebase.auth.currentUser)
    val sessionSettings by sessionViewModel.settings.collectAsStateWithLifecycle()

    LaunchedEffect(currentUser?.uid) {
        if (currentUser == null) {
            sessionViewModel.clearSession()
        }
    }

    AnimatedContent(
        targetState = RootTransitionState(splashCompleted, currentUser, sessionSettings.isGuestMode),
        label = "myraRootTransition"
    ) { transition ->
        val activeUser = transition.user
        if (!transition.ready) {
            SplashScreen(onFinished = { splashCompleted = true })
        } else if (activeUser != null) {
            key(activeUser.uid) {
                AuthenticatedWorkspace(
                    user = activeUser,
                    launchRequest = launchRequest,
                    onConsumeLaunchRequest = onConsumeLaunchRequest,
                    sessionViewModel = sessionViewModel
                )
            }
        } else if (transition.isGuestMode) {
            key(AppSettings.GUEST_UID) {
                GuestWorkspace(
                    settings = sessionSettings,
                    launchRequest = launchRequest,
                    onConsumeLaunchRequest = onConsumeLaunchRequest
                )
            }
        } else {
            AuthFlowHost(
                onAuthSuccess = { sessionViewModel.exitGuestMode() },
                onGuestSignIn = { sessionViewModel.enterGuestMode() }
            )
        }
    }
}

@Composable
private fun GuestWorkspace(
    settings: AppSettings,
    launchRequest: MyraLaunchRequest?,
    onConsumeLaunchRequest: () -> Unit
) {
    if (!settings.onboardingLocalCompleted) {
        OnboardingFlowScreen(
            userId = AppSettings.GUEST_UID,
            userProfile = null,
            onSetupCompleted = {}
        )
    } else {
        MainMyraShell(
            userId = AppSettings.GUEST_UID,
            profileName = settings.guestDisplayName,
            launchRequest = launchRequest,
            onConsumeLaunchRequest = onConsumeLaunchRequest
        )
    }
}

@Composable
private fun AuthenticatedWorkspace(
    user: FirebaseUser,
    launchRequest: MyraLaunchRequest?,
    onConsumeLaunchRequest: () -> Unit,
    sessionViewModel: MyraSessionViewModel = hiltViewModel()
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val credentialManager = remember(context) { CredentialManager.create(context) }

    val profileState by sessionViewModel.profileState.collectAsStateWithLifecycle()
    val bootstrapError by sessionViewModel.bootstrapError.collectAsStateWithLifecycle()

    LaunchedEffect(user.uid) {
        sessionViewModel.bindAuthenticatedUser(user)
    }

    if (!bootstrapError.isNullOrBlank()) {
        WorkspaceErrorView(
            message = bootstrapError.orEmpty(),
            onRetry = { sessionViewModel.retryBootstrap(user) },
            onSignOut = {
                sessionViewModel.clearSession()
                signOut(credentialManager, scope)
            }
        )
        return
    }

    when (val state = profileState) {
        is UiState.Loading -> {
            WorkspaceSyncLoadingView()
        }
        is UiState.Error -> {
            WorkspaceErrorView(
                message = state.message,
                onRetry = { sessionViewModel.retryBootstrap(user) },
                onSignOut = {
                    sessionViewModel.clearSession()
                    signOut(credentialManager, scope)
                }
            )
        }
        is UiState.Success -> {
            val profile = state.data
            if (profile == null) {
                WorkspaceSyncLoadingView()
            } else if (!profile.setupCompleted) {
                OnboardingFlowScreen(
                    userId = user.uid,
                    userProfile = profile,
                    onSetupCompleted = {}
                )
            } else {
                MainMyraShell(
                    userId = user.uid,
                    profileName = profile.effectiveFullName.ifBlank { user.displayName },
                    profilePhotoUrl = profile.photoUrl ?: user.photoUrl?.toString(),
                    launchRequest = launchRequest,
                    onConsumeLaunchRequest = onConsumeLaunchRequest
                )
            }
        }
    }
}

@Composable
private fun WorkspaceSyncLoadingView() {
    val myra = MaterialTheme.myraColors
    MyraBackdrop {
        Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                MyraLogoBadge(size = 72.dp, pulse = true)
                Spacer(modifier = Modifier.height(16.dp))
                CircularProgressIndicator(color = myra.accentPrimary)
                Spacer(modifier = Modifier.height(10.dp))
                Text(
                    text = "Syncing MYRA workspace...",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
    }
}

@Composable
private fun WorkspaceErrorView(
    message: String,
    onRetry: () -> Unit,
    onSignOut: () -> Unit
) {
    MyraBackdrop {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(24.dp),
            contentAlignment = Alignment.Center
        ) {
            MyraGlassCard(
                modifier = Modifier
                    .fillMaxWidth()
                    .widthIn(max = 460.dp),
                highlighted = true
            ) {
                Text("Workspace Sync Issue", style = MaterialTheme.typography.headlineMedium)
                Spacer(modifier = Modifier.height(8.dp))
                Text(
                    text = message,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = TextAlign.Start
                )
                Spacer(modifier = Modifier.height(16.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    MyraFloatingButton(
                        text = "Retry",
                        onClick = onRetry,
                        modifier = Modifier.weight(1f)
                    )
                    MyraFloatingOutlinedButton(
                        text = "Sign Out",
                        onClick = onSignOut,
                        modifier = Modifier.weight(1f)
                    )
                }
            }
        }
    }
}

@Composable
private fun MainMyraShell(
    userId: String,
    profileName: String?,
    profilePhotoUrl: String? = null,
    launchRequest: MyraLaunchRequest? = null,
    onConsumeLaunchRequest: () -> Unit = {},
    chatViewModel: ChatViewModel = hiltViewModel(),
    voiceViewModel: VoiceViewModel = hiltViewModel(),
    historyViewModel: HistoryViewModel = hiltViewModel(),
    settingsViewModel: SettingsViewModel = hiltViewModel(),
    profileViewModel: ProfileViewModel = hiltViewModel(),
    legalViewModel: LegalViewModel = hiltViewModel(),
    imageStudioViewModel: ImageStudioViewModel = hiltViewModel(),
    codingAgentViewModel: CodingAgentViewModel = hiltViewModel(),
    museAgentViewModel: MuseAgentViewModel = hiltViewModel(),
    aiBrainViewModel: com.example.brain.AiBrainViewModel = hiltViewModel()
) {
    val liveProfile by profileViewModel.userProfile.collectAsStateWithLifecycle()
    val liveAuthUser by profileViewModel.currentUser.collectAsStateWithLifecycle()
    val currentSettings by settingsViewModel.settings.collectAsStateWithLifecycle()
    val conversationsState by historyViewModel.conversationsState.collectAsStateWithLifecycle()
    val chatUiState by chatViewModel.uiState.collectAsStateWithLifecycle()
    val isVoiceConnected by voiceViewModel.isConnected.collectAsStateWithLifecycle()
    val isOrbOverlayVisible by settingsViewModel.isOrbOverlayVisible.collectAsStateWithLifecycle()
    val brainRuntimeState by aiBrainViewModel.runtimeState.collectAsStateWithLifecycle()

    val isGuest = userId == AppSettings.GUEST_UID
    val effectiveUserName = if (isGuest) {
        currentSettings.guestDisplayName.ifBlank { "Guest" }
    } else {
        liveProfile?.effectiveFullName?.ifBlank { null }
            ?: profileName?.ifBlank { null }
            ?: liveAuthUser?.displayName?.ifBlank { null }
            ?: "Explorer"
    }
    val effectiveUserEmail = if (isGuest) {
        null
    } else {
        liveProfile?.email?.ifBlank { null } ?: liveAuthUser?.email
    }
    val effectivePhotoUrl = if (isGuest) {
        null
    } else {
        liveProfile?.photoUrl ?: profilePhotoUrl ?: liveAuthUser?.photoUrl?.toString()
    }

    LaunchedEffect(userId, effectiveUserName) {
        chatViewModel.bindUser(userId)
        voiceViewModel.bindUser(userId, effectiveUserName)
        historyViewModel.bindUser(userId)
        settingsViewModel.bindUser(userId)
        profileViewModel.bindUser(userId)
        imageStudioViewModel.bindUser(userId)
        codingAgentViewModel.bindUser(userId)
        aiBrainViewModel.bindUser(userId)
    }

    LaunchedEffect(
        liveProfile,
        effectiveUserName,
        effectiveUserEmail,
        currentSettings.preferredLanguage,
        isGuest,
        userId
    ) {
        val resolvedProfile = if (isGuest) {
            com.example.domain.model.UserProfile(
                userId = userId,
                uid = userId,
                displayName = effectiveUserName,
                fullName = effectiveUserName,
                preferredLanguage = currentSettings.preferredLanguage,
                language = currentSettings.preferredLanguage
            )
        } else {
            liveProfile ?: com.example.domain.model.UserProfile(
                userId = userId,
                uid = userId,
                displayName = effectiveUserName,
                fullName = effectiveUserName,
                email = effectiveUserEmail.orEmpty(),
                preferredLanguage = currentSettings.preferredLanguage,
                language = currentSettings.preferredLanguage
            )
        }
        voiceViewModel.updateUserProfile(resolvedProfile)
        chatViewModel.updateUserProfile(resolvedProfile)
        if (!isGuest) {
            settingsViewModel.syncFromRemoteProfile(liveProfile)
        }
    }

    val navController = rememberNavController()
    val backStackEntry by navController.currentBackStackEntryAsState()
    val destination = backStackEntry?.destination
    var isSidebarOpen by remember { mutableStateOf(false) }

    LaunchedEffect(userId) {
        isSidebarOpen = false
    }

    val isSettingsDetail = destination?.hasRoute<SettingsDetailRoute>() == true
    val isEditProfile = destination?.hasRoute<EditProfileRoute>() == true
    val isLegalRoute = destination?.hasRoute<AboutTolbdRoute>() == true ||
        destination?.hasRoute<LegalPageRoute>() == true
    val isStudioRoute = destination?.hasRoute<ImageStudioRoute>() == true ||
        destination?.hasRoute<CodingAgentRoute>() == true ||
        destination?.hasRoute<MuseAgentRoute>() == true
    val hideBottomChrome = isSettingsDetail || isEditProfile || isLegalRoute || isStudioRoute
    val selectedTab = when {
        destination?.hasRoute<ChatRoute>() == true -> MyraNavTab.CHAT
        destination?.hasRoute<HistoryRoute>() == true -> MyraNavTab.HISTORY
        destination?.hasRoute<ProfileRoute>() == true || isEditProfile -> MyraNavTab.PROFILE
        destination?.hasRoute<SettingsHubRoute>() == true || isSettingsDetail || isLegalRoute -> MyraNavTab.SETTINGS
        else -> MyraNavTab.VOICE
    }

    val context = LocalContext.current
    val view = LocalView.current
    val composeHaptic = LocalHapticFeedback.current

    fun navigateToTab(tab: MyraNavTab) {
        performChatHaptic(
            view = view,
            composeHaptic = composeHaptic,
            cue = ChatHapticCue.LIGHT_TAP,
            enabled = currentSettings.hapticFeedback
        )
        navController.navigate(tab.route) {
            popUpTo(navController.graph.findStartDestination().id) {
                saveState = true
            }
            launchSingleTop = true
            restoreState = true
        }
    }

    BackHandler(enabled = isSidebarOpen) {
        isSidebarOpen = false
    }

    LaunchedEffect(launchRequest?.requestId) {
        val req = launchRequest ?: return@LaunchedEffect
        isSidebarOpen = false
        val targetNav = when (req.targetTab) {
            MyraLaunchTab.VOICE -> MyraNavTab.VOICE
            MyraLaunchTab.CHAT -> MyraNavTab.CHAT
            MyraLaunchTab.HISTORY -> MyraNavTab.HISTORY
            MyraLaunchTab.SETTINGS -> MyraNavTab.SETTINGS
            MyraLaunchTab.PROFILE -> MyraNavTab.PROFILE
        }
        navController.navigate(targetNav.route) {
            popUpTo(navController.graph.findStartDestination().id) {
                saveState = true
            }
            launchSingleTop = true
            restoreState = true
        }
        if (!req.settingsSection.isNullOrBlank()) {
            navController.navigate(SettingsDetailRoute(req.settingsSection)) {
                launchSingleTop = true
            }
        }
        if (req.autoStartVoice &&
            req.targetTab == MyraLaunchTab.VOICE &&
            com.example.device.permissions.PermissionInspector.isMicGranted(context) &&
            !voiceViewModel.isConnected.value &&
            voiceViewModel.orbState.value != com.example.domain.model.OrbState.CONNECTING
        ) {
            voiceViewModel.startSession()
        }
        if (req.briefingHint && voiceViewModel.isConnected.value) {
            voiceViewModel.sendTextInLiveSession("Give me my daily briefing.")
        }
        onConsumeLaunchRequest()
    }

    val myra = MaterialTheme.myraColors
    val openSidebarAction: () -> Unit = {
        isSidebarOpen = true
    }

    MyraBackdrop {
        Box(modifier = Modifier.fillMaxSize()) {
            BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
                val useNavigationRail = maxWidth >= 600.dp

                if (useNavigationRail) {
                    Row(modifier = Modifier.fillMaxSize()) {
                        NavigationRail(
                            containerColor = MaterialTheme.colorScheme.surface,
                            modifier = Modifier
                                .fillMaxHeight()
                                .statusBarsPadding()
                                .navigationBarsPadding()
                        ) {
                            Spacer(modifier = Modifier.height(12.dp))
                            MyraFloatingCircleButton(
                                onClick = openSidebarAction,
                                icon = Icons.Rounded.Menu,
                                contentDescription = "Open MYRA sidebar",
                                size = 48.dp,
                                modifier = Modifier.testTag("rail_open_sidebar_button")
                            )
                            Spacer(modifier = Modifier.height(10.dp))
                            MyraNavTab.entries.forEach { tab ->
                            NavigationRailItem(
                                selected = selectedTab == tab,
                                onClick = { navigateToTab(tab) },
                                icon = { Icon(tab.icon, contentDescription = tab.label) },
                                label = { Text(tab.label) },
                                colors = NavigationRailItemDefaults.colors(
                                    selectedIconColor = myra.accentPrimary,
                                    selectedTextColor = myra.accentPrimary,
                                    unselectedIconColor = MaterialTheme.colorScheme.onSurfaceVariant,
                                    unselectedTextColor = MaterialTheme.colorScheme.onSurfaceVariant,
                                    indicatorColor = MaterialTheme.colorScheme.primaryContainer
                                ),
                                modifier = Modifier.testTag(tab.testTag)
                            )
                        }
                    }

                        MyraNavHostContent(
                            navController = navController,
                            userName = effectiveUserName,
                            photoUrl = effectivePhotoUrl,
                            chatViewModel = chatViewModel,
                            voiceViewModel = voiceViewModel,
                            historyViewModel = historyViewModel,
                            settingsViewModel = settingsViewModel,
                            profileViewModel = profileViewModel,
                            legalViewModel = legalViewModel,
                            imageStudioViewModel = imageStudioViewModel,
                            codingAgentViewModel = codingAgentViewModel,
                            museAgentViewModel = museAgentViewModel,
                            onNavigateTab = ::navigateToTab,
                            onOpenSidebar = openSidebarAction,
                            modifier = Modifier
                                .weight(1f)
                                .fillMaxHeight()
                                .statusBarsPadding()
                                .navigationBarsPadding()
                                .padding(top = 8.dp)
                                .imePadding()
                        )
                    }
                } else {
                    Scaffold(
                        containerColor = Color.Transparent,
                        contentWindowInsets = WindowInsets.safeDrawing.only(
                            WindowInsetsSides.Top + WindowInsetsSides.Horizontal
                        ),
                        bottomBar = {
                            if (!hideBottomChrome) {
                                val hopItems = remember {
                                    MyraNavTab.entries.map { tab ->
                                        LiquidGlassNavItem(
                                            id = tab.name,
                                            label = tab.label,
                                            activeIcon = tab.icon,
                                            inactiveIcon = tab.inactiveIcon,
                                            testTag = tab.testTag
                                        )
                                    }
                                }
                                LiquidGlassHopNavigationBar(
                                    items = hopItems,
                                    selectedIndex = MyraNavTab.entries.indexOf(selectedTab).coerceAtLeast(0),
                                    onSelectIndex = { idx ->
                                        navigateToTab(MyraNavTab.entries[idx])
                                    }
                                )
                            }
                        }
                    ) { innerPadding ->
                        MyraNavHostContent(
                            navController = navController,
                            userName = effectiveUserName,
                            photoUrl = effectivePhotoUrl,
                            chatViewModel = chatViewModel,
                            voiceViewModel = voiceViewModel,
                            historyViewModel = historyViewModel,
                            settingsViewModel = settingsViewModel,
                            profileViewModel = profileViewModel,
                            legalViewModel = legalViewModel,
                            imageStudioViewModel = imageStudioViewModel,
                            codingAgentViewModel = codingAgentViewModel,
                            museAgentViewModel = museAgentViewModel,
                            onNavigateTab = ::navigateToTab,
                            onOpenSidebar = openSidebarAction,
                            modifier = Modifier
                                .fillMaxSize()
                                .padding(innerPadding)
                                .then(
                                    if (hideBottomChrome) Modifier.navigationBarsPadding() else Modifier
                                )
                                .imePadding()
                        )
                    }
                }
            }

            AnimatedVisibility(
                visible = isSidebarOpen,
                enter = fadeIn(tween(180)),
                exit = fadeOut(tween(160))
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(Color.Black.copy(alpha = if (myra.isDark) 0.52f else 0.34f))
                        .clickable(
                            interactionSource = remember { MutableInteractionSource() },
                            indication = null,
                            onClick = { isSidebarOpen = false }
                        )
                )
            }

            AnimatedVisibility(
                visible = isSidebarOpen,
                enter = slideInHorizontally(animationSpec = tween(220)) { -it } + fadeIn(tween(180)),
                exit = slideOutHorizontally(animationSpec = tween(180)) { -it } + fadeOut(tween(150)),
                modifier = Modifier.align(Alignment.CenterStart)
            ) {
                var accumulatedDragX by remember { mutableStateOf(0f) }
                MyraNavigationSidebar(
                    userName = effectiveUserName,
                    userEmail = effectiveUserEmail,
                    photoUrl = effectivePhotoUrl,
                    isGuest = isGuest,
                    settings = currentSettings,
                    conversationsState = conversationsState,
                    activeConversationId = chatUiState.activeConversationId,
                    isVoiceConnected = isVoiceConnected,
                    isOrbOverlayVisible = isOrbOverlayVisible,
                    onClose = { isSidebarOpen = false },
                    onNewChat = {
                        chatViewModel.startNewConversation()
                        navigateToTab(MyraNavTab.CHAT)
                    },
                    onSelectConversation = { conv ->
                        chatViewModel.openConversation(conv)
                        navigateToTab(MyraNavTab.CHAT)
                    },
                    onOpenFullHistory = { navigateToTab(MyraNavTab.HISTORY) },
                    onOpenVoiceLive = { navigateToTab(MyraNavTab.VOICE) },
                    onOpenProfile = { navigateToTab(MyraNavTab.PROFILE) },
                    onOpenAllSettings = { navigateToTab(MyraNavTab.SETTINGS) },
                    onOpenSettingsSection = { section ->
                        settingsViewModel.clearNotices()
                        profileViewModel.clearNotices()
                        navController.navigate(SettingsDetailRoute(section.name))
                    },
                    onOpenAboutTolbd = {
                        navController.navigate(AboutTolbdRoute)
                    },
                    onToggleTheme = { nextTheme ->
                        settingsViewModel.setThemeMode(nextTheme)
                    },
                    onOpenImageStudio = {
                        navController.navigate(ImageStudioRoute) { launchSingleTop = true }
                    },
                    onOpenCodingAgent = {
                        navController.navigate(CodingAgentRoute) { launchSingleTop = true }
                    },
                    onOpenMuseAgent = {
                        navController.navigate(MuseAgentRoute) { launchSingleTop = true }
                    },
                    modifier = Modifier.pointerInput(Unit) {
                        detectHorizontalDragGestures(
                            onDragStart = { accumulatedDragX = 0f },
                            onDragEnd = {
                                if (accumulatedDragX <= -72f) {
                                    isSidebarOpen = false
                                }
                                accumulatedDragX = 0f
                            },
                            onDragCancel = { accumulatedDragX = 0f },
                            onHorizontalDrag = { _, dragAmount ->
                                if (dragAmount < 0f) {
                                    accumulatedDragX += dragAmount
                                }
                            }
                        )
                    }
                )
            }

            brainRuntimeState.pendingConfirmation?.let { confirmation ->
                com.example.brain.BrainSensitiveConfirmationDialog(
                    confirmation = confirmation,
                    hasSecurityPin = aiBrainViewModel.hasSecurityPin(),
                    onVerifyPin = aiBrainViewModel::verifySecurityPin,
                    onApprove = {
                        aiBrainViewModel.resolvePendingConfirmation(confirmation.id, approved = true)
                    },
                    onDecline = {
                        aiBrainViewModel.resolvePendingConfirmation(confirmation.id, approved = false)
                    }
                )
            }
        }
    }
}

@Composable
private fun MyraNavHostContent(
    navController: androidx.navigation.NavHostController,
    userName: String,
    photoUrl: String?,
    chatViewModel: ChatViewModel,
    voiceViewModel: VoiceViewModel,
    historyViewModel: HistoryViewModel,
    settingsViewModel: SettingsViewModel,
    profileViewModel: ProfileViewModel,
    legalViewModel: LegalViewModel,
    imageStudioViewModel: ImageStudioViewModel,
    codingAgentViewModel: CodingAgentViewModel,
    museAgentViewModel: MuseAgentViewModel,
    onNavigateTab: (MyraNavTab) -> Unit,
    onOpenSidebar: () -> Unit,
    modifier: Modifier = Modifier
) {
    NavHost(
        navController = navController,
        startDestination = VoiceRoute,
        modifier = modifier
    ) {
        composable<VoiceRoute> {
            VoiceScreen(
                viewModel = voiceViewModel,
                onOpenVoiceSettings = {
                    navController.navigate(SettingsDetailRoute(SettingsSection.VOICE_SETTINGS.name))
                },
                photoUrl = photoUrl,
                onOpenProfile = { onNavigateTab(MyraNavTab.PROFILE) },
                onOpenSidebar = onOpenSidebar,
                onOpenChat = { onNavigateTab(MyraNavTab.CHAT) }
            )
        }
        composable<ChatRoute> {
            ChatScreen(
                viewModel = chatViewModel,
                onOpenVoice = { onNavigateTab(MyraNavTab.VOICE) },
                onOpenSettings = { onNavigateTab(MyraNavTab.SETTINGS) },
                onOpenHistory = { onNavigateTab(MyraNavTab.HISTORY) },
                onOpenProfile = { onNavigateTab(MyraNavTab.PROFILE) },
                onOpenSidebar = onOpenSidebar,
                onOpenImageStudio = { navController.navigate(ImageStudioRoute) { launchSingleTop = true } },
                onOpenCodingAgent = { navController.navigate(CodingAgentRoute) { launchSingleTop = true } },
                onOpenMuseAgent = { navController.navigate(MuseAgentRoute) { launchSingleTop = true } },
                userName = userName,
                photoUrl = photoUrl
            )
        }
        composable<HistoryRoute> {
            HistoryScreen(
                viewModel = historyViewModel,
                onSelectConversation = { conv ->
                    chatViewModel.openConversation(conv)
                    onNavigateTab(MyraNavTab.CHAT)
                },
                onNewConversation = {
                    chatViewModel.startNewConversation()
                    onNavigateTab(MyraNavTab.CHAT)
                },
                onOpenVoice = { onNavigateTab(MyraNavTab.VOICE) },
                onOpenModels = {
                    settingsViewModel.clearNotices()
                    navController.navigate(SettingsDetailRoute(SettingsSection.AI_MODELS.name))
                },
                onOpenSettings = { onNavigateTab(MyraNavTab.SETTINGS) },
                onOpenWakeWord = {
                    settingsViewModel.clearNotices()
                    navController.navigate(SettingsDetailRoute(SettingsSection.WAKE_WORD.name))
                },
                onOpenProfile = { onNavigateTab(MyraNavTab.PROFILE) },
                onOpenSidebar = onOpenSidebar,
                userName = userName,
                photoUrl = photoUrl
            )
        }
        composable<SettingsHubRoute> {
            SettingsHubScreen(
                viewModel = settingsViewModel,
                onOpenSection = { section ->
                    settingsViewModel.clearNotices()
                    profileViewModel.clearNotices()
                    navController.navigate(SettingsDetailRoute(section.name))
                },
                onOpenSidebar = onOpenSidebar
            )
        }
        composable<ProfileRoute> {
            ProfileScreen(
                settingsViewModel = settingsViewModel,
                profileViewModel = profileViewModel,
                onEditProfile = {
                    profileViewModel.clearNotices()
                    navController.navigate(EditProfileRoute)
                },
                onOpenSettings = { onNavigateTab(MyraNavTab.SETTINGS) },
                onOpenVoiceSettings = {
                    settingsViewModel.clearNotices()
                    navController.navigate(SettingsDetailRoute(SettingsSection.VOICE_SETTINGS.name))
                },
                onOpenPermissions = {
                    settingsViewModel.clearNotices()
                    navController.navigate(SettingsDetailRoute(SettingsSection.PERMISSIONS.name))
                },
                onOpenCallForYou = {
                    settingsViewModel.clearNotices()
                    navController.navigate(SettingsDetailRoute(SettingsSection.CALL_FOR_YOU.name))
                },
                onOpenAiModels = {
                    settingsViewModel.clearNotices()
                    navController.navigate(SettingsDetailRoute(SettingsSection.AI_MODELS.name))
                },
                onOpenAboutLegal = {
                    navController.navigate(AboutTolbdRoute)
                },
                onOpenSidebar = onOpenSidebar,
                onSignedOut = {
                    chatViewModel.startNewConversation()
                }
            )
        }
        composable<EditProfileRoute> {
            EditProfileScreen(
                profileViewModel = profileViewModel,
                onBack = { navController.popBackStack() }
            )
        }
        composable<SettingsDetailRoute> { entry ->
            val args = entry.toRoute<SettingsDetailRoute>()
            val section = SettingsSection.entries.firstOrNull { it.name == args.sectionName }
                ?: SettingsSection.ABOUT
            BackHandler {
                navController.popBackStack()
            }
            SettingsDetailHost(
                section = section,
                viewModel = settingsViewModel,
                profileViewModel = profileViewModel,
                legalViewModel = legalViewModel,
                onBack = { navController.popBackStack() },
                onOpenSection = { nextSection ->
                    settingsViewModel.clearNotices()
                    navController.navigate(SettingsDetailRoute(nextSection.name))
                },
                onOpenLegalSection = { legalSection ->
                    navController.navigate(LegalPageRoute(legalSection.name))
                },
                onSignedOut = {
                    chatViewModel.startNewConversation()
                }
            )
        }
        composable<AboutTolbdRoute> {
            AboutTolbdScreen(
                viewModel = legalViewModel,
                onBack = { navController.popBackStack() },
                onOpenLegalPage = { legalSection ->
                    if (legalSection != LegalSection.ABOUT_TOLBD) {
                        navController.navigate(LegalPageRoute(legalSection.name))
                    }
                }
            )
        }
        composable<LegalPageRoute> { entry ->
            val args = entry.toRoute<LegalPageRoute>()
            val section = LegalSection.entries.firstOrNull { it.name == args.sectionName }
                ?: LegalSection.ABOUT_TOLBD
            LegalPageHost(
                section = section,
                viewModel = legalViewModel,
                onBack = { navController.popBackStack() },
                onOpenSection = { nextSection ->
                    if (nextSection != section) {
                        navController.navigate(LegalPageRoute(nextSection.name))
                    }
                }
            )
        }
        composable<ImageStudioRoute> {
            BackHandler {
                navController.popBackStack()
            }
            ImageStudioScreen(
                viewModel = imageStudioViewModel,
                onBack = { navController.popBackStack() },
                onSendToChatComplete = { onNavigateTab(MyraNavTab.CHAT) }
            )
        }
        composable<CodingAgentRoute> {
            BackHandler {
                navController.popBackStack()
            }
            CodingAgentScreen(
                viewModel = codingAgentViewModel,
                onBack = { navController.popBackStack() },
                onSendToChatComplete = { onNavigateTab(MyraNavTab.CHAT) }
            )
        }
        composable<MuseAgentRoute> {
            BackHandler {
                navController.popBackStack()
            }
            MuseAgentScreen(
                viewModel = museAgentViewModel,
                onBack = { navController.popBackStack() },
                onSendReportToChat = { reportMarkdown ->
                    val cleanText = com.example.places.LocalPlacesRepository
                        .toReadablePlainText(reportMarkdown)
                        .take(1500)
                    chatViewModel.onInputChanged("Follow up on this agent report:\n\n$cleanText")
                    onNavigateTab(MyraNavTab.CHAT)
                }
            )
        }
    }
}
