import {
  Img,
  Interactive,
  Sequence,
  staticFile,
} from "remotion";

const BeatReelInner = () => {
  // Rapid 1-beat (15 frames @ 120 BPM) montage right before the clean End Card!
  return (
    <>
      <Sequence durationInFrames={15}>
        <div
          style={{
            position: "absolute",
            inset: 0,
            backgroundColor: "#FBF7FA",
            display: "flex",
            alignItems: "center",
            justifyContent: "center",
          }}
        >
          <Img
            src={staticFile("images/home-light.png")}
            style={{ width: "86%", borderRadius: 16, display: "block" }}
          />
        </div>
      </Sequence>
      <Sequence from={15} durationInFrames={15}>
        <div
          style={{
            position: "absolute",
            inset: 0,
            backgroundColor: "#0A1120",
          }}
        >
          <Img
            src={staticFile("images/desktop-player.png")}
            style={{ width: "100%", height: "100%", objectFit: "cover", display: "block" }}
          />
        </div>
      </Sequence>
      <Sequence from={30} durationInFrames={15}>
        <div
          style={{
            position: "absolute",
            inset: 0,
            backgroundColor: "#F5F4F1",
            display: "flex",
            alignItems: "center",
            justifyContent: "center",
          }}
        >
          <Img
            src={staticFile("images/panel-home-hero.png")}
            style={{ width: "88%", borderRadius: 18, display: "block" }}
          />
        </div>
      </Sequence>
      <Sequence from={45} durationInFrames={15}>
        <div
          style={{
            position: "absolute",
            inset: 0,
            backgroundColor: "#E7E9EE",
            display: "flex",
            alignItems: "center",
            justifyContent: "center",
          }}
        >
          <Img
            src={staticFile("images/mobile-player.png")}
            style={{ height: "86%", borderRadius: 34, display: "block" }}
          />
        </div>
      </Sequence>
      <Sequence from={60} durationInFrames={15}>
        <div
          style={{
            position: "absolute",
            inset: 0,
            backgroundColor: "#111113",
            display: "flex",
            alignItems: "center",
            justifyContent: "center",
          }}
        >
          <Img
            src={staticFile("images/panel-audio-settings.png")}
            style={{ height: "88%", borderRadius: 18, display: "block" }}
          />
        </div>
      </Sequence>
      <Sequence from={75} durationInFrames={15}>
        <div
          style={{
            position: "absolute",
            inset: 0,
            backgroundColor: "#F5F4F1",
            display: "flex",
            alignItems: "center",
            justifyContent: "center",
          }}
        >
          <Img
            src={staticFile("images/plugin-installed.png")}
            style={{ width: "76%", borderRadius: 18, display: "block" }}
          />
        </div>
      </Sequence>
    </>
  );
};

export const BeatReelScene = Interactive.create({
  Component: BeatReelInner,
  layout: "absolute-fill",
  schema: {
    ...Interactive.backgroundSchema,
  },
});
