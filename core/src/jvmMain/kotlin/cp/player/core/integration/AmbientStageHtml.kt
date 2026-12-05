package cp.player.core.integration

/**
 * 无线艺术画框 & OBS 透明舞台的 HTTP 路由路径。
 *
 * 不放进 [IntegrationRoutes]（该对象只承载 `/api/v1/...` 数据契约），
 * 避免影响既有契约测试对接口路径表的校验。
 */
internal const val STAGE_ROUTE_PATH = "/stage"

/**
 * 生成零外部依赖的 `/stage` 网页艺术舞台（HTML + CSS + 原生 JS）。
 *
 * 通过既有的 `/api/v1/events` SSE 实时播放流与 `/api/v1/playback/lyrics` 同步展示
 * 专辑封面、逐字/行级歌词与音频规格；支持 `theme=ambient|vinyl|obs` 与 `align=left|center|right`。
 */
internal fun renderAmbientStageHtml(): String = """<!doctype html>
<html lang="zh-CN">
<head>
<meta charset="utf-8" />
<meta name="viewport" content="width=device-width,initial-scale=1,viewport-fit=cover" />
<title>CPPlayer Stage</title>
<style>
  :root {
    --bg: #0b0d12;
    --fg: #f7f4ee;
    --fg-muted: rgba(247, 244, 238, 0.64);
    --fg-soft: rgba(247, 244, 238, 0.34);
    --accent: #ffbe73;
    --glass: rgba(16, 19, 27, 0.62);
    --glass-border: rgba(255, 255, 255, 0.14);
    --font-sans: -apple-system, BlinkMacSystemFont, "Segoe UI", "PingFang SC", "Hiragino Sans GB", "Microsoft YaHei", sans-serif;
    --font-mono: ui-monospace, SFMono-Regular, Menlo, Consolas, monospace;
  }
  * { box-sizing: border-box; margin: 0; padding: 0; }
  html, body {
    width: 100%;
    height: 100%;
    overflow: hidden;
    background: var(--bg);
    color: var(--fg);
    font-family: var(--font-sans);
    -webkit-font-smoothing: antialiased;
    user-select: none;
  }
  body.theme-obs {
    background: transparent !important;
  }

  /* ---- 流体氛围背景（零 CORS Canvas 读取，纯 CSS 模糊封面层） ---- */
  .backdrop {
    position: fixed;
    inset: -12%;
    z-index: 0;
    pointer-events: none;
    overflow: hidden;
    transition: opacity 0.6s ease;
  }
  body.theme-obs .backdrop { display: none; }
  .backdrop-img {
    position: absolute;
    inset: 0;
    width: 100%;
    height: 100%;
    object-fit: cover;
    filter: blur(84px) saturate(165%) brightness(0.46);
    transform: scale(1.18);
    transition: opacity 0.9s ease, transform 18s ease-in-out;
    opacity: 0;
  }
  .backdrop-img.ready { opacity: 1; }
  .backdrop-glow {
    position: absolute;
    inset: 0;
    background:
      radial-gradient(circle at 22% 24%, rgba(255, 190, 115, 0.18), transparent 52%),
      radial-gradient(circle at 80% 78%, rgba(120, 165, 255, 0.16), transparent 56%),
      linear-gradient(180deg, rgba(8, 10, 15, 0.35) 0%, rgba(8, 10, 15, 0.72) 100%);
  }
  .backdrop-grain {
    position: absolute;
    inset: 0;
    opacity: 0.045;
    background-image: radial-gradient(rgba(255,255,255,0.8) 0.7px, transparent 0.7px);
    background-size: 4px 4px;
  }

  /* ---- 舞台主容器 ---- */
  .stage {
    position: relative;
    z-index: 1;
    width: 100%;
    height: 100%;
  }
  .view { display: none; width: 100%; height: 100%; }
  body.theme-ambient .view-ambient { display: flex; }
  body.theme-vinyl .view-vinyl { display: flex; }
  body.theme-obs .view-obs { display: flex; }

  /* =================================================================
     主题一：流光画框（Ambient）
     ================================================================= */
  .view-ambient {
    padding: clamp(24px, 4.5vw, 64px);
    gap: clamp(24px, 4.5vw, 72px);
    align-items: center;
    justify-content: center;
  }
  .amb-left {
    flex: 0 0 min(40vw, 440px);
    display: flex;
    flex-direction: column;
    gap: 20px;
    min-width: 0;
  }
  .amb-clock-row {
    display: flex;
    align-items: center;
    justify-content: space-between;
    font-family: var(--font-mono);
    font-size: 14px;
    letter-spacing: 0.08em;
    color: var(--fg-muted);
  }
  .badge-pill {
    display: inline-flex;
    align-items: center;
    gap: 6px;
    padding: 4px 10px;
    border-radius: 999px;
    background: rgba(255, 255, 255, 0.09);
    border: 1px solid rgba(255, 255, 255, 0.14);
    font-family: var(--font-mono);
    font-size: 11px;
    letter-spacing: 0.06em;
    color: var(--accent);
    text-transform: uppercase;
  }
  .amb-cover-wrap {
    position: relative;
    width: 100%;
    aspect-ratio: 1 / 1;
    border-radius: 26px;
    overflow: hidden;
    background: rgba(255, 255, 255, 0.06);
    box-shadow: 0 28px 64px rgba(0, 0, 0, 0.52), 0 0 0 1px rgba(255, 255, 255, 0.12);
    transition: transform 0.6s cubic-bezier(0.22, 1, 0.36, 1);
  }
  body.is-paused .amb-cover-wrap {
    transform: scale(0.95);
  }
  .amb-cover-wrap img {
    width: 100%;
    height: 100%;
    object-fit: cover;
    display: block;
  }
  .cover-placeholder {
    position: absolute;
    inset: 0;
    display: flex;
    align-items: center;
    justify-content: center;
    font-size: 44px;
    color: var(--fg-soft);
    background: linear-gradient(135deg, rgba(255,255,255,0.08), rgba(255,255,255,0.02));
  }
  .amb-meta {
    display: flex;
    flex-direction: column;
    gap: 6px;
    min-width: 0;
  }
  .track-title {
    font-size: clamp(22px, 2.6vw, 34px);
    font-weight: 700;
    line-height: 1.2;
    letter-spacing: -0.01em;
    white-space: nowrap;
    overflow: hidden;
    text-overflow: ellipsis;
  }
  .track-artist {
    font-size: clamp(14px, 1.4vw, 18px);
    color: var(--fg-muted);
    white-space: nowrap;
    overflow: hidden;
    text-overflow: ellipsis;
  }
  .progress-wrap {
    display: flex;
    flex-direction: column;
    gap: 8px;
  }
  .progress-track {
    width: 100%;
    height: 5px;
    border-radius: 999px;
    background: rgba(255, 255, 255, 0.14);
    overflow: hidden;
  }
  .progress-fill {
    height: 100%;
    width: 0%;
    border-radius: 999px;
    background: linear-gradient(90deg, rgba(255, 255, 255, 0.85), var(--accent));
    transition: width 0.12s linear;
  }
  .progress-times {
    display: flex;
    justify-content: space-between;
    font-family: var(--font-mono);
    font-size: 12px;
    color: var(--fg-muted);
  }

  .amb-right {
    flex: 1 1 auto;
    height: min(82vh, 760px);
    min-width: 0;
    position: relative;
    overflow: hidden;
    -webkit-mask-image: linear-gradient(180deg, transparent 0%, #000 14%, #000 84%, transparent 100%);
    mask-image: linear-gradient(180deg, transparent 0%, #000 14%, #000 84%, transparent 100%);
  }
  .lyric-scroll {
    position: relative;
    width: 100%;
    height: 100%;
    overflow-y: auto;
    scrollbar-width: none;
    padding: 32vh 8px;
    scroll-behavior: smooth;
  }
  .lyric-scroll::-webkit-scrollbar { display: none; }
  .lyric-line {
    padding: 12px 10px;
    border-radius: 14px;
    transition: transform 0.42s cubic-bezier(0.22, 1, 0.36, 1), opacity 0.36s ease;
    transform-origin: left center;
    opacity: 0.36;
  }
  .lyric-line.near { opacity: 0.58; }
  .lyric-line.active {
    opacity: 1;
    transform: scale(1.03);
  }
  .lyric-main {
    font-size: clamp(22px, 2.5vw, 34px);
    font-weight: 700;
    line-height: 1.38;
    letter-spacing: -0.01em;
    color: var(--fg);
  }
  .lyric-word {
    display: inline;
    color: rgba(255, 255, 255, 0.42);
  }
  .lyric-line.active .lyric-word {
    background-image: linear-gradient(90deg, #ffffff var(--wp, 0%), rgba(255, 255, 255, 0.36) var(--wp, 0%));
    -webkit-background-clip: text;
    background-clip: text;
    color: transparent;
  }
  .lyric-line.past .lyric-word { color: rgba(255, 255, 255, 0.84); }
  .lyric-trans {
    margin-top: 6px;
    font-size: clamp(14px, 1.3vw, 18px);
    font-weight: 400;
    color: var(--fg-muted);
    line-height: 1.4;
  }
  .lyric-empty {
    height: 100%;
    display: flex;
    flex-direction: column;
    align-items: flex-start;
    justify-content: center;
    gap: 10px;
    color: var(--fg-muted);
    font-size: 18px;
  }

  @media (max-width: 860px) {
    .view-ambient {
      flex-direction: column;
      padding: 20px 20px 28px;
      gap: 18px;
      justify-content: flex-start;
    }
    .amb-left {
      flex: 0 0 auto;
      width: 100%;
      max-width: 420px;
      gap: 12px;
    }
    .amb-cover-wrap {
      width: min(52vw, 220px);
      margin: 0 auto;
      border-radius: 20px;
    }
    .amb-meta { text-align: center; }
    .amb-right {
      width: 100%;
      height: auto;
      flex: 1 1 auto;
    }
    .lyric-scroll { padding: 14vh 4px; text-align: center; }
    .lyric-line { transform-origin: center center; }
    .lyric-empty { align-items: center; text-align: center; }
  }

  /* =================================================================
     主题二：黑胶唱机台（Vinyl）
     ================================================================= */
  .view-vinyl {
    padding: clamp(24px, 4.5vw, 60px);
    gap: clamp(28px, 5vw, 72px);
    align-items: center;
    justify-content: center;
  }
  .turntable {
    position: relative;
    flex: 0 0 min(44vw, 460px);
    aspect-ratio: 1 / 1;
    border-radius: 34px;
    background: linear-gradient(145deg, rgba(28, 29, 36, 0.88), rgba(14, 15, 19, 0.94));
    border: 1px solid rgba(255, 255, 255, 0.10);
    box-shadow: 0 32px 72px rgba(0, 0, 0, 0.6);
    display: flex;
    align-items: center;
    justify-content: center;
  }
  .vinyl-disc {
    width: 82%;
    height: 82%;
    border-radius: 50%;
    background:
      radial-gradient(circle, transparent 0 33%, rgba(255,255,255,0.04) 33.5%, transparent 34%),
      repeating-radial-gradient(circle, #141519 0 3px, #1c1d23 3px 5px);
    box-shadow: 0 18px 40px rgba(0, 0, 0, 0.72), inset 0 0 0 2px rgba(255, 255, 255, 0.08);
    position: relative;
    display: flex;
    align-items: center;
    justify-content: center;
    animation: spinDisc 16s linear infinite;
    animation-play-state: paused;
  }
  body.is-playing .vinyl-disc {
    animation-play-state: running;
  }
  @keyframes spinDisc {
    from { transform: rotate(0deg); }
    to { transform: rotate(360deg); }
  }
  .vinyl-sheen {
    position: absolute;
    inset: 0;
    border-radius: 50%;
    background: conic-gradient(
      from 25deg,
      transparent 0deg 55deg,
      rgba(255, 255, 255, 0.12) 85deg,
      transparent 125deg 235deg,
      rgba(255, 255, 255, 0.09) 265deg,
      transparent 305deg 360deg
    );
    pointer-events: none;
  }
  .vinyl-label {
    width: 38%;
    height: 38%;
    border-radius: 50%;
    overflow: hidden;
    position: relative;
    box-shadow: 0 0 0 3px rgba(255, 255, 255, 0.16);
    background: #23252d;
  }
  .vinyl-label img {
    width: 100%;
    height: 100%;
    object-fit: cover;
  }
  .vinyl-spindle {
    position: absolute;
    width: 16px;
    height: 16px;
    border-radius: 50%;
    background: radial-gradient(circle at 35% 35%, #f0ede6, #7a7d86);
    box-shadow: 0 2px 6px rgba(0, 0, 0, 0.65);
  }
  .tonearm {
    position: absolute;
    top: 10%;
    right: 9%;
    width: 12px;
    height: 54%;
    transform-origin: 50% 10%;
    transform: rotate(-32deg);
    transition: transform 0.75s cubic-bezier(0.22, 1, 0.36, 1);
    pointer-events: none;
  }
  body.is-playing .tonearm {
    transform: rotate(-6deg);
  }
  .tonearm-pivot {
    position: absolute;
    top: 0;
    left: 50%;
    width: 34px;
    height: 34px;
    margin-left: -17px;
    border-radius: 50%;
    background: radial-gradient(circle at 35% 35%, #d6d9e0, #555963);
    box-shadow: 0 6px 14px rgba(0, 0, 0, 0.6);
  }
  .tonearm-rod {
    position: absolute;
    top: 16px;
    left: 50%;
    width: 5px;
    height: calc(100% - 24px);
    margin-left: -2.5px;
    border-radius: 3px;
    background: linear-gradient(90deg, #a7acb7, #eef0f5, #7d828e);
  }
  .tonearm-head {
    position: absolute;
    bottom: 0;
    left: 50%;
    width: 18px;
    height: 28px;
    margin-left: -9px;
    border-radius: 4px;
    background: #23262f;
    border: 1px solid rgba(255, 255, 255, 0.25);
  }

  .vinyl-panel {
    flex: 1 1 auto;
    max-width: 560px;
    min-width: 0;
    display: flex;
    flex-direction: column;
    gap: 24px;
  }
  .vu-meters {
    display: grid;
    grid-template-columns: 1fr 1fr;
    gap: 14px;
    padding: 14px 16px;
    border-radius: 16px;
    background: rgba(12, 13, 18, 0.72);
    border: 1px solid rgba(255, 255, 255, 0.10);
  }
  .vu-ch {
    display: flex;
    flex-direction: column;
    gap: 6px;
  }
  .vu-label {
    display: flex;
    justify-content: space-between;
    font-family: var(--font-mono);
    font-size: 11px;
    color: var(--fg-muted);
  }
  .vu-bar-bg {
    height: 8px;
    border-radius: 999px;
    background: rgba(255, 255, 255, 0.08);
    overflow: hidden;
  }
  .vu-bar-fill {
    height: 100%;
    width: 8%;
    border-radius: 999px;
    background: linear-gradient(90deg, #e79e4f, #ffcf70 72%, #ff6b57 100%);
    transition: width 0.14s ease-out;
  }
  .vinyl-lyric-box {
    padding: 20px 22px;
    border-radius: 20px;
    background: rgba(255, 255, 255, 0.05);
    border: 1px solid rgba(255, 255, 255, 0.10);
    display: flex;
    flex-direction: column;
    gap: 8px;
    min-height: 112px;
    justify-content: center;
  }
  .vinyl-lyric-cur {
    font-size: clamp(20px, 2vw, 26px);
    font-weight: 700;
    line-height: 1.38;
  }
  .vinyl-lyric-sub {
    font-size: 14px;
    color: var(--fg-muted);
    line-height: 1.4;
  }

  @media (max-width: 860px) {
    .view-vinyl {
      flex-direction: column;
      padding: 20px;
      gap: 20px;
    }
    .turntable {
      flex: 0 0 auto;
      width: min(72vw, 300px);
    }
    .vinyl-panel { width: 100%; gap: 14px; }
  }

  /* =================================================================
     主题三：OBS 透明悬浮条（OBS）
     ================================================================= */
  .view-obs {
    padding: 24px;
    align-items: flex-end;
    justify-content: flex-start;
  }
  body.align-center .view-obs { justify-content: center; }
  body.align-right .view-obs { justify-content: flex-end; }

  .obs-capsule {
    display: flex;
    align-items: center;
    gap: 16px;
    min-width: 340px;
    max-width: 680px;
    padding: 14px 18px;
    border-radius: 22px;
    background: rgba(14, 17, 24, 0.78);
    backdrop-filter: blur(22px) saturate(150%);
    -webkit-backdrop-filter: blur(22px) saturate(150%);
    border: 1px solid rgba(255, 255, 255, 0.16);
    box-shadow: 0 18px 42px rgba(0, 0, 0, 0.45);
    transition: opacity 0.35s ease, transform 0.35s ease;
  }
  .obs-cover {
    width: 68px;
    height: 68px;
    border-radius: 14px;
    overflow: hidden;
    flex-shrink: 0;
    background: rgba(255, 255, 255, 0.08);
    position: relative;
  }
  .obs-cover img {
    width: 100%;
    height: 100%;
    object-fit: cover;
    display: block;
  }
  .obs-body {
    flex: 1 1 auto;
    min-width: 0;
    display: flex;
    flex-direction: column;
    gap: 5px;
  }
  .obs-top {
    display: flex;
    align-items: center;
    gap: 10px;
  }
  .obs-eq {
    display: inline-flex;
    align-items: flex-end;
    gap: 2.5px;
    height: 14px;
    flex-shrink: 0;
  }
  .obs-eq span {
    width: 3px;
    height: 4px;
    border-radius: 2px;
    background: var(--accent);
    transition: height 0.2s ease;
  }
  body.is-playing .obs-eq span:nth-child(1) { animation: eq1 0.8s ease-in-out infinite; }
  body.is-playing .obs-eq span:nth-child(2) { animation: eq2 0.65s ease-in-out infinite; }
  body.is-playing .obs-eq span:nth-child(3) { animation: eq3 0.9s ease-in-out infinite; }
  body.is-playing .obs-eq span:nth-child(4) { animation: eq4 0.72s ease-in-out infinite; }
  @keyframes eq1 { 0%,100% { height: 4px; } 50% { height: 13px; } }
  @keyframes eq2 { 0%,100% { height: 11px; } 50% { height: 5px; } }
  @keyframes eq3 { 0%,100% { height: 6px; } 50% { height: 14px; } }
  @keyframes eq4 { 0%,100% { height: 12px; } 50% { height: 4px; } }

  .obs-title {
    font-size: 16px;
    font-weight: 700;
    white-space: nowrap;
    overflow: hidden;
    text-overflow: ellipsis;
  }
  .obs-artist {
    font-size: 12px;
    color: var(--fg-muted);
    white-space: nowrap;
    overflow: hidden;
    text-overflow: ellipsis;
  }
  .obs-lyric {
    font-size: 14px;
    font-weight: 600;
    color: #fff3d8;
    white-space: nowrap;
    overflow: hidden;
    text-overflow: ellipsis;
  }
  .obs-lyric-sub {
    font-size: 12px;
    color: var(--fg-muted);
    white-space: nowrap;
    overflow: hidden;
    text-overflow: ellipsis;
  }
  .obs-progress {
    width: 100%;
    height: 3px;
    border-radius: 999px;
    background: rgba(255, 255, 255, 0.14);
    overflow: hidden;
    margin-top: 2px;
  }
  .obs-progress-fill {
    height: 100%;
    width: 0%;
    background: var(--accent);
  }

  /* ---- 悬浮主题切换 HUD（仅 ambient/vinyl 展示，静置自动淡出） ---- */
  .stage-hud {
    position: fixed;
    right: 22px;
    bottom: 22px;
    z-index: 10;
    display: flex;
    align-items: center;
    gap: 6px;
    padding: 6px;
    border-radius: 999px;
    background: rgba(16, 19, 27, 0.72);
    backdrop-filter: blur(16px);
    border: 1px solid rgba(255, 255, 255, 0.15);
    opacity: 0;
    transform: translateY(8px);
    transition: opacity 0.3s ease, transform 0.3s ease;
    pointer-events: none;
  }
  body.hud-visible .stage-hud {
    opacity: 1;
    transform: translateY(0);
    pointer-events: auto;
  }
  body.theme-obs .stage-hud { display: none !important; }
  .hud-btn {
    border: 0;
    background: transparent;
    color: var(--fg-muted);
    font-family: var(--font-sans);
    font-size: 12px;
    font-weight: 600;
    padding: 7px 12px;
    border-radius: 999px;
    cursor: pointer;
    transition: background 0.2s ease, color 0.2s ease;
  }
  .hud-btn:hover { color: var(--fg); background: rgba(255, 255, 255, 0.08); }
  .hud-btn.active { background: var(--accent); color: #15161a; }
</style>
</head>
<body class="theme-ambient">
  <div class="backdrop">
    <img id="backdrop-img" class="backdrop-img" alt="" />
    <div class="backdrop-glow"></div>
    <div class="backdrop-grain"></div>
  </div>

  <main class="stage">
    <!-- Ambient 流光画框 -->
    <section class="view view-ambient">
      <div class="amb-left">
        <div class="amb-clock-row">
          <span id="amb-clock">--:--</span>
          <span id="amb-badge" class="badge-pill">CPPLAYER STAGE</span>
        </div>
        <div class="amb-cover-wrap">
          <div id="amb-placeholder" class="cover-placeholder">♪</div>
          <img id="amb-cover" alt="" style="display:none" />
        </div>
        <div class="amb-meta">
          <div id="amb-title" class="track-title">等待播放</div>
          <div id="amb-artist" class="track-artist">CPPlayer Wireless Frame</div>
        </div>
        <div class="progress-wrap">
          <div class="progress-track"><div id="amb-progress" class="progress-fill"></div></div>
          <div class="progress-times">
            <span id="amb-pos">00:00</span>
            <span id="amb-dur">00:00</span>
          </div>
        </div>
      </div>
      <div class="amb-right">
        <div id="amb-lyrics" class="lyric-scroll">
          <div class="lyric-empty"><span>连接已就绪，在 CPPlayer 中播放任意曲目即可实时同步歌词。</span></div>
        </div>
      </div>
    </section>

    <!-- Vinyl 黑胶唱机台 -->
    <section class="view view-vinyl">
      <div class="turntable">
        <div class="vinyl-disc">
          <div class="vinyl-sheen"></div>
          <div class="vinyl-label">
            <img id="vin-cover" alt="" style="display:none" />
          </div>
          <div class="vinyl-spindle"></div>
        </div>
        <div class="tonearm">
          <div class="tonearm-pivot"></div>
          <div class="tonearm-rod"></div>
          <div class="tonearm-head"></div>
        </div>
      </div>
      <div class="vinyl-panel">
        <div style="display:flex;justify-content:space-between;align-items:center;">
          <span id="vin-badge" class="badge-pill">AUDIOPHILE DECK</span>
          <span id="vin-clock" style="font-family:var(--font-mono);font-size:13px;color:var(--fg-muted);">--:--</span>
        </div>
        <div class="amb-meta">
          <div id="vin-title" class="track-title">等待播放</div>
          <div id="vin-artist" class="track-artist">CPPlayer Turntable Stage</div>
        </div>
        <div class="vu-meters">
          <div class="vu-ch">
            <div class="vu-label"><span>CH L</span><span id="vu-db-l">-∞ dB</span></div>
            <div class="vu-bar-bg"><div id="vu-fill-l" class="vu-bar-fill"></div></div>
          </div>
          <div class="vu-ch">
            <div class="vu-label"><span>CH R</span><span id="vu-db-r">-∞ dB</span></div>
            <div class="vu-bar-bg"><div id="vu-fill-r" class="vu-bar-fill"></div></div>
          </div>
        </div>
        <div class="vinyl-lyric-box">
          <div id="vin-lyric-cur" class="vinyl-lyric-cur">等待歌词同步…</div>
          <div id="vin-lyric-sub" class="vinyl-lyric-sub"></div>
        </div>
        <div class="progress-wrap">
          <div class="progress-track"><div id="vin-progress" class="progress-fill"></div></div>
          <div class="progress-times">
            <span id="vin-pos">00:00</span>
            <span id="vin-dur">00:00</span>
          </div>
        </div>
      </div>
    </section>

    <!-- OBS 透明悬浮条 -->
    <section class="view view-obs">
      <div class="obs-capsule">
        <div class="obs-cover">
          <div id="obs-placeholder" class="cover-placeholder" style="font-size:22px;">♪</div>
          <img id="obs-cover" alt="" style="display:none" />
        </div>
        <div class="obs-body">
          <div class="obs-top">
            <div class="obs-eq"><span></span><span></span><span></span><span></span></div>
            <div id="obs-title" class="obs-title">等待播放</div>
          </div>
          <div id="obs-artist" class="obs-artist">CPPlayer</div>
          <div id="obs-lyric" class="obs-lyric"></div>
          <div id="obs-lyric-sub" class="obs-lyric-sub"></div>
          <div class="obs-progress"><div id="obs-progress" class="obs-progress-fill"></div></div>
        </div>
      </div>
    </section>
  </main>

  <div class="stage-hud" id="stage-hud">
    <button class="hud-btn" data-theme="ambient">流光画框</button>
    <button class="hud-btn" data-theme="vinyl">黑胶唱机</button>
    <button class="hud-btn" data-theme="obs">OBS 透明</button>
    <button class="hud-btn" id="btn-fullscreen">全屏</button>
  </div>

<script>
(function () {
  var params = new URLSearchParams(window.location.search);
  var token = params.get("token") || "";
  var theme = params.get("theme") || "ambient";
  var align = params.get("align") || "left";
  var tokenQuery = token ? ("?token=" + encodeURIComponent(token)) : "";

  var state = {
    isPlaying: false,
    positionMs: 0,
    durationMs: 0,
    anchorTime: performance.now(),
    mediaId: null,
    title: "",
    artist: "",
    album: "",
    coverUrl: "",
    qualityLevel: "",
    lyrics: [],
    activeIdx: -1,
    lyricsReqSeq: 0
  };

  function applyTheme(nextTheme) {
    if (nextTheme !== "ambient" && nextTheme !== "vinyl" && nextTheme !== "obs") nextTheme = "ambient";
    theme = nextTheme;
    document.body.classList.remove("theme-ambient", "theme-vinyl", "theme-obs");
    document.body.classList.add("theme-" + theme);
    var btns = document.querySelectorAll(".hud-btn[data-theme]");
    for (var i = 0; i < btns.length; i++) {
      btns[i].classList.toggle("active", btns[i].getAttribute("data-theme") === theme);
    }
    try {
      var u = new URL(window.location.href);
      u.searchParams.set("theme", theme);
      window.history.replaceState(null, "", u.toString());
    } catch (e) {}
  }

  function applyAlign(a) {
    document.body.classList.remove("align-left", "align-center", "align-right");
    if (a === "center" || a === "right") {
      document.body.classList.add("align-" + a);
    } else {
      document.body.classList.add("align-left");
    }
  }

  applyTheme(theme);
  applyAlign(align);

  // HUD 静置 3 秒自动隐藏
  var hudTimer = null;
  function wakeHud() {
    if (theme === "obs") return;
    document.body.classList.add("hud-visible");
    if (hudTimer) clearTimeout(hudTimer);
    hudTimer = setTimeout(function () {
      document.body.classList.remove("hud-visible");
    }, 3000);
  }
  window.addEventListener("mousemove", wakeHud, { passive: true });
  window.addEventListener("touchstart", wakeHud, { passive: true });

  var themeBtns = document.querySelectorAll(".hud-btn[data-theme]");
  for (var i = 0; i < themeBtns.length; i++) {
    themeBtns[i].addEventListener("click", function () {
      applyTheme(this.getAttribute("data-theme"));
    });
  }
  document.getElementById("btn-fullscreen").addEventListener("click", function () {
    if (!document.fullscreenElement) {
      if (document.documentElement.requestFullscreen) document.documentElement.requestFullscreen();
    } else {
      if (document.exitFullscreen) document.exitFullscreen();
    }
  });

  // 时钟刷新
  function updateClocks() {
    var d = new Date();
    var hh = String(d.getHours()).padStart(2, "0");
    var mm = String(d.getMinutes()).padStart(2, "0");
    var txt = hh + ":" + mm;
    document.getElementById("amb-clock").textContent = txt;
    document.getElementById("vin-clock").textContent = txt;
  }
  updateClocks();
  setInterval(updateClocks, 15000);

  function fmtTime(ms) {
    var sec = Math.max(0, Math.floor((ms || 0) / 1000));
    var m = Math.floor(sec / 60);
    var s = sec % 60;
    return String(m).padStart(2, "0") + ":" + String(s).padStart(2, "0");
  }

  function parseTimeStr(str) {
    if (!str) return 0;
    var s = String(str).trim();
    if (s.endsWith("s")) {
      var val = parseFloat(s.slice(0, -1));
      return isNaN(val) ? 0 : Math.round(val * 1000);
    }
    var parts = s.split(":");
    if (parts.length === 2) {
      return Math.round((parseInt(parts[0], 10) * 60 + parseFloat(parts[1])) * 1000);
    }
    if (parts.length === 3) {
      return Math.round((parseInt(parts[0], 10) * 3600 + parseInt(parts[1], 10) * 60 + parseFloat(parts[2])) * 1000);
    }
    var num = parseFloat(s);
    return isNaN(num) ? 0 : Math.round(num * 1000);
  }

  function parseTtml(xmlStr) {
    if (!xmlStr || !xmlStr.trim()) return [];
    try {
      var doc = new DOMParser().parseFromString(xmlStr, "application/xml");
      if (doc.querySelector("parsererror")) return [];
      var ps = doc.querySelectorAll("body p");
      var result = [];
      for (var i = 0; i < ps.length; i++) {
        var p = ps[i];
        var role = p.getAttribute("ttm:role");
        if (role === "x-bg") continue;
        var begin = parseTimeStr(p.getAttribute("begin"));
        var end = p.getAttribute("end") ? parseTimeStr(p.getAttribute("end")) : (begin + 4000);
        var words = [];
        var plainParts = [];
        var trans = "";
        for (var j = 0; j < p.childNodes.length; j++) {
          var node = p.childNodes[j];
          if (node.nodeType === 3) {
            if (node.textContent) plainParts.push(node.textContent);
          } else if (node.nodeType === 1 && node.tagName.toLowerCase() === "span") {
            var spanRole = node.getAttribute("ttm:role");
            if (spanRole === "x-translation") {
              trans = (node.textContent || "").trim();
            } else if (spanRole === "x-roman" || spanRole === "x-bg") {
              // 略过和声与注音，保留舞台清爽读感
            } else {
              var wText = node.textContent || "";
              var wBegin = node.getAttribute("begin") ? parseTimeStr(node.getAttribute("begin")) : begin;
              var wEnd = node.getAttribute("end") ? parseTimeStr(node.getAttribute("end")) : end;
              words.push({ text: wText, begin: wBegin, end: Math.max(wBegin, wEnd) });
              plainParts.push(wText);
            }
          }
        }
        var text = plainParts.join("").trim();
        if (text) {
          result.push({ time: begin, end: end, text: text, trans: trans, words: words });
        }
      }
      return result;
    } catch (e) {
      return [];
    }
  }

  function parseLrc(lrcStr) {
    if (!lrcStr) return [];
    var rows = lrcStr.split(/\r?\n/);
    var entries = [];
    var tagRe = /\[(\d{1,3}):(\d{2})(?:\.(\d{1,3}))?\]/g;
    for (var i = 0; i < rows.length; i++) {
      var row = rows[i];
      var matches = [];
      var m;
      tagRe.lastIndex = 0;
      while ((m = tagRe.exec(row)) !== null) {
        var min = parseInt(m[1], 10);
        var sec = parseInt(m[2], 10);
        var frac = m[3] || "0";
        var ms = frac.length === 1 ? parseInt(frac, 10) * 100 : (frac.length === 2 ? parseInt(frac, 10) * 10 : parseInt(frac.slice(0, 3), 10));
        matches.push(min * 60000 + sec * 1000 + ms);
      }
      if (!matches.length) continue;
      var text = row.replace(tagRe, "").trim();
      if (!text) continue;
      for (var k = 0; k < matches.length; k++) {
        entries.push({ time: matches[k], end: matches[k] + 4000, text: text, trans: "", words: [] });
      }
    }
    entries.sort(function (a, b) { return a.time - b.time; });
    for (var idx = 0; idx < entries.length - 1; idx++) {
      entries[idx].end = Math.max(entries[idx].time, entries[idx + 1].time);
    }
    return entries;
  }

  function renderLyricsDom() {
    var container = document.getElementById("amb-lyrics");
    container.innerHTML = "";
    state.activeIdx = -1;
    if (!state.lyrics.length) {
      container.innerHTML = '<div class="lyric-empty"><span>暂无同步歌词</span></div>';
      document.getElementById("vin-lyric-cur").textContent = state.title || "纯音乐 / 暂无歌词";
      document.getElementById("vin-lyric-sub").textContent = state.artist || "";
      document.getElementById("obs-lyric").textContent = "";
      document.getElementById("obs-lyric-sub").textContent = "";
      return;
    }
    for (var i = 0; i < state.lyrics.length; i++) {
      var line = state.lyrics[i];
      var el = document.createElement("div");
      el.className = "lyric-line";
      el.setAttribute("data-idx", String(i));
      var main = document.createElement("div");
      main.className = "lyric-main";
      if (line.words && line.words.length) {
        for (var w = 0; w < line.words.length; w++) {
          var span = document.createElement("span");
          span.className = "lyric-word";
          span.textContent = line.words[w].text;
          main.appendChild(span);
        }
      } else {
        main.textContent = line.text;
      }
      el.appendChild(main);
      if (line.trans) {
        var tr = document.createElement("div");
        tr.className = "lyric-trans";
        tr.textContent = line.trans;
        el.appendChild(tr);
      }
      container.appendChild(el);
    }
  }

  function fetchLyricsForCurrent() {
    var seq = ++state.lyricsReqSeq;
    fetch("/api/v1/playback/lyrics" + tokenQuery)
      .then(function (r) { return r.ok ? r.json() : null; })
      .then(function (dto) {
        if (seq !== state.lyricsReqSeq) return;
        if (!dto) {
          state.lyrics = [];
          renderLyricsDom();
          return;
        }
        if (dto.durationMs && dto.durationMs > 0) {
          state.durationMs = dto.durationMs;
        }
        var parsed = parseTtml(dto.ttml);
        if (!parsed.length) parsed = parseLrc(dto.lrc);
        state.lyrics = parsed;
        renderLyricsDom();
      })
      .catch(function () {
        if (seq !== state.lyricsReqSeq) return;
        state.lyrics = [];
        renderLyricsDom();
      });
  }

  function setCover(url) {
    var clean = url || "";
    if (clean === state.coverUrl && clean !== "") return;
    state.coverUrl = clean;
    var bg = document.getElementById("backdrop-img");
    var imgs = [
      document.getElementById("amb-cover"),
      document.getElementById("vin-cover"),
      document.getElementById("obs-cover")
    ];
    var placeholders = [
      document.getElementById("amb-placeholder"),
      document.getElementById("obs-placeholder")
    ];
    if (!clean) {
      bg.classList.remove("ready");
      bg.removeAttribute("src");
      for (var i = 0; i < imgs.length; i++) { imgs[i].style.display = "none"; imgs[i].removeAttribute("src"); }
      for (var j = 0; j < placeholders.length; j++) { placeholders[j].style.display = "flex"; }
      return;
    }
    bg.onload = function () { bg.classList.add("ready"); };
    bg.src = clean;
    for (var i = 0; i < imgs.length; i++) {
      imgs[i].src = clean;
      imgs[i].style.display = "block";
    }
    for (var j = 0; j < placeholders.length; j++) { placeholders[j].style.display = "none"; }
  }

  function applyPlaybackSnapshot(dto) {
    if (!dto) return;
    state.isPlaying = !!dto.isPlaying;
    state.positionMs = dto.positionMs || 0;
    state.anchorTime = performance.now();
    document.body.classList.toggle("is-playing", state.isPlaying);
    document.body.classList.toggle("is-paused", !state.isPlaying);

    var tr = dto.currentTrack;
    var badge = (dto.qualityLevel || "STAGE").toUpperCase();
    document.getElementById("amb-badge").textContent = badge;
    document.getElementById("vin-badge").textContent = badge;

    if (!tr) {
      state.mediaId = null;
      state.durationMs = 0;
      state.title = "等待播放";
      state.artist = "CPPlayer Stage";
      state.lyrics = [];
      setCover("");
      renderLyricsDom();
    } else {
      var changed = tr.mediaId !== state.mediaId;
      state.mediaId = tr.mediaId;
      state.durationMs = tr.durationMs || state.durationMs || 0;
      state.title = tr.name || "未知曲目";
      state.artist = tr.artist + (tr.album ? (" · " + tr.album) : "");
      setCover(tr.coverUrl || "");
      if (changed) {
        state.lyrics = [];
        renderLyricsDom();
        fetchLyricsForCurrent();
      }
    }

    document.getElementById("amb-title").textContent = state.title;
    document.getElementById("amb-artist").textContent = state.artist;
    document.getElementById("vin-title").textContent = state.title;
    document.getElementById("vin-artist").textContent = state.artist;
    document.getElementById("obs-title").textContent = state.title;
    document.getElementById("obs-artist").textContent = state.artist;
    document.title = state.title ? (state.title + " · CPPlayer Stage") : "CPPlayer Stage";
  }

  function updateProgressAndLyrics(nowMs) {
    var pos = state.positionMs;
    if (state.isPlaying) {
      pos += (nowMs - state.anchorTime);
    }
    if (state.durationMs > 0) pos = Math.min(pos, state.durationMs);
    pos = Math.max(0, pos);

    var ratio = state.durationMs > 0 ? Math.min(100, (pos / state.durationMs) * 100) : 0;
    var pct = ratio.toFixed(2) + "%";
    document.getElementById("amb-progress").style.width = pct;
    document.getElementById("vin-progress").style.width = pct;
    document.getElementById("obs-progress").style.width = pct;

    var posTxt = fmtTime(pos);
    var durTxt = fmtTime(state.durationMs);
    document.getElementById("amb-pos").textContent = posTxt;
    document.getElementById("amb-dur").textContent = durTxt;
    document.getElementById("vin-pos").textContent = posTxt;
    document.getElementById("vin-dur").textContent = durTxt;

    // 模拟双声道 VU 律动（无音频 PCM 暴露，随播放态柔和呼吸）
    if (state.isPlaying) {
      var t = nowMs * 0.004;
      var l = 48 + Math.sin(t * 2.1) * 20 + Math.cos(t * 5.3) * 14;
      var r = 46 + Math.cos(t * 1.9 + 0.7) * 20 + Math.sin(t * 4.8) * 14;
      l = Math.max(12, Math.min(94, l));
      r = Math.max(12, Math.min(94, r));
      document.getElementById("vu-fill-l").style.width = l.toFixed(1) + "%";
      document.getElementById("vu-fill-r").style.width = r.toFixed(1) + "%";
      document.getElementById("vu-db-l").textContent = (-(100 - l) * 0.35).toFixed(1) + " dB";
      document.getElementById("vu-db-r").textContent = (-(100 - r) * 0.35).toFixed(1) + " dB";
    } else {
      document.getElementById("vu-fill-l").style.width = "4%";
      document.getElementById("vu-fill-r").style.width = "4%";
      document.getElementById("vu-db-l").textContent = "-∞ dB";
      document.getElementById("vu-db-r").textContent = "-∞ dB";
    }

    if (!state.lyrics.length) return;

    var idx = -1;
    for (var i = 0; i < state.lyrics.length; i++) {
      if (state.lyrics[i].time <= pos) idx = i; else break;
    }

    var container = document.getElementById("amb-lyrics");
    var nodes = container.children;
    if (idx !== state.activeIdx) {
      state.activeIdx = idx;
      for (var j = 0; j < nodes.length; j++) {
        var el = nodes[j];
        el.classList.toggle("active", j === idx);
        el.classList.toggle("past", j < idx);
        el.classList.toggle("near", Math.abs(j - idx) === 1);
      }
      if (idx >= 0 && nodes[idx]) {
        var target = nodes[idx];
        var scrollTop = target.offsetTop - container.clientHeight * 0.38 + target.clientHeight * 0.5;
        container.scrollTo({ top: Math.max(0, scrollTop), behavior: "smooth" });
      }
      var curLine = idx >= 0 ? state.lyrics[idx] : null;
      var nextLine = (idx >= 0 && idx + 1 < state.lyrics.length) ? state.lyrics[idx + 1] : null;
      document.getElementById("vin-lyric-cur").textContent = curLine ? curLine.text : (state.lyrics[0] ? state.lyrics[0].text : "");
      document.getElementById("vin-lyric-sub").textContent = curLine && curLine.trans ? curLine.trans : (nextLine ? nextLine.text : "");
      document.getElementById("obs-lyric").textContent = curLine ? curLine.text : "";
      document.getElementById("obs-lyric-sub").textContent = curLine && curLine.trans ? curLine.trans : "";
    }

    // 逐字进度渲染
    if (idx >= 0 && nodes[idx] && state.lyrics[idx].words.length) {
      var words = state.lyrics[idx].words;
      var wordSpans = nodes[idx].querySelectorAll(".lyric-word");
      for (var w = 0; w < words.length && w < wordSpans.length; w++) {
        var wd = words[w];
        var wp = 0;
        if (pos >= wd.end) wp = 100;
        else if (pos > wd.begin && wd.end > wd.begin) wp = ((pos - wd.begin) / (wd.end - wd.begin)) * 100;
        wordSpans[w].style.setProperty("--wp", wp.toFixed(1) + "%");
      }
    }
  }

  function tick(now) {
    updateProgressAndLyrics(now);
    window.requestAnimationFrame(tick);
  }
  window.requestAnimationFrame(tick);

  // 首次拉取快照兜底 + SSE 长连接订阅
  fetch("/api/v1/playback" + tokenQuery)
    .then(function (r) { return r.ok ? r.json() : null; })
    .then(function (dto) { if (dto) applyPlaybackSnapshot(dto); })
    .catch(function () {});

  var retryMs = 1500;
  function connectSse() {
    var es = new EventSource("/api/v1/events" + tokenQuery);
    es.addEventListener("playback", function (ev) {
      retryMs = 1500;
      try {
        applyPlaybackSnapshot(JSON.parse(ev.data));
      } catch (e) {}
    });
    es.onerror = function () {
      es.close();
      setTimeout(connectSse, retryMs);
      retryMs = Math.min(10000, Math.round(retryMs * 1.5));
    };
  }
  connectSse();
})();
</script>
</body>
</html>
"""
