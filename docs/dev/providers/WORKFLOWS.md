# 分域实现

> 按业务域组合方法：搜索、播放、评论、一起听、MV/DJ、写入、上传、登录。
> 契约版本 `kmp-sdk-v1` · 更新 2026-12-30

逐项签名与能力名见 [SDK_OPERATIONS](SDK_OPERATIONS.md)，字段与默认值见 [SDK_TYPES](SDK_TYPES.md)。

## 1. 实现与声明

| 语言 | 声明方式 |
|---|---|
| Kotlin | 实现 `MusicProvider`；扩展方法继承 `ExtendedOperations`，未实现抛 `ProviderException(Unsupported)` |
| JavaScript | `globalThis.provider` 上提供 `capabilities` 数组与对应异步方法，每个方法收 `(request, context)` |
| TypeScript | 从 `provider-sdk-kmp/js/index.mjs` 导入 `defineProvider` 与导出类型 |

| 规则 | 内容 |
|---|---|
| 能力常量 | 原有在 `Capability`，扩展在 `ExtendedCapability` |
| 只声明不实现 | 视为未实现 |
| 部分实现 | 允许；`tracks.getMany` 可由 `tracks.get` 默认逐项实现 |
| 隐式借用 | 其余能力不得借用另一端点或另一账号 |
| 无参操作 | Kotlin 用 `Bytes(byteArrayOf())`；JS 收到 `{ value: Int8Array(0) }` 或等价空 typed array |
| 完成度 | SDK 声明、运行期实现、统一层入口、页面入口是四个不同条件 |

## 2. 搜索、目录与分页

| 资源 | 搜索 | 详情 / 内容 |
|---|---|---|
| 歌曲 | `search` | `get`、`getMany`、`resolve` |
| 歌单 | `searchPlaylists` | `getPlaylist`、`getPlaylistTracks` |
| 专辑 | `searchAlbums` | `getAlbum` |
| 歌手 | `searchArtists` | `getArtist`、`getArtistTracks`、`getArtistAlbums` |
| MV | `searchMvs` | `getMv`、`resolveMv` |
| 视频 | `searchVideos` | `getVideo`、`resolveVideo` |
| 用户 | `searchUsers` | `getUserProfile` |
| DJ 电台 | `searchDjRadios` | `getDjRadio`、`getDjPrograms` |

| 规则 | 内容 |
|---|---|
| ID | 当前 Provider 的裸字符串；`001`、`A`、`a`、`A,a` 不转换、不拆分 |
| `accountId` | 宿主账号槽位，不是上游用户 ID |
| 命名空间入口 | 应用侧核对 Provider；直接传 request DTO 的扩展方法已绑定当前会话 |
| `limit` | 结果条数上限 |
| `offset` | 从零开始的条目偏移；上游用页码时由 Provider 转换，例：`offset / limit + 1` |
| 单页上限 | 500 项 |
| 消息上限 | 编解码后 4 MiB；更小的上游上限仍然生效 |
| `total` / `hasMore` | 未知返回 null；不用当前页长度或 `items.isNotEmpty()` 伪造 |
| 游标 | 不解析、不 URL 解码、不转数字；首次通常 null，后续原样回传响应 token（含空字符串） |
| 归一化陷阱 | 不要写 `cursor || undefined` |

未知 `hasMore`（`null`）与已知 `false` 不同。上游省略 `hasMore` 时，宿主默认按满页（返回条数达到 `limit`）继续翻页，直到不足一页或空页；音源已知末页时应显式返回 `hasMore = false`。

收藏 ID 超过 500 项时实现 `getLikeListPage(PagedIdRequest): IdPage` 并声明 `accounts.likes.page`（tag 166）：

| 项 | 约定 |
|---|---|
| `id = "self"` | 当前登录账号 |
| 每页上限 | 500 项 |
| `hasMore` | 必须明确给出，不能用空页表示「还有下一页」 |
| 宿主行为 | 按实际返回条数递增 offset；取完全部页才发布完整集合；最多合并 1,000,000 项 |
| 旧能力 | `accounts.likes` / `getLikeList(UserRequest)` 保持有界完整集合语义，不能静默截断为前 500 项 |

目录相关 DTO 不是任意上游参数字典。

