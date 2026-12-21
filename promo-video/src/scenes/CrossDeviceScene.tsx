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

const CrossDeviceInner = ({
  caption,
  detail,
}: {
  readonly caption: string;
  readonly detail: string;
}) => {
  const frame = useCurrentFrame();

  return (
    <>
      {/* Clean top baseline header on cool neutral studio gray */}
      <div
        style={{
          position: "absolute",
          top: 68,
          left: 88,
          right: 88,
          display: "flex",
          alignItems: "baseline",
          justifyContent: "space-between",
          fontFamily: APP_FONT_FAMILY,
        }}
      >
        <Interactive.Div
          name="Cross caption"
          style={{
            fontSize: 58,
            fontWeight: 800,
            color: "#14161A",
            letterSpacing: "-0.03em",
          }}
        >
          {caption}
        </Interactive.Div>
        <Interactive.Div
          name="Cross detail"
          style={{
            fontSize: 28,
            fontWeight: 500,
            color: "#525866",
          }}
        >
          {detail}
        </Interactive.Div>
      </div>

      {/* Left: Dark Desktop Player */}
      <div
        style={{
          position: "absolute",
          left: 88,
          top: 196,
          width: 1180,
          translate: interpolate(frame, [0, 26], ["-50px 0px", "0px 0px"], {
            extrapolateLeft: "clamp",
            extrapolateRight: "clamp",
            easing: Easing.bezier(0.16, 1, 0.3, 1),
          }),
        }}
      >
        <CleanFrame theme="light">
          <Img
            src={staticFile("images/desktop-player.png")}
            style={{ width: "100%", display: "block" }}
          />
        </CleanFrame>
      </div>

      {/* Right: Crisp Light-Mode Mobile Player — pure light/dark contrast, zero gimmicks */}
      <div
        style={{
          position: "absolute",
          right: 112,
          top: 168,
          width: 452,
          height: 822,
          translate: interpolate(frame, [8, 36], ["0px 60px", "0px 0px"], {
            extrapolateLeft: "clamp",
            extrapolateRight: "clamp",
            easing: Easing.bezier(0.16, 1, 0.3, 1),
          }),
        }}
      >
        <CleanFrame
          variant="phone"
          theme="light"
          style={{ width: "100%", height: "100%" }}
        >
          <Img
            src={staticFile("images/mobile-player.png")}
            style={{
              width: "100%",
              height: "100%",
              objectFit: "cover",
              display: "block",
            }}
          />
        </CleanFrame>
      </div>
    </>
  );
};

export const CrossDeviceScene = Interactive.create({
  Component: CrossDeviceInner,
  layout: "absolute-fill",
  schema: {
    ...Interactive.backgroundSchema,
    caption: {
      type: "string",
      default: "桌面和手机，同一套设计",
      description: "Caption",
    },
    detail: {
      type: "string",
      default: "Windows · macOS · Linux · Android · 局域网接力",
      description: "Detail",
    },
  },
});
