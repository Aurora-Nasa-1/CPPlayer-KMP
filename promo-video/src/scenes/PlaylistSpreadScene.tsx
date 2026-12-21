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

const PlaylistSpreadInner = ({
  caption,
  detail,
}: {
  readonly caption: string;
  readonly detail: string;
}) => {
  const frame = useCurrentFrame();

  return (
    <>
      {/* Left Swiss Column */}
      <div
        style={{
          position: "absolute",
          left: 88,
          top: 0,
          bottom: 0,
          width: 390,
          display: "flex",
          flexDirection: "column",
          justifyContent: "center",
          fontFamily: APP_FONT_FAMILY,
          opacity: interpolate(frame, [0, 16], [0, 1], {
            extrapolateLeft: "clamp",
            extrapolateRight: "clamp",
          }),
          translate: interpolate(frame, [0, 22], ["0px 20px", "0px 0px"], {
            extrapolateLeft: "clamp",
            extrapolateRight: "clamp",
            easing: Easing.bezier(0.16, 1, 0.3, 1),
          }),
        }}
      >
        <Interactive.Div
          name="Playlist caption"
          style={{
            fontSize: 74,
            fontWeight: 800,
            color: "#141414",
            letterSpacing: "-0.03em",
            lineHeight: 1.08,
          }}
        >
          {caption}
        </Interactive.Div>
        <div
          style={{
            width: 48,
            height: 2,
            backgroundColor: "#141414",
            marginTop: 28,
            marginBottom: 28,
          }}
        />
        <Interactive.Div
          name="Playlist detail"
          style={{
            fontSize: 30,
            fontWeight: 500,
            color: "#4A4844",
            lineHeight: 1.6,
            whiteSpace: "pre-line",
          }}
        >
          {detail}
        </Interactive.Div>
      </div>

      {/* Right Huge Real Playlist Screenshot extending sharply right */}
      <div
        style={{
          position: "absolute",
          left: 510,
          top: 168,
          width: 1470,
          translate: interpolate(frame, [4, 30], ["70px 0px", "0px 0px"], {
            extrapolateLeft: "clamp",
            extrapolateRight: "clamp",
            easing: Easing.bezier(0.16, 1, 0.3, 1),
          }),
        }}
      >
        <CleanFrame theme="light">
          <Img
            src={staticFile("images/desktop-playlist.png")}
            style={{ width: "100%", display: "block" }}
          />
        </CleanFrame>
      </div>
    </>
  );
};

export const PlaylistSpreadScene = Interactive.create({
  Component: PlaylistSpreadInner,
  layout: "absolute-fill",
  schema: {
    ...Interactive.backgroundSchema,
    caption: { type: "string", default: "歌单", description: "Caption" },
    detail: {
      type: "string",
      default: "全部播放、随机、\n歌单内搜索、排序、\n多选、批量下载离线听。",
      description: "Detail",
    },
  },
});
