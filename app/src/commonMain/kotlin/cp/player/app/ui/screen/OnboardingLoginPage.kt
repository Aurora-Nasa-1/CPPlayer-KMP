@file:OptIn(androidx.compose.material3.ExperimentalMaterial3ExpressiveApi::class)

package cp.player.app.ui.screen

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.CloudQueue
import androidx.compose.material.icons.filled.Person
import androidx.compose.material3.MaterialShapes
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import cp.player.app.i18n.cpStrings
import cp.player.app.ui.component.CpShapeBadge
import cp.player.app.ui.component.CpText
import cp.player.app.ui.screen.onboarding.OnboardingActionButton
import cp.player.app.ui.screen.onboarding.OnboardingCard
import cp.player.app.ui.screen.onboarding.OnboardingChips
import cp.player.app.ui.screen.onboarding.OnboardingColumn
import cp.player.app.ui.screen.onboarding.OnboardingHeader
import cp.player.app.ui.screen.onboarding.OnboardingNotice
import cp.player.app.ui.screen.onboarding.OnboardingScrollColumn
import cp.player.app.ui.theme.cpCardSurface

/**
 * 引导第 4 步：登录。
 *
 * 这里只负责「引导上下文」：步骤标题、权益说明、无音源空态、登录成功态，以及
 * 游客继续入口。真正的通道切换与登录表单由 [loginPane] 注入，账号页与引导页共用
 * 同一份实现，避免两套登录逻辑漂移。
 *
 * 版式要点：
 *
 * - **权益先说清楚**：登录能换到什么（歌单 / 红心 / 多账号）用三枚小胶囊摆在标题下，
 *   而不是塞进一段长说明 —— 用户扫一眼就知道值不值得登；
 * - **不自动翻页**：扫码成功的瞬间用户通常还在看手机，自动跳走会让「登录成功了
 *   没有」变成一个需要回头确认的问题。成功态停在原地，由用户点「继续」；
 * - **游客出口始终可见**：没有音源时是主按钮旁的次级入口，有音源时是登录面板下方
 *   的整行按钮，任何时候都不会「不登录就走不了」。
 *
 * @param stepIndex 当前步骤索引（0 基），默认 3（第 4 步）。
 * @param stepCount 总步骤数，默认 5。
 */
@Composable
internal fun OnboardingLoginPage(
    modifier: Modifier,
    hasProvider: Boolean,
    providerName: String?,
    isLogged: Boolean,
    nickname: String?,
    message: String?,
    verifyUrl: String?,
    qrRestored: Boolean,
    onGoToProvider: () -> Unit,
    onContinue: () -> Unit,
    onOpenVerifyUrl: () -> Unit,
    onDismissVerify: () -> Unit,
    onCopyVerifyUrl: () -> Unit,
    stepIndex: Int = 3,
    stepCount: Int = 5,
    loginPane: @Composable () -> Unit,
) {
    val s = cpStrings()
    OnboardingScrollColumn(modifier) {
        OnboardingColumn {
            OnboardingHeader(
                eyebrow = s.onboarding.stepProgress(stepIndex + 1, stepCount),
                title = providerName?.let { s.onboarding.accountAs(it) } ?: s.onboarding.accountTitle,
                description = s.onboarding.accountBody,
            )

            if (hasProvider && !isLogged) {
                Spacer(Modifier.height(12.dp))
                OnboardingChips(
                    labels = listOf(
                        s.onboarding.accountBenefitSync,
                        s.onboarding.accountBenefitLibrary,
                        s.onboarding.accountBenefitMulti,
                    ),
                )
            }

            Spacer(Modifier.height(16.dp))

            when {
                !hasProvider -> NoProviderLoginCard(
                    onGoToProvider = onGoToProvider,
                    onContinue = onContinue,
                )
                isLogged -> LoginSuccessCard(
                    nickname = nickname,
                    providerName = providerName,
                    onContinue = onContinue,
                )
                else -> {
                    message?.let {
                        OnboardingNotice(text = it)
                        Spacer(Modifier.height(10.dp))
                    }
                    verifyUrl?.let { url ->
                        SecurityVerificationCard(
                            verifyUrl = url,
                            onOpenWebview = onOpenVerifyUrl,
                            onDismiss = onDismissVerify,
                            onCopyUrl = onCopyVerifyUrl,
                        )
                        Spacer(Modifier.height(10.dp))
                    }
                    if (qrRestored) {
                        OnboardingNotice(text = s.account.qrRestored, isError = true)
                        Spacer(Modifier.height(10.dp))
                    }

                    loginPane()

                    Spacer(Modifier.height(12.dp))
                    OnboardingActionButton(
                        label = s.onboarding.loginLater,
                        onClick = onContinue,
                        icon = Icons.Filled.Person,
                        tonal = true,
                    )
                    Spacer(Modifier.height(6.dp))
                    CpText(
                        text = s.onboarding.loginLaterNote,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        textAlign = TextAlign.Center,
                        maxLines = Int.MAX_VALUE,
                    )
                }
            }
        }
    }
}

@Composable
private fun NoProviderLoginCard(
    onGoToProvider: () -> Unit,
    onContinue: () -> Unit,
) {
    val s = cpStrings()
    OnboardingCard {
        Column(
            modifier = Modifier.fillMaxWidth(),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            CpShapeBadge(
                icon = Icons.Filled.CloudQueue,
                polygon = MaterialShapes.Clover4Leaf,
                size = 72.dp,
                containerColor = MaterialTheme.colorScheme.primaryContainer,
                contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
            )
            Spacer(Modifier.height(12.dp))
            CpText(
                text = s.onboarding.noProviderTitle,
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold,
                textAlign = TextAlign.Center,
                maxLines = 2,
            )
            Spacer(Modifier.height(6.dp))
            CpText(
                text = s.onboarding.noProviderBody,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center,
                maxLines = Int.MAX_VALUE,
            )
            Spacer(Modifier.height(14.dp))
            OnboardingActionButton(
                label = s.onboarding.goConfigureProvider,
                onClick = onGoToProvider,
                icon = Icons.Filled.CloudQueue,
            )
            Spacer(Modifier.height(4.dp))
            TextButton(onClick = onContinue) {
                CpText(
                    text = s.onboarding.guestContinue,
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                )
            }
        }
    }
}

@Composable
private fun LoginSuccessCard(
    nickname: String?,
    providerName: String?,
    onContinue: () -> Unit,
) {
    val s = cpStrings()
    Surface(
        shape = MaterialTheme.shapes.extraLarge,
        color = cpCardSurface(),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(
            modifier = Modifier.fillMaxWidth().padding(20.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            CpShapeBadge(
                icon = Icons.Filled.Check,
                polygon = MaterialShapes.Cookie9Sided,
                size = 72.dp,
                containerColor = MaterialTheme.colorScheme.primary,
                contentColor = MaterialTheme.colorScheme.onPrimary,
            )
            CpText(
                text = nickname?.takeIf { it.isNotBlank() } ?: s.onboarding.loggedIn,
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.Bold,
                textAlign = TextAlign.Center,
                maxLines = 2,
            )
            CpText(
                text = s.onboarding.loginSuccess(providerName ?: s.account.currentProvider),
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center,
                maxLines = 2,
            )
            Spacer(Modifier.height(2.dp))
            OnboardingActionButton(
                label = s.onboarding.continueLabel,
                onClick = onContinue,
                icon = Icons.Filled.Check,
            )
        }
    }
}
