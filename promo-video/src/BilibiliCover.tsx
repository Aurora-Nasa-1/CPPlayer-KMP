import { AbsoluteFill, Img, staticFile } from "remotion";
import { CleanFrame } from "./components/CleanFrame";
import { APP_FONT_FAMILY } from "./fonts";

export type BilibiliCoverProps = {
  readonly title: string;
  readonly subtitle: string;
  readonly meta: string;
};

export const BilibiliCover: React.FC<BilibiliCoverProps> = ({
  title,
  subtitle,
  meta,
}) => {
  return (
    <AbsoluteFill
      style={{
        backgroundColor: "#F3F2EE",
        fontFamily: APP_FONT_FAMILY,
        overflow: "hidden",
      }}
    >
      {/* Left Clean Editorial Typography on Warm Paper */}
      <div
        style={{
          position: "absolute",
          left: 88,
          top: 0,
          bottom: 0,
          width: 680,
          display: "flex",
          flexDirection: "column",
          justifyContent: "center",
          zIndex: 10,
        }}
      >
        <Img
          src={staticFile("images/logo.png")}
          style={{
            width: 96,
            height: 96,
            borderRadius: 24,
            display: "block",
            marginBottom: 42,
          }}
        />

        <div
          style={{
            fontSize: 122,
            fontWeight: 800,
            color: "#141414",
            letterSpacing: "-0.04em",
            lineHeight: 0.98,
          }}
        >
          {title}
        </div>

        <div
          style={{
            marginTop: 28,
            fontSize: 44,
            fontWeight: 600,
            color: "#363430",
            lineHeight: 1.35,
            whiteSpace: "pre-line",
          }}
        >
          {subtitle}
        </div>

        <div
          style={{
            marginTop: 48,
            paddingTop: 24,
            borderTop: "2px solid #141414",
            width: 620,
            fontSize: 26,
            fontWeight: 500,
            color: "#605D57",
            letterSpacing: "0.02em",
            whiteSpace: "nowrap",
          }}
        >
          {meta}
        </div>
      </div>

      {/* Right Real App Screenshots: Dark Desktop + Crisp Light Mobile */}
      <div
        style={{
          position: "absolute",
          left: 810,
          top: 104,
          width: 1180,
        }}
      >
        <CleanFrame theme="light">
          <Img
            src={staticFile("images/desktop-player.png")}
            style={{ width: "100%", display: "block" }}
          />
        </CleanFrame>
      </div>

      <div
        style={{
          position: "absolute",
          right: 68,
          bottom: 54,
          width: 300,
          height: 546,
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
    </AbsoluteFill>
  );
};