| 方法 | 语义 |
|---|---|
| `getNewAlbums` | 既有的有限发现选择 |
| `browseNewAlbums` | 支持 area / offset |
| `getLatestAlbums` | 最新发现选择 |
| `getAlbumChart` | `new` / `hot` 与可选年月 |
| `getAlbum` | 返回完整专辑内容，仍受 500 项与字节上限约束，不可静默截断 |
| `getUserFollows` / `getUserFolloweds` | 既有返回 `ArtistPage`，不是 `SocialUserPage`；不要在现有 tag 下换 DTO |

推荐、FM、相似内容、历史推荐、数字专辑、歌手浏览各自声明能力。年月、区域、首字母等支持值写进音源说明；不支持时明确返回 Unsupported。

## 3. 播放、音质与歌词

`resolve`、`resolveMv`、`resolveVideo` 返回 `MediaResource`。

| 字段 | 约定 |
|---|---|
| `actualQuality` | 按实际资源填写 |
| 媒体头 | 明确列出 |
| 格式 / 码率 / 大小 / 到期时间 | 未知留 null |
| 时长 | 毫秒 |
| 绝对时间 | Unix epoch 毫秒 |
| `ScrobbleRequest.playedSeconds` | 明确的秒数例外 |

| 下载类型 | 调用 |
|---|---|
| 音频 | `resolve` |
| MV | `resolveMv` |
| 视频 | `resolveVideo` |

宿主按实际质量与已知容器格式确定下载记录与后缀；过期直链重新解析；只转发 Provider 返回的媒体头，不从账号会话注入 Cookie。播放缓存跨音质回退须匹配账号、凭据版本与设置摘要；无归属的旧索引不参与账号回退。保存或清除当前账号凭据会立即取消旧会话请求，Provider 必须响应协程取消。

### DRM

加密播放走 `resolveDrm`（tag 168）+ `exchangeLicense`（tag 169），不修改 `resolve` 的返回类型。

| 步骤 | Provider 行为 | 宿主行为 |
|---|---|---|
| 解析 | 把 ID 映射到上游曲目，取 HLS/asset 清单 | 只传平台真正支持的 key system |
| 选择 | 按请求 key system 优先级选 manifest 里的 `EXT-X-KEY` / `EXT-X-SESSION-KEY` | 不猜 key system、不把无类型 PSSH 当 FairPlay |
| 返回 | `ResolvedMedia.resource` + `DrmDescriptor?`；明文流可返回 `drm = null` | `drm = null` 走普通 `load`，否则走 `loadDrm` |
| 许可 | 收到 challenge 后调用上游 license 端点，返回原始 license 字节 | 只在 `licenseUrl = null` 时调用；`licenseUrl` 非空可直接 POST |
| 失败 | 没有匹配信令时返回 `Unsupported` | 回退 `resolve` 的明文 preview，再失败则报错 |

| 禁止 | 原因 |
|---|---|
| 在 `DrmDescriptor` 里放 content key 或缓存 license | 契约只承载信令；密钥生命周期属于平台 CDM |
| 记录 challenge / license | 敏感字节，日志与崩溃报告都会泄露 |
| 把加密 HLS URL 放进旧 `resolve` | 宿主没有 DRM 信息时会直接播放失败 |
| 让 DRM 流进入缓存 / 下载 / 本地中继 | 这些路径只理解明文，且会持久化密文 |

平台支持矩阵：Android 通过 Media3 支持 Widevine；Flick 引擎本身不实现 DRM，但宿主在 `loadDrm` 时会强制切到 Media3；Windows 桌面通过 WebView EME 桥（Edge / Chrome / WebView2 内核）支持 Widevine，未发现内核时能力位为空、不请求 `resolveDrm`；Apple 平台的 FairPlay 尚未接入。Provider 不需要为这些平台降级协议——同一份 `resolveDrm` / `exchangeLicense` 在三端通用。

`media.qualities` 对应 `getMediaQualities`，支持 `song`、`audio`、`mv`、`video`。

| 规则 | 内容 |
|---|---|
| `QualityOption.id` | 唯一业务音质 key |
| `available = false` | 可表示当前账号不可用，应用会过滤 |
| 禁止 | 返回歌单或专辑的「音质」；用 manifest 静态映射冒充实时可用性 |
| `qualityOptions` | 负责应用档位与业务 key 映射 |
| `actualQuality` | 负责实际返回档位 |

`getLyrics` 至少返回 LRC、TTML、YRC 中一种主格式；没有匹配返回 NotFound。翻译与罗马音不能单独冒充主歌词。独立 Lyrico 插件与本地边车不属于此 SDK 包协议。

## 4. 评论与楼层

