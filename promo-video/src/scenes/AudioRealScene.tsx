import {
  Easing,
  Img,
  Interactive,
  interpolate,
  staticFile,
  useCurrentFrame,
} from "remotion";
import { CleanFrame } from "../components/CleanFrame";
import { APP_FONT_FAMILY } from "../fonts";

const AudioRealInner = ({
  caption,
  detail,
}: {
  readonly caption: string;
  readonly detail: string;
}) => {
  const frame = useCurrentFrame();

  return (
    <>
      {/* Left plain editorial spec list — zero glowing pills, zero fake equalizer! */}
      <div
        style={{
          position: "absolute",
          left: 100,
          top: 0,
          bottom: 0,
          width: 720,
          display: "flex",
          flexDirection: "column",
          justifyContent: "center",
          fontFamily: APP_FONT_FAMILY,
        }}
      >
        <Interactive.Div
          name="Audio caption"
          style={{
            fontSize: 82,
            fontWeight: 800,
            color: "#F5F5F7",
            letterSpacing: "-0.03em",
            lineHeight: 1.06,
            opacity: interpolate(frame, [0, 14], [0, 1], {
              extrapolateLeft: "clamp",
              extrapolateRight: "clamp",
            }),
          }}
        >
          {caption}
        </Interactive.Div>

        <div
          style={{
            marginTop: 52,
            display: "flex",
            flexDirection: "column",
            gap: 26,
            opacity: interpolate(frame, [6, 22], [0, 1], {
              extrapolateLeft: "clamp",
              extrapolateRight: "clamp",
            }),
            translate: interpolate(frame, [6, 26], ["0px 18px", "0px 0px"], {
              extrapolateLeft: "clamp",
              extrapolateRight: "clamp",
              easing: Easing.bezier(0.16, 1, 0.3, 1),
            }),
          }}
        >
          <div style={{ fontSize: 38, fontWeight: 600, color: "#E4E4E9" }}>
            WASAPI 独占 · Bit-Perfect
          </div>
          <div style={{ fontSize: 38, fontWeight: 600, color: "#E4E4E9" }}>
            DSD64 / 128 软解
          </div>
          <div style={{ fontSize: 38, fontWeight: 600, color: "#E4E4E9" }}>
            参数均衡器 (PEQ) 与音效预设
          </div>
          <div style={{ fontSize: 38, fontWeight: 600, color: "#A1A1AA" }}>
            无损缓存 · 淡入淡出 · 响度均衡
          </div>
        </div>

        <Interactive.Div
          name="Audio detail"
          style={{
            marginTop: 52,
            paddingTop: 24,
            borderTop: "1px solid rgba(255,255,255,0.14)",
            fontSize: 24,
            color: "#8A8A93",
            opacity: interpolate(frame, [14, 30], [0, 1], {
              extrapolateLeft: "clamp",
              extrapolateRight: "clamp",
            }),
          }}
        >
          {detail}
        </Interactive.Div>
      </div>

      {/* Right: Real Audio Settings UI Panel */}
      <div
        style={{
          position: "absolute",
          right: 100,
          top: 96,
          width: 850,
          translate: interpolate(frame, [0, 26], ["0px 48px", "0px 0px"], {
            extrapolateLeft: "clamp",
            extrapolateRight: "clamp",
            easing: Easing.bezier(0.16, 1, 0.3, 1),
          }),
        }}
      >
        <CleanFrame variant="sheet" theme="dark">
          <Img
            src={staticFile("images/panel-audio-settings.png")}
            style={{ width: "100%", display: "block" }}
          />
        </CleanFrame>
      </div>
    </>
  );
};

export const AudioRealScene = Interactive.create({
  Component: AudioRealInner,
  layout: "absolute-fill",
  schema: {
    ...Interactive.backgroundSchema,
    caption: { type: "string", default: "音质与音效", description: "Caption" },
    detail: {
      type: "string",
      default: "截图来自桌面端设置页实际界面",
      description: "Footnote",
    },
  },
});
