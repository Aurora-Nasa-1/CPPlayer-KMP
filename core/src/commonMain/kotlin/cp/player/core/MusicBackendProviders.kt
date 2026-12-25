package cp.player.core

import cp.player.core.pluginrepo.PluginInstallOutcome
import cp.player.core.pluginrepo.RepositoryPluginKind
import cp.player.core.pluginrepo.compatibility
import cp.player.core.pluginrepo.currentPluginTarget
import cp.player.core.provider.BackendProvider
import cp.player.core.provider.formatProviderRevisionMismatchHint
import cp.player.core.provider.hasContractRevisionMismatch
import cp.player.core.util.PlatformDispatchers
import cp.player.core.util.isNativeLinkageError
import cp.player.sdk.AccountSession
import cp.player.sdk.FailureCategory
import cp.player.sdk.ProviderException
import cp.player.sdk.RecoveryAction
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Provider 模块导入/更新/切换/删除、凭据校验与仓库插件安装逻辑（从 [MusicBackend] 拆出）。
 */
internal suspend fun MusicBackend.performVerifyProviderCredential(
    providerId: String,
    credential: String,
): BackendResult<AccountSession> =
    try {
        BackendResult.Success(providerManagerInternal.sdkSessions.verifyCredential(providerId, credential))
    } catch (e: CancellationException) {
        throw e
    } catch (e: ProviderException) {
        if (e.failure.category == FailureCategory.UNSUPPORTED) BackendResult.Unsupported(e.failure.message)
        else BackendResult.Error("Provider ${e.failure.category}", cause = e)
    } catch (e: Exception) {
        BackendResult.Error("Provider credential check failed", cause = e)
    } catch (e: Throwable) {
        if (e.isNativeLinkageError()) {
            val provider = providerManagerInternal.currentProvider ?: state.activeProvider
            val mismatch = provider?.hasContractRevisionMismatch() == true
            val message = if (mismatch) {
                "Provider native library error（${formatProviderRevisionMismatchHint(provider)}）"
            } else {
                "Provider native library error（可能需要升级音源，请前往「插件中心 → 更新」检查并更新）"
            }
            BackendResult.Error(
                message = message,
                cause = e,
                category = FailureCategory.RUNTIME,
                reason = if (mismatch) "contract_revision_mismatch" else null,
                userMessage = message,
                recoveryAction = RecoveryAction.UPDATE_PROVIDER,
            )
        } else {
            throw e
        }
    }

internal fun MusicBackend.performImportModule(zipPath: String): ImportResult {
    val details = moduleManagerInternal.importModuleDetails(zipPath)
        ?: return ImportResult.Failed(moduleManagerInternal.lastLoadError ?: "导入失败")
    val provider = details.provider
    val isUpdate = details.isUpdate
    val replacedId = details.replacedProviderId
    backendScope.launch {
        pluginRepositories.forgetInstall("provider:${provider.id}")
        replacedId?.let { pluginRepositories.forgetInstall("provider:$it") }
    }

    if (details.pendingRestart) {
        return ImportResult.PendingRestart(
            providerId = provider.id,
            providerName = provider.name,
            message = "音源正在使用中，已保存更新包，重启应用后自动生效",
        )
    }

    val active = activeProvider()
    val shouldActivate = active == null ||
        !active.isReady() ||
        (isUpdate && (active.id == provider.id || active.id == replacedId))

    return if (shouldActivate) {
        val result = switchProviderInternal(provider, save = true)
        when (result) {
            is BackendResult.Success -> ImportResult.Activated(provider, isUpdate = isUpdate, replacedProviderId = replacedId)
            is BackendResult.Error -> ImportResult.Failed(result.message)
            is BackendResult.Unsupported -> ImportResult.Failed(result.message)
        }
    } else {
        ImportResult.Loaded(provider, isUpdate = isUpdate, replacedProviderId = replacedId)
    }
}

