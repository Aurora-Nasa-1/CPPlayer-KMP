import { Video } from "@remotion/media";
import {
  Easing,
  Interactive,
  interpolate,
  staticFile,
  useCurrentFrame,
} from "remotion";
import { CleanFrame } from "../components/CleanFrame";
import { APP_FONT_FAMILY } from "../fonts";

const EqLiveInner = ({
  caption,
  detail,
}: {
  readonly caption: string;
  readonly detail: string;
}) => {
  const frame = useCurrentFrame();

  return (
    <>
      <div
        style={{
          position: "absolute",
          left: 100,
          top: 0,
          bottom: 0,
          width: 660,
          display: "flex",
          flexDirection: "column",
          justifyContent: "center",
          fontFamily: APP_FONT_FAMILY,
        }}
      >
        <Interactive.Div
          name="EQ caption"
          style={{
            fontSize: 78,
            fontWeight: 800,
            color: "#161419",
            letterSpacing: "-0.03em",
            lineHeight: 1.08,
            opacity: interpolate(frame, [0, 12], [0, 1], {
              extrapolateLeft: "clamp",
              extrapolateRight: "clamp",
            }),
          }}
        >
          {caption}
        </Interactive.Div>
        <div
          style={{
            width: 52,
            height: 2,
            backgroundColor: "rgba(22,20,25,0.22)",
            marginTop: 28,
            marginBottom: 28,
          }}
        />
        <Interactive.Div
          name="EQ detail"
          style={{
            fontSize: 32,
            fontWeight: 500,
            color: "#57535D",
            lineHeight: 1.55,
            whiteSpace: "pre-line",
          }}
        >
          {detail}
        </Interactive.Div>
      </div>

      {/* Real headless Compose 30fps animated EQ recording! */}
      <div
        style={{
          position: "absolute",
          right: 92,
          top: 120,
          width: 1020,
          translate: interpolate(frame, [0, 20], ["0px 30px", "0px 0px"], {
            extrapolateLeft: "clamp",
            extrapolateRight: "clamp",
            easing: Easing.bezier(0.16, 1, 0.3, 1),
          }),
        }}
      >
        <CleanFrame variant="sheet" theme="light">
          <Video
            name="Real EQ Recording"
            src={staticFile("clips/eq-live.mp4")}
            muted
            style={{ width: "100%", display: "block" }}
          />
        </CleanFrame>
      </div>
    </>
  );
};

export const EqLiveScene = Interactive.create({
  Component: EqLiveInner,
  layout: "absolute-fill",
  schema: {
    ...Interactive.backgroundSchema,
    caption: {
      type: "string",
      default: "参数均衡器",
      description: "Caption",
    },
    detail: {
      type: "string",
      default: "平直 · 低音 · 摇滚 · 人声 · 流行\n实时合成频率响应曲线，\n支持自定义预设保存。",
      description: "Detail",
    },
  },
});
