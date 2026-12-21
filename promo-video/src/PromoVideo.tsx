import { Audio } from "@remotion/media";
import { AbsoluteFill, staticFile, Track, useVideoConfig } from "remotion";
import "./fonts";
import { AudioRealScene } from "./scenes/AudioRealScene";
import { BeatReelScene } from "./scenes/BeatReelScene";
import { ColdOpenScene } from "./scenes/ColdOpenScene";
import { CrossDeviceScene } from "./scenes/CrossDeviceScene";
import { EndCardScene } from "./scenes/EndCardScene";
import { EqLiveScene } from "./scenes/EqLiveScene";
import { FullHomeScene } from "./scenes/FullHomeScene";
import { FullPlayerScene } from "./scenes/FullPlayerScene";
import { MacroWaveScene } from "./scenes/MacroWaveScene";
import { PlaylistSpreadScene } from "./scenes/PlaylistSpreadScene";
import { PluginHubLiveScene } from "./scenes/PluginHubLiveScene";
import { PreDropMontageScene } from "./scenes/PreDropMontageScene";
import { ThemePluginRealScene } from "./scenes/ThemePluginRealScene";

export const PromoVideo = () => {
  const { fps } = useVideoConfig();

  // Exact beat grid for Atlas - Lane 8.flac (119.7 ~ 120.0 BPM):
  //   1 beat = 0.5s (15 frames @ 30fps)
  //   1 bar  = 2.0s (60 frames @ 30fps)
  //   DROP   = 16.0s (frame 480, bass jumps 0.026 -> 0.329!)
  return (
    <AbsoluteFill style={{ backgroundColor: "#F5F4F1" }}>
      <Track name="Music">
        <Audio
          name="Atlas - Lane 8"
          src={staticFile("audio/atlas-cut.mp3")}
          durationInFrames={56 * fps}
        />
      </Track>

      <Track name="Scenes">
        {/* Intro build: 0–16s (8 bars) */}
        <ColdOpenScene
          name="01 开场"
          from={0}
          durationInFrames={4 * fps}
          title="CPPlayer"
          note="跨平台音乐播放器 · v2.8.0"
          style={{ backgroundColor: "#F5F4F1" }}
        />

        <FullHomeScene
          name="02 首页"
          from={4 * fps}
          durationInFrames={4 * fps}
          caption="首页 · 浅色模式"
          detail="每日推荐舞台 · 波浪进度条 · 最近播放"
          style={{ backgroundColor: "#FBF7FA" }}
        />

        <MacroWaveScene
          name="03 细节"
          from={8 * fps}
          durationInFrames={4 * fps}
          caption="细节"
          detail="Material 3 Expressive 组件"
          style={{ backgroundColor: "#F5F4F1" }}
        />

        <PreDropMontageScene
          name="04 Drop 前快剪"
          from={12 * fps}
          durationInFrames={4 * fps}
          style={{ backgroundColor: "#141216" }}
        />

        {/* DROP at exact frame 480 (16.00s): 16–48s (16 bars) */}
        <FullPlayerScene
          name="05 Drop 逐字歌词"
          from={16 * fps}
          durationInFrames={8 * fps}
          caption="逐字歌词"
          detail="浅蓝流体背景 · 动态波浪进度条 · AMLL / .ttml"
          style={{ backgroundColor: "#E8F0FF" }}
        />

        <EqLiveScene
          name="06 均衡器动图"
          from={24 * fps}
          durationInFrames={4 * fps}
          caption="参数均衡器"
          detail={"平直 · 低音 · 摇滚 · 人声 · 流行\n实时合成频率响应曲线，\n支持自定义预设保存。"}
          style={{ backgroundColor: "#F7F3F7" }}
        />

        <PluginHubLiveScene
          name="07 插件中心"
          from={28 * fps}
          durationInFrames={4 * fps}
          caption="插件中心"
          detail="已安装 · 浏览 · 更新 · 仓库，一处管理音源与歌词"
          style={{ backgroundColor: "#F5F4F1" }}
        />

        <PlaylistSpreadScene
          name="08 歌单"
          from={32 * fps}
          durationInFrames={4 * fps}
          caption="歌单"
          detail={"全部播放、随机、\n歌单内搜索、排序、\n多选、批量下载离线听。"}
          style={{ backgroundColor: "#EFECE6" }}
        />

        <CrossDeviceScene
          name="09 桌面×手机"
          from={36 * fps}
          durationInFrames={6 * fps}
          caption="桌面和手机，同一套设计"
          detail="Windows · macOS · Linux · Android · 局域网接力"
          style={{ backgroundColor: "#E7E9EE" }}
        />

        <AudioRealScene
          name="10 音质与音效"
          from={42 * fps}
          durationInFrames={4 * fps}
          caption="音质与音效"
          detail="截图来自桌面端设置页实际界面"
          style={{ backgroundColor: "#111113" }}
        />

        <ThemePluginRealScene
          name="11 外观与插件"
          from={46 * fps}
          durationInFrames={2 * fps}
          caption="外观与插件"
          detail="界面按你习惯调，音源按需要装"
          style={{ backgroundColor: "#F5F4F1" }}
        />

        {/* Outro beat reel + end card: 48–56s (4 bars) */}
        <BeatReelScene
          name="12 节拍快剪"
          from={48 * fps}
          durationInFrames={3 * fps}
          style={{ backgroundColor: "#141216" }}
        />

        <EndCardScene
          name="13 落版"
          from={51 * fps}
          durationInFrames={5 * fps}
          title="CPPlayer"
          repo="github.com/Aurora-Nasa-1/CPPlayer-KMP"
          group="交流 QQ 群 1095919920 · 不含受版权保护音源，需自行导入插件"
          style={{ backgroundColor: "#F5F4F1" }}
        />
      </Track>
    </AbsoluteFill>
  );
};