旧 `getComments(CommentPageRequest)` 只接收 offset；新 `getCommentPage(CommentQuery)` 才能接收输入 cursor。需要游标分页时声明 `comments.page`。

| 情形 | 统一层行为 |
|---|---|
| 请求 cursor 为 null 且新能力不存在 | 使用旧能力 |
| cursor 非 null | 不为降级丢弃 token |

`sortType` 的 SDK 语义：1 推荐、2 热度、3 最新。上游若用 99 等值，由 Provider 映射回 SDK 值。响应必须带真实有效排序：例如推荐被降为热度时返回 2，翻页回传它。

资源类型为 `music`、`song`、`mv`、`playlist`、`album`、`dj`、`video`、`event`；应用的命名空间 helper 把歌曲的 `music` 映射到 `song` ID 类型。

```typescript
import { defineProvider } from "../../provider-sdk-kmp/js/index.mjs";

const provider = defineProvider({
  capabilities: ["comments.page"],
  async getCommentPage(request, context) {
    // service is the provider's own upstream adapter.
    const page = await service.comments(request, context);
    return {
      comments: page.comments,
      totalCount: page.totalCount,
      hasMore: page.hasMore,
      cursor: page.nextCursor,
      sortType: page.effectiveSort
    };
  }
});
```

上例说明数据映射，`service` 由音源实现；可编译类型示例见 [`contract.test.mts`](../../../provider-sdk-kmp/js/contract.test.mts)。不要把上游评论 JSON 整体塞进某个字符串字段。

| 项 | 约定 |
|---|---|
| 楼层首页 | `getFloorComments` 用 `time = 0`，下一页原样回传 `nextTime` |
| `topReplies` | 只是内联预览，不代表已获取完整楼层页 |
| 发表成功无返回体 | `CreatedComment.comment` 可为 null，由应用刷新列表 |
| 评论 / 回复 ID | 保留 v1 数字 ID，范围受 JS safe integer 限制；不要声称已全部不透明 |
| 超界身份 | 新增兼容操作，不改旧字段顺序、不静默转 0 |

## 5. 私信、通知与动态

| 方法 | 返回 |
|---|---|
| `getPrivateMessages` | 会话摘要 |
| `getMessageHistory` | 新到旧的消息 |
| `getRecentContacts` | 联系人 |

| 项 | 约定 |
|---|---|
| `sendMessage` | 只发纯文本 |
| `sendResourceMessage` | 发 `song`、`album`、`playlist` 资源及附言；与 `sendMessage` 不是同一种正文编码 |
| 多收件人 | 1..100 个裸用户 ID |
| 已读 | 单独使用 `markMessageAsRead` |

| 通知类型 | 方法 | 分页 |
|---|---|---|
| 评论通知 | `getCommentNotifications` | 游标 |
| 提及 | `getMentionNotifications` | 条目 offset |
| 系统通知 | `getSystemNotifications` | 游标 |

`Notification` 只含文本、时间与已知的发送人 / 资源引用，不回传旧 API 封套。`getUnreadCount` 的各类计数独立，不能合并到私信数。

`getCalendar` 的可选范围用 epoch 毫秒；动态列表和搜索都使用不透明 `cursor`。只有 `hasMore` 为 `true` 且游标非空时才继续翻页，换关键词从首页重新请求。

| 动态方法 | 语义 |
|---|---|
| `getEvents` | 当前账号的关注流；返回 `EventPage` 与不透明 `cursor` |
| `getUserEvents` | 指定用户的动态；请求里的用户 ID 保持字符串 |
| `searchEvents` | 按关键词查找当前会话可见的动态（`social.events.search`，tag 171） |
| `publishEvent` | 以当前账号发纯文字动态（`social.events.publish`，tag 172）；正文最多 140 个 Unicode 码点 |
| `deleteEvent` | 删除有权限的动态 |
| `forwardEvent` | 转发动态并附纯文本 |
| `shareResource` | 分享歌曲等资源到动态，可附文字。资源类型由音源实现决定；发纯文字用 `publishEvent` |
| `likeResource` | 显式设置 `liked` 状态；资源类型包含动态本身，不能实现成「切换」 |

