import { Composition, Folder, Still } from "remotion";
import { BilibiliCover } from "./BilibiliCover";
import { PromoVideo } from "./PromoVideo";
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

export const RemotionRoot: React.FC = () => {
  return (
    <>
      <Composition
        id="CPPlayer-Promo"
        component={PromoVideo}
        durationInFrames={1680}
        fps={30}
        width={1920}
        height={1080}
      />

      <Still
        id="Bilibili-Cover"
        component={BilibiliCover}
        width={1920}
        height={1080}
        defaultProps={{
          title: "CPPlayer",
          subtitle: "跨平台无损音乐播放器\n界面预览",
          meta: "Windows · macOS · Linux · Android · 开源",
        }}
      />

      <Folder name="Scenes">
        <Composition
          id="01-ColdOpen"
          component={ColdOpenScene}
          durationInFrames={120}
          fps={30}
          width={1920}
          height={1080}
          defaultProps={{
            title: "CPPlayer",
            note: "跨平台音乐播放器 · v2.8.0",
            style: { backgroundColor: "#F5F4F1" },
          }}
        />
        <Composition
          id="02-FullHome"
          component={FullHomeScene}
          durationInFrames={120}
          fps={30}
          width={1920}
          height={1080}
          defaultProps={{
            caption: "首页 · 浅色模式",
            detail: "每日推荐舞台 · 波浪进度条 · 最近播放",
            style: { backgroundColor: "#FBF7FA" },
          }}
        />
        <Composition
          id="03-MacroWave"
          component={MacroWaveScene}
          durationInFrames={120}
          fps={30}
          width={1920}
          height={1080}
          defaultProps={{
            caption: "细节",
            detail: "Material 3 Expressive 组件",
            style: { backgroundColor: "#F5F4F1" },
          }}
        />
        <Composition
          id="04-PreDropMontage"
          component={PreDropMontageScene}
          durationInFrames={120}
          fps={30}
          width={1920}
          height={1080}
          defaultProps={{ style: { backgroundColor: "#141216" } }}
        />
        <Composition
          id="05-FullPlayer"
          component={FullPlayerScene}
          durationInFrames={240}
          fps={30}
          width={1920}
          height={1080}
          defaultProps={{
            caption: "逐字歌词",
            detail: "浅蓝流体背景 · 动态波浪进度条 · AMLL / .ttml",
            style: { backgroundColor: "#E8F0FF" },
          }}
        />
        <Composition
          id="06-EqLive"
          component={EqLiveScene}
          durationInFrames={120}
          fps={30}
          width={1920}
          height={1080}
          defaultProps={{
            caption: "参数均衡器",
            detail: "平直 · 低音 · 摇滚 · 人声 · 流行\n实时合成频率响应曲线，\n支持自定义预设保存。",
            style: { backgroundColor: "#F7F3F7" },
          }}
        />
        <Composition
          id="07-PluginHubLive"
          component={PluginHubLiveScene}
          durationInFrames={120}
          fps={30}
          width={1920}
          height={1080}
          defaultProps={{
            caption: "插件中心",
            detail: "已安装 · 浏览 · 更新 · 仓库，一处管理音源与歌词",
            style: { backgroundColor: "#F5F4F1" },
          }}
        />
        <Composition
          id="08-PlaylistSpread"
          component={PlaylistSpreadScene}
          durationInFrames={120}
          fps={30}
          width={1920}
          height={1080}
          defaultProps={{
            caption: "歌单",
            detail: "全部播放、随机、\n歌单内搜索、排序、\n多选、批量下载离线听。",
            style: { backgroundColor: "#EFECE6" },
          }}
        />
        <Composition
          id="09-CrossDevice"
          component={CrossDeviceScene}
          durationInFrames={180}
          fps={30}
          width={1920}
          height={1080}
          defaultProps={{
            caption: "桌面和手机，同一套设计",
            detail: "Windows · macOS · Linux · Android · 局域网接力",
            style: { backgroundColor: "#E7E9EE" },
          }}
        />
        <Composition
          id="10-AudioReal"
          component={AudioRealScene}
          durationInFrames={120}
          fps={30}
          width={1920}
          height={1080}
          defaultProps={{
            caption: "音质与音效",
            detail: "截图来自桌面端设置页实际界面",
            style: { backgroundColor: "#111113" },
          }}
        />
        <Composition
          id="11-ThemePluginReal"
          component={ThemePluginRealScene}
          durationInFrames={60}
          fps={30}
          width={1920}
          height={1080}
          defaultProps={{
            caption: "外观与插件",
            detail: "界面按你习惯调，音源按需要装",
            style: { backgroundColor: "#F5F4F1" },
          }}
        />
        <Composition
          id="12-BeatReel"
          component={BeatReelScene}
          durationInFrames={90}
          fps={30}
          width={1920}
          height={1080}
          defaultProps={{ style: { backgroundColor: "#141216" } }}
        />
        <Composition
          id="13-EndCard"
          component={EndCardScene}
          durationInFrames={150}
          fps={30}
          width={1920}
          height={1080}
          defaultProps={{
            title: "CPPlayer",
            repo: "github.com/Aurora-Nasa-1/CPPlayer-KMP",
            group: "交流 QQ 群 1095919920 · 不含受版权保护音源，需自行导入插件",
            style: { backgroundColor: "#F5F4F1" },
          }}
        />
      </Folder>
    </>
  );
};
