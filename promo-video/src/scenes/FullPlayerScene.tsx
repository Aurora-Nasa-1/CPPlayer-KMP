import { Video } from "@remotion/media";
import {
  Easing,
  Interactive,
  interpolate,
  staticFile,
  useCurrentFrame,
} from "remotion";
import { APP_FONT_FAMILY } from "../fonts";

const FullPlayerInner = ({
  caption,
  detail,
}: {
  readonly caption: string;
  readonly detail: string;
}) => {
  const frame = useCurrentFrame();
  // Subtle beat-synced kick breathe at 120 BPM (15 frames per beat)
  const beatPhase = (frame % 15) / 15;
  const beatPulse = Math.exp(-beatPhase * 5.5) * 0.01;

  return (
    <>
      {/* TRUE FULL-BLEED REAL ANIMATED WORD-BY-WORD LYRICS (LIGHT MODE)! */}
      <div
        style={{
          position: "absolute",
          inset: 0,
          overflow: "hidden",
        }}
      >
        <Video
          name="Real Word-by-Word Lyrics Recording"
          src={staticFile("clips/lyrics-live.mp4")}
          muted
          objectFit="cover"
          style={{
            position: "absolute",
            inset: 0,
            width: "100%",
            height: "100%",
            objectPosition: "center center",
            scale:
              interpolate(frame, [0, 120, 240], [1.01, 1.04, 1.01], {
                extrapolateLeft: "clamp",
                extrapolateRight: "clamp",
                easing: Easing.bezier(0.25, 0.1, 0.25, 1),
                output: "perceptual-scale",
              }) + beatPulse,
          }}
        />
      </div>

      {/* Whisper-quiet dark ink label bottom-right that fades away cleanly */}
      <div
        style={{
          position: "absolute",
          right: 68,
          bottom: 50,
          textAlign: "right",
          fontFamily: APP_FONT_FAMILY,
          opacity: interpolate(frame, [8, 22, 130, 160], [0, 1, 1, 0], {
            extrapolateLeft: "clamp",
            extrapolateRight: "clamp",
          }),
          translate: interpolate(frame, [8, 24], ["0px 12px", "0px 0px"], {
            extrapolateLeft: "clamp",
            extrapolateRight: "clamp",
            easing: Easing.bezier(0.16, 1, 0.3, 1),
          }),
        }}
      >
        <Interactive.Div
          name="Player caption"
          style={{
            fontSize: 48,
            fontWeight: 700,
            color: "#1B2438",
            letterSpacing: "-0.02em",
            lineHeight: 1.1,
          }}
        >
          {caption}
        </Interactive.Div>
        <Interactive.Div
          name="Player detail"
          style={{
            marginTop: 8,
            fontSize: 25,
            fontWeight: 500,
            color: "rgba(27, 36, 56, 0.68)",
          }}
        >
          {detail}
        </Interactive.Div>
      </div>
    </>
  );
};

export const FullPlayerScene = Interactive.create({
  Component: FullPlayerInner,
  layout: "absolute-fill",
  schema: {
    ...Interactive.backgroundSchema,
    caption: {
      type: "string",
      default: "逐字歌词",
      description: "Caption",
    },
    detail: {
      type: "string",
      default: "浅蓝流体背景 · 动态波浪进度条 · AMLL / .ttml",
      description: "Detail",
    },
  },
});