| `SocialEvent` 字段 | 约定 |
|---|---|
| `id` | 音源私有的不透明标识；点赞、评论、转发和删除都原样回传，不能转为数字或自行拼接线程 ID |
| `text` | 正文纯文本，不是 JSON 或 HTML |
| `imageUrls` | 明确 URL 列表，不塞入未拆分的图片封套 |
| `resourceType` / `resourceId` | typed 资源快照；未知类型不要猜成歌曲 |
| `resourceTitle` / `resourceCoverUrl` / `resourceSubtitle` | 展示快照，可为空 |
| `liked` / `likedCount` / `commentCount` / `forwardCount` | 上游没给计数时保持 0，不伪造 |
| `location` | 纯文本地点，可为空 |
| `forwardedFrom` | `EventOrigin`，只允许一层非递归快照；不要再嵌 `SocialEvent` |

宿主把 `social.events` / `social.userEvents` 映射为 UI 能力 `socialFeed`，把
`messages.unread` / `messages.conversations` / `messages.history` 映射为 `messages`。
搜索、纯文字发布与资源分享分别声明能力。旧音源无需改动；未实现时返回 `Unsupported`。
发布或分享遇到超时等结果不确定的错误时，先检查自己的动态，避免自动重试造成重复发表。

网易云原生音源把搜索映射到 `event/search/list/get/v1`，把文字和歌曲发布映射到 `share/friends/resource`。网易云的偏移仅作为音源内部的游标格式；宿主不解析它，也不把歌曲 ID 当作新动态 ID。

## 6. 一起听

调用顺序通常是：状态检查 → 建房或验邀请 / 接受邀请 → 心跳、快照、命令、队列同步。房间与用户 ID 为字符串。`inRoom = true` 必须有 room。Provider 不创建第二个宿主后端，也不自行启动服务端。

| 输入 / 输出 | 约定 |
|---|---|
| `ListenHeartbeatRequest` | `positionMs` 为毫秒，`playStatus` 为 PLAY / PAUSE |
| `ListenHeartbeat` | 正数 `intervalMs`，不转成上游旧 `timeSpan` 秒数 |
| `ListenCommand` | PLAY / PAUSE / PROGRESS / GOTO；GOTO 必须带 trackId |
| `ListenQueueRequest.action` | REPLACE / ADD / DELETE，按上游语义执行 |
| `ListenQueueRequest.trackIds` | 保序保留重复项；空 REPLACE 明确清空 |
| `ListenSnapshot.playlist` | null 是没有队列快照；空列表是有快照但队列为空 |
| `sequence` / `serverSequence` / `version` | 非负 safe integer，不用时间戳猜值 |

应用按版本与序列号协调状态。Provider 不把缺失值伪造成最新命令，也不吞掉失效会话。页面通过 `SdkListenTogetherBackend` 接入；切换音源或账号会清除旧房间与待发送指令。`MutationResult.success = false` 必须视为失败。

当前应用房间模型仍用 Long 用户 ID：只有能精确往返的正整数 ID 可进入该 UI；带前导零、超范围或其他字符串明确返回 Unsupported。SDK 本身保留原始字符串。

## 7. MV、视频与 DJ

MV 与视频使用独立 ID 类型与能力；相同字符串不说明是同一种资源。`resolution` 是垂直像素数，宿主接受 1..16384，返回资源仍须描述真实质量。

| 项 | 约定 |
|---|---|
| `getVideoGroups` / `getVideoCategories` | 不同操作 |
| `getVideosByGroup.id` | 分组 ID |
| 时间线 | 普通时间线与推荐时间线分别实现 |
| `DjRadio` / `DjProgram` | 不可互换；节目包含可播放的 `Track` |
| `getDjPrograms.id` | 电台 ID |
| `getDjProgram.id` | 节目 ID |
| `browseDjRanking(kind)` | 新 / 热榜选择 |
| `getDjRanking` | 保留原有默认榜单语义 |
| `getRecentDjRadios` | 返回电台，不是节目 |
| 分类 / 分类下电台 / 订阅者 / 用户电台 | 各有 typed 方法 |

## 8. 歌单写入与导入

| 规则 | 内容 |
|---|---|
| 收藏与点赞 | 接收目标布尔状态，不能实现为「切换当前状态」，否则重试会切回去 |
| `updatePlaylist` | 局部更新：null 不改，`tags = []` 清空标签，至少提供一个更新字段 |
| `reorderPlaylists` / `reorderPlaylistTracks` | 1..500 个唯一 ID，严格按输入顺序执行，不排序、不去重 |
| 与一起听的区别 | 队列允许重复项 |
| 封面上传 | 接收字节，返回 `ImageUploadResult` |
| `updatePlaylistCover` | 用已有图片 ID 应用到歌单 |
| 上传语义 | 上游是否在上传时同时应用图片需在音源说明写明；不要把静态 URL 当已上传 imageId |

