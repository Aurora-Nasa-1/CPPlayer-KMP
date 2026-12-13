package cp.player.app.ui.anim

import androidx.compose.animation.AnimatedVisibilityScope
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.animation.SharedTransitionScope

/**
 * 共享元素转场 [androidx.compose.animation.SharedTransitionLayout] 的 scope。
 *
 * 由 `App.kt` 在根层提供，只覆盖「全局 MiniPlayer + 独立播放页覆盖层」这一对
 * （小卡片长成全屏）。页面栈**不在**这层作用域里 —— 顶栏归壳层画、不进页面转场，
 * 栈里没有共享元素，塞进来只会让整棵页面树每帧白跑一遍 Lookahead 测量。
 */
val LocalSharedTransitionScope = staticCompositionLocalOf<SharedTransitionScope?> { null }

/**
 * 根 Navigator 页面转场的 [AnimatedVisibilityScope]。
 *
 * `Voyager ScreenTransition` 内部是 AnimatedContent，每个（进 / 退场）页面内容
 * 各持一个 scope；在这里按页面提供，路由页的 sharedBounds 才有 animatedVisibilityScope
 * 可挂 —— 共享元素的形变时长与页面转场因此是同一条时间线。
 */
val LocalNavAnimatedVisibilityScope = staticCompositionLocalOf<AnimatedVisibilityScope?> { null }
