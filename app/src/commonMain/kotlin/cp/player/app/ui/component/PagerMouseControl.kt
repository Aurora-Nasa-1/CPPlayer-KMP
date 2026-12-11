package cp.player.app.ui.component

import androidx.compose.ui.Modifier

/**
 * 桌面端鼠标操作支持：垂直滚轮/Shift+滚轮 翻页，按住鼠标中键或右键左右拖拽翻页。
 *
 * HorizontalPager 默认只响应水平方向的滚轮（多数鼠标没有），且垂直滚轮会被外层
 * 纵向滚动容器消费，导致电脑端无法用鼠标操作首页顶部的横向卡片。
 * Android 端为空实现。
 */
expect fun Modifier.desktopPagerMouseControl(
    onScrollLeft: () -> Unit,
    onScrollRight: () -> Unit,
    pageCount: Int,
): Modifier

/**
 * 桌面端滚轮兜底：给 [androidx.compose.material3.carousel.HorizontalMultiBrowseCarousel]
 * 这类**嵌在纵向页面里**的横向轮播准备的。
 *
 * 与 [desktopPagerMouseControl] 的区别只有一个：事件阶段。
 * [desktopPagerMouseControl] 挂 `Initial` 抢先接管，适合整页切换语义的 Pager；
 * 本函数挂 `Final`，只在外层纵向容器没有消费这次滚轮时（页面已经滚到顶/底、
 * 垂直滚轮本来无处可去）才把垂直滚轮转成横向翻页——和
 * `LazyScrollRow` 的 `desktopHorizontalWheelScroll` 是同一条规矩：
 * 页面还能朝那个方向滚时滚轮归页面，滚到尽头才轮到横向组件。
 *
 * [canScrollForward] / [canScrollBackward] 由调用方按当前状态给出（轮播的
 * `currentItem` 与总数），这里只在「还能朝该方向翻」时才触发对应回调并消费事件：
 * 翻到尽头就放行，语义与横向行一致，不会像整页 Pager 那样把滚轮扣在边界上。
 *
 * Android / Wasm 端为空实现（触屏/触控板本身就是横向手势）。
 */
expect fun Modifier.desktopCarouselWheelScroll(
    onScrollLeft: () -> Unit,
    onScrollRight: () -> Unit,
    canScrollForward: () -> Boolean,
    canScrollBackward: () -> Boolean,
): Modifier