`createPlaylistImport` 恰好选一种源：非空 `tracks`、非空白 `text` 或非空 `links`。导入名非空白、最多 256 字符。

| 项 | 约定 |
|---|---|
| 返回 | taskId |
| 轮询 | `getPlaylistImportStatus(IdRequest(taskId))`，响应必须是同一 taskId |
| 状态 | pending / running / completed / failed |
| 未知计数 | null |
| 失败说明 | 不得含原始凭证 |

## 9. 图片与云盘上传

图片规则：

| 项 | 值 |
|---|---|
| MIME | `image/jpeg`、`image/png`、`image/webp` |
| 正文 | 1..1048576 字节 |
| `filename` | basename，不是宿主路径 |
| 转码 | 支持 MIME 不等于宿主会替 Provider 转码 |
| 字节类型 | Kotlin `ByteArray`，JS `Int8Array` / `Uint8Array` |
| 有符号字节转 HTTP payload | 保留低 8 位，不能把负数夹成 0 |

云盘上传三阶段：

| 阶段 | 输入 | 输出 / 校验 |
|---|---|---|
| `prepareCloudUpload` | 文件名、正数总字节数、32 位十六进制文件 MD5、正数 bps | 本会话 uploadId、needsUpload、下一个 offset、1..1048576 的 chunkSize |
| `uploadCloudChunk` | offset、content、last | 校验句柄归属、顺序、大小、最后一块边界；整块成功或整块失败；响应 offset = 输入 offset + 正文长度；complete 必须等于 last |
| `completeCloudUpload` | 句柄，可选标题 / 歌手 / 专辑 | 发布文件；去重路径也由 Provider 校验何时可发布，不伪造完成确认 |

| 规则 | 内容 |
|---|---|
| 宿主校验 | 只做边界与确认，无法替 Provider 验证服务端上传状态 |
| 凭证归属 | 凭证、预签名 URL、上游 token 留在 Provider 内，业务只返回不透明句柄 |
| origin | 实际上传 origin 必须在 `sdkOrigins`；动态域名不绕过白名单 |
| 失败处理 | 不自动换句柄继续发块；未经上游确认不重复发布；重试与断点策略由音源定义 |
| 账号切换 | 句柄作废，pending 调用取消 |
| 二进制快照 | 宿主异步调用前快照请求；Provider 不得在并发调用间共享或重写全局缓冲 |
| 临时存储 | JS runtime 总量仅 1 MiB，不能把整首歌存进去 |

## 10. 登录与账号

`authenticate` 用固定动作名，具体上游流程由 Provider 实现。只填当前动作需要的字段，不把空字段猜成账号默认值。以下是工作流约定，不是额外开放的 raw endpoint 通道。

| 动作 | 输入与结果 |
|---|---|
| `qr.key` | 获取 key |
| `qr.create` | 用 key 创建二维码 URL |
| `qr.check` | 用 `key` 轮询；终态成功必须返回正式凭证 |
| `qr.scan` | 预检「扫别人」得到的二维码（`key` 或 `extraJson.url`）；如需网页确认，返回 `verifyUrl` 与 `challenge=true` |
| `qr.confirm` | 用户显式二次确认后授权该登录二维码；无直连确认接口时返回 `verifyUrl` 与 `challenge=true` 引导受控网页等待 |
| `qr.cancel` | 取消待授权扫码会话（可选） |
| `login.email` | email / password 及所需 challenge；`md5` 表示密码是否已预哈希 |
| `login.phone` | phone 与 password 或 captcha，按音源支持流程；可选 `countryCode` 为不带 `+` 的 1–4 位数字 |
| `captcha.send` | phone，用于申请验证码；可选 `countryCode` |
| `captcha.image` | 返回 `imageBase64`；需要延续挑战会话时可在 `cookie` 中附带临时凭证 |
| `webview.url` | 获取登录页 URL 与流程状态；支持在 `key`（或 `challenge=true` 时的 `cookie`）中返回 JSON 配置以动态下发 `sessionId`、`cookieUrls`/`cookieDomains`、`cookieKeys`、`requiredCookieKeys`、`completionUrlPrefixes`、`localStorageKeys`、`cookieScript`、`userAgent`、`mode`（零改 wire） |
| `webview.check` | 以 `sessionId` 等流程标识检查登录结果；`hybrid` 模式下宿主可通过 `challengeCookie` 回传捕获到的 Cookie（含 `localStorage`/`scriptResult` 时为 JSON 串）；终态登录成功时返回正式凭证 |
| `verify.url` | 获取验证 URL 与 verifyId 等状态 |
| `verify.check` | 以验证标识检查挑战结果；仅确认挑战通过时不返回正式凭证 |
| `login.anonymous` | 建立匿名会话所需的上游身份 |
| `logout` | 使用当前会话的凭证执行上游退出；宿主负责本地清除 |

