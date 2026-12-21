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

const FullHomeInner = ({
  caption,
  detail,
}: {
  readonly caption: string;
  readonly detail: string;
}) => {
  const frame = useCurrentFrame();

  return (
    <>
      {/* Real headless Light Mode animated Home screen recording! */}
      <div
        style={{
          position: "absolute",
          left: "50%",
          top: 52,
          width: 1520,
          marginLeft: -760,
          scale: interpolate(frame, [0, 120], [1.0, 1.028], {
            extrapolateLeft: "clamp",
            extrapolateRight: "clamp",
            easing: Easing.bezier(0.25, 0.1, 0.25, 1),
            output: "perceptual-scale",
          }),
        }}
      >
        <CleanFrame theme="light">
          <Video
            name="Real Light Home Recording"
            src={staticFile("clips/home-live.mp4")}
            muted
            style={{ width: "100%", display: "block" }}
          />
        </CleanFrame>
      </div>

      {/* Minimal quiet caption on clean warm paper bottom margin */}
      <div
        style={{
          position: "absolute",
          left: 100,
          right: 100,
          bottom: 24,
          display: "flex",
          alignItems: "baseline",
          justifyContent: "space-between",
          fontFamily: APP_FONT_FAMILY,
          opacity: interpolate(frame, [4, 18], [0, 1], {
            extrapolateLeft: "clamp",
            extrapolateRight: "clamp",
          }),
        }}
      >
        <Interactive.Div
          name="Home caption"
          style={{
            fontSize: 34,
            fontWeight: 700,
            color: "#1B1A1E",
            letterSpacing: "-0.02em",
          }}
        >
          {caption}
        </Interactive.Div>
        <Interactive.Div
          name="Home detail"
          style={{
            fontSize: 24,
            fontWeight: 500,
            color: "#6A666E",
          }}
        >
          {detail}
        </Interactive.Div>
      </div>
    </>
  );
};

export const FullHomeScene = Interactive.create({
  Component: FullHomeInner,
  layout: "absolute-fill",
  schema: {
    ...Interactive.backgroundSchema,
    caption: { type: "string", default: "首页 · 浅色模式", description: "Caption" },
    detail: {
      type: "string",
      default: "每日推荐舞台 · 波浪进度条 · 最近播放",
      description: "Detail",
    },
  },
});
