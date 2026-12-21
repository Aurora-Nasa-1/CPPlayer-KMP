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

const ColdOpenInner = ({
  title,
  note,
}: {
  readonly title: string;
  readonly note: string;
}) => {
  const frame = useCurrentFrame();

  return (
    <>
      {/* Editorial Top Lockup on warm studio paper */}
      <div
        style={{
          position: "absolute",
          top: 86,
          left: 100,
          right: 100,
          display: "flex",
          alignItems: "center",
          justifyContent: "space-between",
          fontFamily: APP_FONT_FAMILY,
          zIndex: 10,
        }}
      >
        <div
          style={{
            display: "flex",
            alignItems: "center",
            gap: 24,
            opacity: interpolate(frame, [0, 12], [0, 1], {
              extrapolateLeft: "clamp",
              extrapolateRight: "clamp",
            }),
            translate: interpolate(frame, [0, 18], ["0px 18px", "0px 0px"], {
              extrapolateLeft: "clamp",
              extrapolateRight: "clamp",
              easing: Easing.bezier(0.22, 1, 0.36, 1),
            }),
          }}
        >
          <Img
            src={staticFile("images/logo.png")}
            style={{
              width: 72,
              height: 72,
              borderRadius: 18,
              display: "block",
            }}
          />
          <Interactive.Div
            name="Title"
            style={{
              fontSize: 82,
              fontWeight: 800,
              color: "#141414",
              letterSpacing: "-0.035em",
              lineHeight: 1,
            }}
          >
            {title}
          </Interactive.Div>
        </div>

        <Interactive.Div
          name="Note"
          style={{
            fontSize: 30,
            fontWeight: 500,
            color: "#575550",
            letterSpacing: "0.01em",
            opacity: interpolate(frame, [8, 22], [0, 1], {
              extrapolateLeft: "clamp",
              extrapolateRight: "clamp",
            }),
          }}
        >
          {note}
        </Interactive.Div>
      </div>

      {/* Hairline divider */}
      <div
        style={{
          position: "absolute",
          top: 196,
          left: 100,
          right: 100,
          height: 1,
          backgroundColor: "rgba(20,20,20,0.12)",
          scale: interpolate(frame, [4, 24], [0, 1], {
            extrapolateLeft: "clamp",
            extrapolateRight: "clamp",
            easing: Easing.bezier(0.22, 1, 0.36, 1),
          }),
          transformOrigin: "left center",
        }}
      />

      {/* Real app window rises cleanly straight up, cropped heroically */}
      <div
        style={{
          position: "absolute",
          left: 100,
          right: 100,
          top: 238,
          zIndex: 5,
          translate: interpolate(frame, [10, 40], ["0px 140px", "0px 0px"], {
            extrapolateLeft: "clamp",
            extrapolateRight: "clamp",
            easing: Easing.bezier(0.16, 1, 0.3, 1),
          }),
          opacity: interpolate(frame, [10, 26], [0, 1], {
            extrapolateLeft: "clamp",
            extrapolateRight: "clamp",
          }),
        }}
      >
        <CleanFrame theme="light">
          <Img
            src={staticFile("images/home-light.png")}
            style={{ width: "100%", display: "block" }}
          />
        </CleanFrame>
      </div>
    </>
  );
};

export const ColdOpenScene = Interactive.create({
  Component: ColdOpenInner,
  layout: "absolute-fill",
  schema: {
    ...Interactive.backgroundSchema,
    title: { type: "string", default: "CPPlayer", description: "Brand" },
    note: {
      type: "string",
      default: "跨平台音乐播放器 · v2.8.0",
      description: "Subtitle",
    },
  },
});