### 凭证与会话

- `context.credential` 是宿主传入的不可变快照。空凭证表示没有已保存的凭证；非空也可能已过期或被撤销。Provider 负责解释格式和验证有效性。宿主账号槽位 `context.accountId` 与 `getCurrentAccount.userId` 的 Provider 内部身份是两种 ID；`getUserPlaylists.id` 使用后者，且可查询指定用户。
- 账号登录或有独立身份的匿名登录完成时，返回 `success=true`、`challenge=false` 和非空的 `cookie`。这里的 `cookie` 是 v1 字段名，内容可为 Provider 自己的凭证格式。宿主先在独立会话调用 `getCurrentAccount`；确认凭证有效并取得用户 ID 后，才保存凭证并替换当前会话。登录音源应同时实现 `auth.actions` 和 `accounts.session`。
- 扫码、验证码发送和安全验证都可能只完成一个步骤。`success` 表示该动作成功；`challenge=true` 表示仍需额外验证。图片验证码中的 `cookie` 只用于当前挑战，由宿主通过后续请求的 `challengeCookie` 回传，不会保存为账号凭证。流程状态通过 `key`、`sessionId` 等显式传递；账号身份必须能在重建后从凭证或上游恢复。
- `getCurrentAccount` 返回 `loggedIn=true` 时，必须提供非空的 Provider 内部 `userId`；昵称和头像可省略，同时可选返回 `accountType`（账号类型 / 会员等级展示文案，非空白且 ≤128 字符，未知或未区分时为 `null`）与 `expiresAtEpochMs`（账号权益/会员到期时间的 Unix 毫秒时间戳，`0..9007199254740991`，未知、长期有效或无会员有效期时为 `null`）。没有登录态时返回 `loggedIn=false`。上游明确拒绝现有凭证时可返回 `loggedIn=false` 或 `Authentication`。连接失败、超时和上游 5xx 应报告相应失败类别，宿主可保留已知账号作为离线显示。不得用 `loggedIn=false` 代替网络失败。
- 凭证和挑战数据不写日志，不隐式加入媒体请求。旧会话的结果不能提交到已切换的音源或账号。v1 没有通用的后台凭证更新动作；`getCurrentAccount` 不写回凭证。

### WebView 登录与 Cookie / localStorage 采集

