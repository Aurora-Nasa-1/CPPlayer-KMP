import {
  Img,
  Interactive,
  Sequence,
  staticFile,
  useCurrentFrame,
} from "remotion";
import { CleanFrame } from "../components/CleanFrame";
import { APP_FONT_FAMILY } from "../fonts";

const PreDropMontageInner = () => {
  const frame = useCurrentFrame();
  // Hard beat-synced flashes every 30f (2 beats @ 120 BPM) leading directly into frame 480 drop!
  return (
    <>
      <Sequence durationInFrames={30}>
        <div
          style={{
            position: "absolute",
            inset: 0,
            backgroundColor: "#141216",
            display: "flex",
            alignItems: "center",
            justifyContent: "center",
            padding: 80,
          }}
        >
          <CleanFrame style={{ width: 1480 }}>
            <Img
              src={staticFile("images/desktop-playlist.png")}
              style={{ width: "100%", display: "block" }}
            />
          </CleanFrame>
        </div>
      </Sequence>

      <Sequence from={30} durationInFrames={30}>
        <div
          style={{
            position: "absolute",
            inset: 0,
            backgroundColor: "#E7E9EE",
            display: "flex",
            alignItems: "center",
            justifyContent: "center",
            gap: 80,
          }}
        >
          <div
            style={{
              fontFamily: APP_FONT_FAMILY,
              fontSize: 88,
              fontWeight: 800,
              color: "#14161A",
              letterSpacing: "-0.04em",
            }}
          >
            桌面 · 移动
          </div>
          <CleanFrame
            variant="phone"
            theme="light"
            style={{ width: 420, height: 760 }}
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
      </Sequence>

      <Sequence from={60} durationInFrames={30}>
        <div
          style={{
            position: "absolute",
            inset: 0,
            backgroundColor: "#111113",
            display: "flex",
            alignItems: "center",
            justifyContent: "center",
            gap: 72,
          }}
        >
          <CleanFrame variant="sheet" style={{ width: 840 }}>
            <Img
              src={staticFile("images/panel-audio-settings.png")}
              style={{ width: "100%", display: "block" }}
            />
          </CleanFrame>
          <div
            style={{
              fontFamily: APP_FONT_FAMILY,
              fontSize: 78,
              fontWeight: 800,
              color: "#F5F5F7",
              letterSpacing: "-0.03em",
              lineHeight: 1.12,
            }}
          >
            WASAPI 独占
            <br />
            DSD · PEQ
          </div>
        </div>
      </Sequence>

      <Sequence from={90} durationInFrames={30}>
        <div
          style={{
            position: "absolute",
            inset: 0,
            backgroundColor: "#F5F4F1",
            display: "flex",
            alignItems: "center",
            justifyContent: "center",
            overflow: "hidden",
          }}
        >
          <div
            style={{
              fontFamily: APP_FONT_FAMILY,
              fontSize: 168,
              fontWeight: 900,
              color: "#141414",
              letterSpacing: "-0.045em",
              scale: 1 + (frame - 90) * 0.004,
            }}
          >
            PLAY.
          </div>
        </div>
      </Sequence>
    </>
  );
};

export const PreDropMontageScene = Interactive.create({
  Component: PreDropMontageInner,
  layout: "absolute-fill",
  schema: {
    ...Interactive.backgroundSchema,
  },
});