internal fun MusicBackend.performUpdateModule(zipPath: String, targetId: String): ImportResult {
    val details = moduleManagerInternal.updateModuleDetails(zipPath, targetId)
        ?: return ImportResult.Failed(moduleManagerInternal.lastLoadError ?: "更新失败")
    val provider = details.provider
    val replacedId = details.replacedProviderId
    backendScope.launch {
        pluginRepositories.forgetInstall("provider:${provider.id}")
        replacedId?.let { pluginRepositories.forgetInstall("provider:$it") }
    }

    if (details.pendingRestart) {
        return ImportResult.PendingRestart(
            providerId = provider.id,
            providerName = provider.name,
            message = "音源正在使用中，已保存更新包，重启应用后自动生效",
        )
    }

    val active = activeProvider()
    val shouldActivate = active == null ||
        !active.isReady() ||
        active.id == targetId ||
        active.id == provider.id ||
        active.id == replacedId

    return if (shouldActivate) {
        when (val result = switchProviderInternal(provider, save = true)) {
            is BackendResult.Success -> ImportResult.Activated(provider, isUpdate = true, replacedProviderId = replacedId)
            is BackendResult.Error -> ImportResult.Failed(result.message)
            is BackendResult.Unsupported -> ImportResult.Failed(result.message)
        }
    } else {
        ImportResult.Loaded(provider, isUpdate = true, replacedProviderId = replacedId)
    }
}

internal fun MusicBackend.performRetryActivation(): BackendResult<Unit> {
    val current = providerManagerInternal.currentProvider
    if (current != null && current.isReady()) {
        _stateFlow.value = BackendState.Ready(current)
        return BackendResult.Success(Unit)
    }
    val candidates = moduleManagerInternal.getAvailableProviders().filter { it.isReady() }
    if (candidates.isEmpty()) {
        val all = moduleManagerInternal.getAvailableProviders()
        if (all.isEmpty()) {
            _stateFlow.value = BackendState.NoProvider
            return BackendResult.Success(Unit)
        }
        val msg = extractProviderError(all.first()) ?: "所有 Provider 都未就绪"
        _stateFlow.value = BackendState.Error(msg)
        return BackendResult.Error(msg)
    }
    val preferredId = providerManagerInternal.getLastActiveProviderId()
    val target = candidates.firstOrNull { it.id == preferredId } ?: candidates.first()
    return switchProviderInternal(target, save = true)
}

internal fun MusicBackend.performDeleteModule(providerId: String): BackendResult<Unit> {
    val deletingActive = providerId == activeProviderId()
    val ok = moduleManagerInternal.deleteModule(providerId)
    if (!ok) return BackendResult.Error("删除模块失败: $providerId")
    val remaining = moduleManagerInternal.getAvailableProviders()
    if (deletingActive || remaining.isEmpty()) {
        if (remaining.isEmpty()) {
            providerManagerInternal.switchProvider(null, context, save = true)
            _stateFlow.value = BackendState.NoProvider
        } else {
            val fallback = remaining.firstOrNull { it.isReady() } ?: remaining.first()
            val switched = switchProviderInternal(fallback, save = true)
            if (switched !is BackendResult.Success) {
                // 被删的旧音源已被关闭，不能让 currentProvider 继续悬空指向它。
                providerManagerInternal.switchProvider(null, context, save = false)
                _stateFlow.value = BackendState.Error(
                    (switched as? BackendResult.Error)?.message ?: "剩余音源均未就绪",
                )
            }
        }
    }
    return BackendResult.Success(Unit)
}