宿主现已支持受控隔离的 WebView 登录窗口，音源可通过静态 `manifest.webviewLogin`（见 [MANIFEST 第 2.2 节](MANIFEST.md#22-webview-登录规则webviewlogin)）或运行时 `webview.url` 动态下发两种方式接入，均不破坏 `kmp-sdk-v1` wire 协议。

#### 1. 三种工作模式

| 模式 | 流程 | 适用场景 |
|---|---|---|
| `cookie` | 直接打开 `manifest.webviewLogin.loginUrl` → 读取目标域 Cookie / `localStorage` / `cookieScript` → `CookieLogin.normalize` → `getCurrentAccount` 验活后入库 | 官网网页登录后直取 Cookie / token |
| `action` | 调 `webview.url` 拿登录页 URL 与 `sessionId` → 打开窗口 → 并行每 2 秒轮询 `webview.check(sessionId)` 直到终态返回正式凭证（关闭窗口时补做一次终态检查） | OAuth / 扫码跳转 / 服务端轮询换票 |
| `hybrid` | 调 `webview.url` 拿 URL、`sessionId` 与可选动态规则 → 打开窗口 → 捕获结果经 `webview.check(sessionId, challengeCookie)` 回传音源二次换票（若音源返回 `success=true` 且未覆写 `cookie`，直接沿用捕获凭证） | 需要先从网页拿临时票据/Cookie 再由音源换正式凭证 |

#### 2. `webview.url` 动态下发 JSON（零改 wire）

音源可在 `AuthActionResult.key`（或 `challenge=true` 时的 `cookie`）中返回 JSON 对象，动态覆盖 `manifest.webviewLogin` 的对应非空字段；纯文本仍按普通 `sessionId` 处理：

```json
{
  "sessionId": "sess-123",
  "cookieDomains": [".example.com", "music.example.com"],
  "cookieUrls": ["https://api.example.com"],
  "cookieKeys": ["sid", "authToken"],
  "requiredCookieKeys": ["sid", "authToken"],
  "completionUrlPrefixes": ["https://music.example.com/home"],
  "localStorageKeys": ["authToken"],
  "cookieScript": "localStorage.getItem('authToken')",
  "userAgent": "Mozilla/5.0 ...",
  "mode": "hybrid"
}
```

- `cookieDomains` 会自动规范化为 `https://<domain>` 并与 `cookieUrls` 去重合并；
- 动态规则须通过与 `manifest.webviewLogin` 相同的 `https://`、键名与长度校验，校验失败时丢弃动态规则但保留合法 `sessionId`；
- `hybrid` 模式下回传给 `webview.check` 的 `challengeCookie`：仅捕获到 Cookie 时为规范化 `k=v; k=v`；含 `localStorage` 或 `scriptResult` 时为 JSON 对象 `{"cookie":"...","localStorage":{...},"scriptResult":"..."}`。

#### 3. 平台实现与安全边界

| 平台 | 实现方式 | 隔离与提取细节 |
|---|---|---|
| Android | 独立 `WebViewLoginActivity`（系统 `android.webkit.WebView` + `CookieManager`） | 仅放行 `https://` 导航；支持读取 `HttpOnly` Cookie；会话前后清理 Cookie 与 `WebStorage`；顶部显示目标域名与「完成」按钮；仅在页面 origin 命中 `cookieUrls` 时执行 `evaluateJavascript` |
| Desktop（Windows） | 优先拉起 WebView2 Runtime `msedgewebview2.exe` 独立可见 `--app` 窗口（`1100×760`），失败自动顺位回退 `EdgeCore/msedge.exe` → Edge → Chrome | 每次登录独占临时 `--user-data-dir`；经 `Proxy.NO_PROXY` 直连 `127.0.0.1` loopback CDP（极简 Socket WebSocket，无 `java.net.http` / JCEF 新依赖）；支持 `Network.getCookies`（含 `HttpOnly`）、`localStorageKeys` 与 `cookieScript`；结束或取消即终止进程并递归删除临时目录 |
| Desktop（macOS / Linux） | 按优先级探测 Edge / Chrome / Chromium 可见 `--app` 窗口 + loopback CDP | 无可用 Chromium 内核时返回 `Unavailable`，UI 引导「在系统浏览器打开并改用 Cookie 登录」 |

- **透明告知与防串号**：账号页显式展示将被读取的域名、`localStorage` 键名，以及是否运行自定义 `cookieScript`；登录全程绑定 `ProviderBinding(providerId, generation, credentialRevision)`，途中切源或登出立即取消并丢弃迟到结果；凭证不写入日志、异常消息或媒体请求头。
- **授权注入白名单**：`qrAuthorizeUrlPrefixes`（修订 5）仅服务于下方「扫别人授权登录」流程，默认留空，不向未显式声明的网页注入当前已登录会话 Cookie。

### 扫别人授权登录与网页等待（修订 5）

- 宿主提供应用内扫码入口（Android：CameraX + ML Kit bundled 离线模型及相册识图；Desktop：ZXing 图片选择解码与粘贴链接兜底）。
- 扫码后按顺序执行：`QrPayloadRouter` 解析并校验域名 → 调用音源 `qr.scan` 预检 → 弹出二次确认框（展示目标域名与是否临时注入登录态；**未知内容仅展示复制，绝不自动跳转或注入 Cookie**）→ 用户确认后调用 `qr.confirm`。
- 若音源尚未接入直连确认接口（如网易云上游 Node.js API 未封装移动端确认接口），`qr.scan` / `qr.confirm` 返回 `verifyUrl` + `challenge=true`，宿主进入受控「网页等待」容器：
  - **Android**（`AuthorizedWebWaitActivity`）：与普通新账号登录 WebView 严格隔离，仅在目标 URL 命中 `webviewLogin.qrAuthorizeUrlPrefixes`（同源 + 路径边界）时临时注入当前已登录 Cookie，进入/退出即清理 Cookie 与 `WebStorage`。
  - **Desktop**（`DesktopWebViewLogin.launchAuthorizedWait`）：先开 `about:blank`，白名单通过后经 CDP `Network.setCookie` 注入再跳转确认页，关窗即销毁并删除临时目录；若无可用浏览器内核则降级为系统浏览器并显示等待卡片。

### 扫码轮询

优先填写 `status`，`code` 仅作为兼容回退。现有宿主接受以下值；新实现建议使用第一列。等待和已扫码状态都不应携带正式凭证。

| `status` | 兼容值 | 含义 |
|---|---|---|
| 801 | 0 | 等待扫码 |
| 802 | 1 | 已扫码，等待确认 |
| 803 | 2、4 | 确认完成；必须同时满足上面的正式凭证条件 |
| 800 | 3 | 二维码过期 |

| 规则 | 内容 |
|---|---|
| `countryCode` 省略 | 优先使用清单声明的 `defaultCountryCode`（如网易云声明 `"86"`），未声明时沿用界面输入或留空 |
| Native v1 区号 | 通过既有 auth-only `extraJson` 传递，不改变位置 wire 布局 |
| `AccountSession` 扩展字段 | `accountType`（非空白 ≤128 字符）与 `expiresAtEpochMs`（`0..9007199254740991`）追加在消息末尾；未升级的旧 Native v1 二进制在 `avatarUrl` 后结束仍被宿主兼容识别为 `null` |
| JS `close` | 引擎由宿主关闭，不存在可依赖的 `provider.close` 回调；可信 Kotlin 实现应在 `close()` 释放资源 |

账号绑定：`getUserBindings` 只返回 maskedAccount。`bindPhone` 的 countryCode 不带 `+`，新手机号验证码是 captcha；`replacePhone` 还需 oldCaptcha。绑定密码为可选明文输入，哈希由 Provider 负责，与 `AuthActionRequest.md5` 布尔字段、云盘文件 MD5 都不同。

签到、资料更新、关注、收藏、云盘导入 / 匹配、最近播放均为独立能力；支持登录不等于支持所有账号写操作。

## 11. Runtime、错误与交付

| 边界 | 宿主约束 |
|---|---|
| HTTP 方法 | GET / POST / PUT / PATCH / DELETE / HEAD |
| origin | 精确白名单 |
| 明文 HTTP | 只允许 localhost / 127.0.0.1 / ::1，其他须 HTTPS |
| 重定向与凭证 | 不自动跟随重定向，不自动补 Cookie / Authorization |
| 请求 / 响应正文 | 各至多 4 MiB |
| HTTP 超时 | 总 10 秒，连接 5 秒 |
| 临时存储 | 会话隔离，总量 1 MiB；key 非空白、≤256 字符；null 删除 |
| Provider 调用 | 默认 15 秒截止，最多 4 并发 |
| QuickJS | 单会话线程；32 MiB 内存、512 KiB 栈、250 ms 执行预算 |

上游可用 JSON、表单或其他编码，通过 runtime HTTP 正常解析，业务边界仍交付 DTO。JS 音源可通过 `context.crypto` 获取安全随机字节、计算 HMAC-SHA256 或为旧协议计算 MD5。接口与编解码示例见 [密码学与 Base64URL](JS.md#crypto)。

错误类别：Unsupported / NotFound / Authentication / Network / RateLimit / Timeout / InvalidResponse / Runtime。Kotlin 取消原样抛出；宿主不接受旧会话结果；JS 的 `category` 对应这些字符串；未知业务失败不要用空列表掩盖。默认截止与 HTTP 截止分别存在，不能承诺长时间后台任务一直运行。

交付前至少覆盖：

- [ ] 无能力、无数据、无登录
- [ ] 分页末页
- [ ] 重复 ID、带标点 ID
- [ ] 实际音质下降
- [ ] 不同账号隔离
- [ ] 错误与取消
- [ ] 上传：整块确认、错误 offset、句柄失效、去重与发布
- [ ] 一起听：空队列、序列 / 版本、真实上游协调行为

契约夹具证明类型链路，不替代具体音源的上游集成验证。验证按 [GUIDE 第 8 节](GUIDE.md#8-安装与验证) 执行，以保存的 TEST XML 判断失败、错误与跳过；编译成功不等于测试已运行。改 SDK 本身时先改 `schema.mjs` 与 `documentation.mjs`，再生成并跑一致性检查；tag、字段顺序与类型保持兼容，新方法提供 Unsupported 默认。

## 相关

- 契约与边界：[GUIDE](GUIDE.md)
- 操作清单：[SDK_OPERATIONS](SDK_OPERATIONS.md)
- 字段参考：[SDK_TYPES](SDK_TYPES.md)
- JS 差异：[JS](JS.md)
