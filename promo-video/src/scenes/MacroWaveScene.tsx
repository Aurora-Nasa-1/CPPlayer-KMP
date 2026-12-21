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

const MacroWaveInner = ({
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
          left: 88,
          top: 96,
          right: 88,
          display: "flex",
          alignItems: "baseline",
          justifyContent: "space-between",
          fontFamily: APP_FONT_FAMILY,
        }}
      >
        <Interactive.Div
          name="Macro caption"
          style={{
            fontSize: 64,
            fontWeight: 800,
            color: "#141414",
            letterSpacing: "-0.03em",
          }}
        >
          {caption}
        </Interactive.Div>
        <Interactive.Div
          name="Macro detail"
          style={{
            fontSize: 30,
            fontWeight: 500,
            color: "#575550",
          }}
        >
          {detail}
        </Interactive.Div>
      </div>

      {/* Wide real hero strip: scalloped cover + daily mix + wavy bar */}
      <div
        style={{
          position: "absolute",
          left: 88,
          right: 88,
          top: 220,
          translate: interpolate(frame, [0, 26], ["0px 36px", "0px 0px"], {
            extrapolateLeft: "clamp",
            extrapolateRight: "clamp",
            easing: Easing.bezier(0.16, 1, 0.3, 1),
          }),
        }}
      >
        <CleanFrame variant="sheet" theme="light">
          <Img
            src={staticFile("images/panel-home-hero.png")}
            style={{ width: "100%", display: "block" }}
          />
        </CleanFrame>
      </div>

      {/* Tactile close-up of the wavy progress bar card */}
      <div
        style={{
          position: "absolute",
          right: 88,
          bottom: 72,
          width: 780,
          translate: interpolate(frame, [10, 38], ["40px 28px", "0px 0px"], {
            extrapolateLeft: "clamp",
            extrapolateRight: "clamp",
            easing: Easing.bezier(0.16, 1, 0.3, 1),
          }),
          opacity: interpolate(frame, [10, 24], [0, 1], {
            extrapolateLeft: "clamp",
            extrapolateRight: "clamp",
          }),
        }}
      >
        <CleanFrame variant="sheet" theme="light">
          <Img
            src={staticFile("images/panel-waveform-card.png")}
            style={{ width: "100%", display: "block" }}
          />
        </CleanFrame>
      </div>

      {/* Quiet left-side editorial note */}
      <div
        style={{
          position: "absolute",
          left: 88,
          bottom: 138,
          width: 820,
          fontFamily: APP_FONT_FAMILY,
          color: "#2B2926",
          fontSize: 34,
          fontWeight: 500,
          lineHeight: 1.5,
          opacity: interpolate(frame, [16, 34], [0, 1], {
            extrapolateLeft: "clamp",
            extrapolateRight: "clamp",
          }),
        }}
      >
        花瓣切角封面，波浪进度条。
        <br />
        点一下就能继续刚才那首。
      </div>
    </>
  );
};

export const MacroWaveScene = Interactive.create({
  Component: MacroWaveInner,
  layout: "absolute-fill",
  schema: {
    ...Interactive.backgroundSchema,
    caption: {
      type: "string",
      default: "细节",
      description: "Caption",
    },
    detail: {
      type: "string",
      default: "Material 3 Expressive 组件",
      description: "Detail",
    },
  },
});