internal fun MusicBackend.switchProviderInternal(provider: BackendProvider, save: Boolean): BackendResult<Unit> {
    val previousReady = providerManagerInternal.currentProvider?.takeIf { it !== provider && it.isReady() }
    fun clearDisposedCurrentIfNeeded() {
        if (previousReady == null && providerManagerInternal.currentProvider?.isReady() == false) {
            providerManagerInternal.switchProvider(null, context, save = false)
        }
    }
    return try {
        val ok = providerManagerInternal.switchProvider(provider, context, save = save)
        if (!ok) {
            val msg = providerManagerInternal.lastSwitchError ?: extractProviderError(provider) ?: "Provider 切换失败"
            if (previousReady != null) {
                // Ready(old) -> switchProvider 失败保持 Ready(old) 不变，避免整页跳死到 BackendErrorScreen。
                _stateFlow.value = BackendState.Ready(previousReady)
            } else {
                clearDisposedCurrentIfNeeded()
                _stateFlow.value = BackendState.Error(msg)
            }
            return BackendResult.Error(msg)
        }
        if (provider.isReady()) {
            _stateFlow.value = BackendState.Ready(provider)
            BackendResult.Success(Unit)
        } else {
            val msg = extractProviderError(provider) ?: "Provider 服务启动失败"
            if (previousReady != null) {
                providerManagerInternal.switchProvider(previousReady, context, save = false)
                _stateFlow.value = BackendState.Ready(previousReady)
            } else {
                clearDisposedCurrentIfNeeded()
                _stateFlow.value = BackendState.Error(msg)
            }
            BackendResult.Error(msg)
        }
    } catch (e: Throwable) {
        val msg = "切换 Provider 失败: ${e.message}"
        if (previousReady != null) {
            _stateFlow.value = BackendState.Ready(previousReady)
        } else {
            clearDisposedCurrentIfNeeded()
            _stateFlow.value = BackendState.Error(msg)
        }
        BackendResult.Error(msg, cause = e)
    }
}

internal suspend fun MusicBackend.installRepositoryPluginPackage(
    plugin: cp.player.core.pluginrepo.RepositoryPlugin,
    zipPath: String,
): PluginInstallOutcome = when (plugin.kind) {
    RepositoryPluginKind.PROVIDER -> {
        val previous = moduleManagerInternal.getProvider(plugin.id)
        val incompatibility = plugin.compatibility(
            currentPluginTarget(),
            applicationVersionName,
        ).second
        check(incompatibility == null) { incompatibility ?: "No compatible plugin package" }
        // 已安装的 provider 都是进程内 SDK（JNI / JS），运行中无法卸下旧实例，
        // 因此一律排队到下次启动再替换。旧版可热替换的 HTTP provider 已不存在。
        if (previous != null) {
            check(withContext(PlatformDispatchers.IO) { moduleManagerInternal.queueRepositoryUpdate(zipPath, plugin.id) }) {
                "Cannot save the update for the next restart"
            }
            PluginInstallOutcome(restartRequired = true)
        } else {
            check(activeProviderId() != plugin.id || !playbackController.state.value.isPlaying) {
                "Pause playback before updating the active provider"
            }
            val details = withContext(PlatformDispatchers.IO) { moduleManagerInternal.installRepositoryModule(zipPath, plugin.id) }
                ?: error(moduleManagerInternal.lastLoadError ?: "Provider installation failed")
            var warning: String? = null
            if (activeProvider() == null || activeProviderId() == plugin.id) {
                val result = switchProviderInternal(details.provider, save = true)
                if (result !is BackendResult.Success) {
                    warning = "Provider installed but activation failed; open provider management to retry"
                }
            }
            PluginInstallOutcome(warning = warning)
        }
    }
    RepositoryPluginKind.LYRICS -> {
        val existing = lyricsPlugins.listSources().find { it.id == plugin.id }
        check(existing?.bundled != true) { "Built-in plugins are updated with the application" }
        val ids = lyricsPlugins.importPluginZip(zipPath)
        check(ids == listOf(plugin.id)) { "Unexpected lyrics package identity" }
        if (existing == null) {
            lyricsPlugins.setEnabled(plugin.id, false)
            lyricsSourceRegistry.setEnabled(plugin.id, false)
        }
        lyricsSourceRegistry.reload()
        PluginInstallOutcome()
    }
}
