package cp.player.app

import cp.player.app.auth.AccountStore
import cp.player.app.notify.MessageNotifyPrefs
import cp.player.app.notify.MessageWatchService
import cp.player.app.platform.postMessageNotification
import cp.player.app.presentation.SocialAvailability
import cp.player.app.presentation.SocialFeature
import cp.player.app.repository.LoginSessionCheck
import cp.player.app.repository.SocialRepository
import cp.player.app.repository.toLoginSessionCheck
import cp.player.core.BackendResult
import cp.player.core.MusicBackend
import cp.player.core.provider.BackendProvider
import cp.player.core.util.PlatformDispatchers
import cp.player.core.util.SettingsStorage
import cp.player.core.util.runCatchingExceptCancellation
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.concurrent.Volatile

/**
 * 当前登录账号资料、未读私信角标、私信通知轮询与登出清理控制器（从 [AppModel] 拆出）。
 */
internal class AppAccountController(
    private val settingsProvider: () -> SettingsStorage,
    private val backendProvider: () -> MusicBackend,
    private val scope: CoroutineScope,
    private val activeProvider: () -> BackendProvider?,
    private val activeProviderId: () -> String,
    private val sourceGeneration: () -> StateFlow<Int>,
    private val bumpAccountGeneration: () -> Unit,
    private val hideMessagesEntry: () -> Boolean,
    private val socialAvailability: (SocialFeature) -> SocialAvailability,
    private val socialRepositoryProvider: () -> SocialRepository,
    private val onClearAccountLocalData: () -> Unit,
) {
    private val backend: MusicBackend get() = backendProvider()

    @Volatile
    private var profileResolvedOnce = false

    private val _userProfile = MutableStateFlow<AppModel.UserProfile?>(null)
    val userProfileFlow: StateFlow<AppModel.UserProfile?> = _userProfile.asStateFlow()

    private var profileRefreshJob: Job? = null
    private var unreadRefreshJob: Job? = null

    private val _unreadMessages = MutableStateFlow(0)
    val unreadMessagesFlow: StateFlow<Int> = _unreadMessages.asStateFlow()

    val messageNotifyPrefs: MessageNotifyPrefs by lazy { MessageNotifyPrefs(settingsProvider()) }

    private val messageWatch: MessageWatchService by lazy {
        MessageWatchService(
            prefs = messageNotifyPrefs,
            providerId = activeProviderId,
            isReady = { _userProfile.value != null },
            fetchContacts = {
                when (val result = socialRepositoryProvider().getContacts()) {
                    is BackendResult.Success -> result.data
                    else -> emptyList()
                }
            },
            post = { postMessageNotification(it) },
        )
    }

    private val _pendingMessageOpen = MutableStateFlow<AppModel.MessageOpenRequest?>(null)
    val pendingMessageOpenFlow: StateFlow<AppModel.MessageOpenRequest?> = _pendingMessageOpen.asStateFlow()

    fun getCachedUserProfile(): AppModel.UserProfile? {
        val pId = activeProvider()?.id ?: activeProviderId()
        val activeUid = AccountStore.activeUid(pId) ?: return null
        val saved = AccountStore.list(pId).firstOrNull { it.uid == activeUid } ?: return null
        return AppModel.UserProfile(
            uid = saved.uid.toLongOrNull() ?: 0L,
            resourceId = saved.uid,
            nickname = saved.nickname,
            avatarUrl = saved.avatarUrl,
            accountType = saved.accountType,
            expiresAtEpochMs = saved.expiresAtEpochMs,
        )
    }

    private fun resetJobsAndMessageState(profile: AppModel.UserProfile?) {
        profileRefreshJob?.cancel()
        profileRefreshJob = null
        unreadRefreshJob?.cancel()
        unreadRefreshJob = null
        _userProfile.value = profile
        _unreadMessages.value = 0
        syncMessageWatch()
    }

    fun onProviderActivated(active: BackendProvider?, isolationSwitchAccount: Boolean) {
        if (active == null) {
            resetJobsAndMessageState(profile = null)
            scope.launch { runCatching { backend.playbackController.refreshFavorites() } }
            return
        }
        if (isolationSwitchAccount) {
            resetJobsAndMessageState(profile = getCachedUserProfile())
            refreshUserProfile()
        }
    }

    fun refreshUserProfile() {
        profileRefreshJob?.cancel()
        if (activeProvider() == null) {
            unreadRefreshJob?.cancel()
            unreadRefreshJob = null
            _userProfile.value = null
            _unreadMessages.value = 0
            syncMessageWatch()
            return
        }
        if (_userProfile.value == null) {
            _userProfile.value = getCachedUserProfile()
        }
        profileRefreshJob = scope.launch(PlatformDispatchers.IO) {
            refreshUserProfileAwait()
        }
    }

    suspend fun refreshUserProfileAwait(): AppModel.UserProfile? {
        val provider = activeProvider()
        if (provider == null) {
            unreadRefreshJob?.cancel()
            unreadRefreshJob = null
            val previousUid = _userProfile.value?.resourceId
            _userProfile.value = null
            if (profileResolvedOnce && previousUid != null) bumpAccountGeneration()
            profileResolvedOnce = true
            _unreadMessages.value = 0
            syncMessageWatch()
            return null
        }
        val generation = sourceGeneration().value
        val credentialRevision = backend.cookieStorage.revision(provider.id, "default")
        var accountCheck: LoginSessionCheck = LoginSessionCheck.Unavailable
        val profile = try {
            when (val result = backend.unifiedSource.getCurrentAccount()) {
                is BackendResult.Success -> result.data
                    .also { accountCheck = if (it.loggedIn) LoginSessionCheck.LoggedIn else LoginSessionCheck.LoggedOut }
                    .takeIf { it.loggedIn }
                    ?.let { session ->
                        val uid = session.userId ?: return@let null
                        AppModel.UserProfile(
                            uid = uid.toLongOrNull() ?: 0L,
                            resourceId = uid,
                            nickname = session.nickname.orEmpty(),
                            avatarUrl = session.avatarUrl.orEmpty(),
                            accountType = session.accountType,
                            expiresAtEpochMs = session.expiresAtEpochMs,
                        )
                    }
                is BackendResult.Error -> {
                    accountCheck = result.toLoginSessionCheck()
                    null
                }
                is BackendResult.Unsupported -> null
            }
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            null
        }

        currentCoroutineContext().ensureActive()
        if (activeProvider() !== provider || sourceGeneration().value != generation ||
            backend.cookieStorage.revision(provider.id, "default") != credentialRevision
        ) return null
        if (accountCheck == LoginSessionCheck.LoggedOut) {
            AccountStore.setActive(provider.id, null)
        } else if (accountCheck == LoginSessionCheck.LoggedIn && profile != null) {
            AccountStore.updateCachedProfile(
                providerId = provider.id,
                uid = profile.resourceId,
                nickname = profile.nickname,
                avatarUrl = profile.avatarUrl,
                accountType = profile.accountType,
                expiresAtEpochMs = profile.expiresAtEpochMs,
            )
        }
        val finalProfile = when (accountCheck) {
            LoginSessionCheck.NetworkError -> _userProfile.value ?: getCachedUserProfile()
            LoginSessionCheck.Unavailable -> _userProfile.value
            else -> profile
        }
        publishUserProfile(finalProfile, refreshUnread = accountCheck == LoginSessionCheck.LoggedIn)
        return finalProfile
    }

    suspend fun publishVerifiedAccount(profile: AppModel.UserProfile) {
        profileRefreshJob?.cancel()
        publishUserProfile(profile, refreshUnread = true)
    }

    suspend fun publishSignedOutAccount(providerId: String) {
        profileRefreshJob?.cancel()
        AccountStore.setActive(providerId, null)
        publishUserProfile(null, refreshUnread = false)
    }

    private suspend fun publishUserProfile(finalProfile: AppModel.UserProfile?, refreshUnread: Boolean) {
        val previousUid = _userProfile.value?.resourceId
        _userProfile.value = finalProfile
        if (profileResolvedOnce && previousUid != finalProfile?.resourceId) bumpAccountGeneration()
        profileResolvedOnce = true
        if (finalProfile != null) {
            if (refreshUnread) refreshUnreadMessages()
        } else {
            clearUnreadMessages()
        }
        syncMessageWatch()
        runCatchingExceptCancellation { backend.playbackController.refreshFavorites() }
    }

    fun refreshUnreadMessages() {
        unreadRefreshJob?.cancel()
        val provider = activeProvider() ?: return
        val generation = sourceGeneration().value
        val uid = _userProfile.value?.uid ?: return
        if (hideMessagesEntry() ||
            socialAvailability(SocialFeature.Unread) != SocialAvailability.Available ||
            socialAvailability(SocialFeature.Inbox) != SocialAvailability.Available
        ) return
        unreadRefreshJob = scope.launch {
            val count = withContext(PlatformDispatchers.IO) {
                runCatching { socialRepositoryProvider().getUnreadCount() }.getOrDefault(0)
            }
            if (activeProvider() === provider && sourceGeneration().value == generation &&
                _userProfile.value?.uid == uid && !hideMessagesEntry()
            ) _unreadMessages.value = count
        }
    }

    fun clearUnreadMessages() {
        unreadRefreshJob?.cancel()
        _unreadMessages.value = 0
    }

    fun syncMessageWatch() {
        messageWatch.sync(scope)
    }

    fun isMessageNotifySubscribed(uid: Long): Boolean = messageNotifyPrefs.isSubscribed(activeProviderId(), uid)
    fun messageNotifySubscribedUids(): Set<Long> = messageNotifyPrefs.subscribedUids(activeProviderId())
    fun messageNotifySubscribedCount(): Int = messageNotifyPrefs.subscribedCount(activeProviderId())
    fun messageNotifyGuideDone(): Boolean = messageNotifyPrefs.isGuideDone()
    fun markMessageNotifyGuideDone() = messageNotifyPrefs.setGuideDone()
    fun messageNotifyMasterEnabled(): Boolean = messageNotifyPrefs.isMasterEnabled()

    fun setMessageNotifyMasterEnabled(enabled: Boolean) {
        messageWatch.setMasterEnabled(enabled)
        syncMessageWatch()
        if (enabled) messageWatch.tickNow(scope)
    }

    fun toggleMessageNotify(uid: Long, enabled: Boolean = !isMessageNotifySubscribed(uid)): Boolean {
        messageWatch.setSubscription(activeProviderId(), uid, enabled)
        syncMessageWatch()
        if (enabled) messageWatch.tickNow(scope)
        return enabled
    }

    fun setActiveChatPeer(uid: Long?) {
        messageWatch.activePeerUid = uid
    }

    fun onMessageNotificationClicked(providerId: String, peerUid: Long, title: String) {
        _pendingMessageOpen.value = AppModel.MessageOpenRequest(providerId, peerUid, title)
    }

    fun consumePendingMessageOpen() {
        _pendingMessageOpen.value = null
    }

    suspend fun clearUserProfile() {
        profileRefreshJob?.cancel()
        profileRefreshJob = null
        unreadRefreshJob?.cancel()
        unreadRefreshJob = null

        val wasLoggedIn = _userProfile.value != null
        _userProfile.value = null
        if (profileResolvedOnce && wasLoggedIn) bumpAccountGeneration()
        _unreadMessages.value = 0
        syncMessageWatch()

        onClearAccountLocalData()

        try {
            withContext(NonCancellable + Dispatchers.Default) { backend.playbackController.clearQueue() }
        } catch (cancel: CancellationException) {
            throw cancel
        } catch (_: Exception) {
        }

        scope.launch { runCatching { backend.playbackController.refreshFavorites() } }
    }
}
