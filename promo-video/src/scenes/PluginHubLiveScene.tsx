import {
  Img,
  Interactive,
  Sequence,
  staticFile,
} from "remotion";
import { CleanFrame } from "../components/CleanFrame";
import { APP_FONT_FAMILY } from "../fonts";

const PluginHubLiveInner = ({
  caption,
  detail,
}: {
  readonly caption: string;
  readonly detail: string;
}) => {
  return (
    <>
      <div
        style={{
          position: "absolute",
          top: 66,
          left: 100,
          right: 100,
          display: "flex",
          alignItems: "baseline",
          justifyContent: "space-between",
          fontFamily: APP_FONT_FAMILY,
        }}
      >
        <Interactive.Div
          name="Plugin caption"
          style={{
            fontSize: 62,
            fontWeight: 800,
            color: "#141414",
            letterSpacing: "-0.03em",
          }}
        >
          {caption}
        </Interactive.Div>
        <Interactive.Div
          name="Plugin detail"
          style={{
            fontSize: 28,
            fontWeight: 500,
            color: "#575550",
          }}
        >
          {detail}
        </Interactive.Div>
      </div>

      {/* Beat-synced 4-tab switcher (every 30 frames = 2 beats @ 120 BPM!) */}
      <div
        style={{
          position: "absolute",
          left: "50%",
          top: 178,
          width: 1360,
          marginLeft: -680,
          height: 810,
        }}
      >
        <CleanFrame
          variant="sheet"
          theme="light"
          style={{ width: "100%", height: "100%", backgroundColor: "#FDF7FD" }}
        >
          <Sequence durationInFrames={30}>
            <Img
              src={staticFile("images/plugin-installed.png")}
              style={{
                width: "100%",
                height: "100%",
                objectFit: "cover",
                objectPosition: "top center",
                display: "block",
              }}
            />
          </Sequence>
          <Sequence from={30} durationInFrames={30}>
            <Img
              src={staticFile("images/plugin-discover.png")}
              style={{
                width: "100%",
                height: "100%",
                objectFit: "cover",
                objectPosition: "top center",
                display: "block",
              }}
            />
          </Sequence>
          <Sequence from={60} durationInFrames={30}>
            <Img
              src={staticFile("images/plugin-updates.png")}
              style={{
                width: "100%",
                height: "100%",
                objectFit: "cover",
                objectPosition: "top center",
                display: "block",
              }}
            />
          </Sequence>
          <Sequence from={90} durationInFrames={30}>
            <Img
              src={staticFile("images/plugin-repos.png")}
              style={{
                width: "100%",
                height: "100%",
                objectFit: "cover",
                objectPosition: "top center",
                display: "block",
              }}
            />
          </Sequence>
        </CleanFrame>
      </div>
    </>
  );
};

export const PluginHubLiveScene = Interactive.create({
  Component: PluginHubLiveInner,
  layout: "absolute-fill",
  schema: {
    ...Interactive.backgroundSchema,
    caption: {
      type: "string",
      default: "插件中心",
      description: "Caption",
    },
    detail: {
      type: "string",
      default: "已安装 · 浏览 · 更新 · 仓库，一处管理音源与歌词",
      description: "Detail",
    },
  },
});
