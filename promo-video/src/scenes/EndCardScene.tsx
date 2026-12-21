import {
  Easing,
  Img,
  Interactive,
  interpolate,
  staticFile,
  useCurrentFrame,
} from "remotion";
import { APP_FONT_FAMILY } from "../fonts";

const EndCardInner = ({
  title,
  repo,
  group,
}: {
  readonly title: string;
  readonly repo: string;
  readonly group: string;
}) => {
  const frame = useCurrentFrame();

  return (
    <div
      style={{
        position: "absolute",
        inset: 0,
        display: "flex",
        flexDirection: "column",
        alignItems: "center",
        justifyContent: "center",
        fontFamily: APP_FONT_FAMILY,
      }}
    >
      <Img
        src={staticFile("images/logo.png")}
        style={{
          width: 112,
          height: 112,
          borderRadius: 28,
          display: "block",
          scale: interpolate(frame, [0, 20], [0.85, 1], {
            extrapolateLeft: "clamp",
            extrapolateRight: "clamp",
            easing: Easing.bezier(0.16, 1, 0.3, 1),
            output: "perceptual-scale",
          }),
          opacity: interpolate(frame, [0, 12], [0, 1], {
            extrapolateLeft: "clamp",
            extrapolateRight: "clamp",
          }),
        }}
      />

      <Interactive.Div
        name="End title"
        style={{
          marginTop: 32,
          fontSize: 92,
          fontWeight: 800,
          color: "#141414",
          letterSpacing: "-0.035em",
          lineHeight: 1,
          opacity: interpolate(frame, [6, 20], [0, 1], {
            extrapolateLeft: "clamp",
            extrapolateRight: "clamp",
          }),
        }}
      >
        {title}
      </Interactive.Div>

      <div
        style={{
          marginTop: 24,
          fontSize: 30,
          fontWeight: 500,
          color: "#575550",
          letterSpacing: "0.02em",
          opacity: interpolate(frame, [12, 26], [0, 1], {
            extrapolateLeft: "clamp",
            extrapolateRight: "clamp",
          }),
        }}
      >
        Windows · macOS · Linux · Android · Apache 2.0
      </div>

      <div
        style={{
          marginTop: 48,
          height: 1,
          width: 240,
          backgroundColor: "rgba(20,20,20,0.16)",
        }}
      />

      <Interactive.Div
        name="Repo line"
        style={{
          marginTop: 36,
          fontSize: 28,
          fontWeight: 600,
          color: "#141414",
          opacity: interpolate(frame, [16, 32], [0, 1], {
            extrapolateLeft: "clamp",
            extrapolateRight: "clamp",
          }),
        }}
      >
        {repo}
      </Interactive.Div>

      <Interactive.Div
        name="Group line"
        style={{
          marginTop: 14,
          fontSize: 24,
          fontWeight: 400,
          color: "#76736C",
          opacity: interpolate(frame, [20, 36], [0, 1], {
            extrapolateLeft: "clamp",
            extrapolateRight: "clamp",
          }),
        }}
      >
        {group}
      </Interactive.Div>
    </div>
  );
};

export const EndCardScene = Interactive.create({
  Component: EndCardInner,
  layout: "absolute-fill",
  schema: {
    ...Interactive.backgroundSchema,
    title: { type: "string", default: "CPPlayer", description: "Brand" },
    repo: {
      type: "string",
      default: "github.com/Aurora-Nasa-1/CPPlayer-KMP",
      description: "Repository",
    },
    group: {
      type: "string",
      default: "交流 QQ 群 1095919920 · 不含受版权保护音源，需自行导入插件",
      description: "Footnote",
    },
  },
});
