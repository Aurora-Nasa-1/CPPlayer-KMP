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

const ThemePluginRealInner = ({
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
          top: 64,
          left: 88,
          right: 88,
          display: "flex",
          alignItems: "baseline",
          justifyContent: "space-between",
          fontFamily: APP_FONT_FAMILY,
        }}
      >
        <Interactive.Div
          name="Theme caption"
          style={{
            fontSize: 60,
            fontWeight: 800,
            color: "#141414",
            letterSpacing: "-0.03em",
          }}
        >
          {caption}
        </Interactive.Div>
        <Interactive.Div
          name="Theme detail"
          style={{
            fontSize: 28,
            fontWeight: 500,
            color: "#575550",
          }}
        >
          {detail}
        </Interactive.Div>
      </div>

      {/* Real Settings Nav (Plugin Center, Accounts, External Access, LAN Devices) */}
      <div
        style={{
          position: "absolute",
          left: 88,
          top: 184,
          width: 410,
          translate: interpolate(frame, [0, 24], ["0px 44px", "0px 0px"], {
            extrapolateLeft: "clamp",
            extrapolateRight: "clamp",
            easing: Easing.bezier(0.16, 1, 0.3, 1),
          }),
        }}
      >
        <CleanFrame variant="sheet" theme="light">
          <Img
            src={staticFile("images/panel-settings-nav.png")}
            style={{ width: "100%", display: "block" }}
          />
        </CleanFrame>
      </div>

      {/* Real Appearance & Theme Settings */}
      <div
        style={{
          position: "absolute",
          left: 534,
          top: 184,
          width: 858,
          translate: interpolate(frame, [6, 30], ["0px 52px", "0px 0px"], {
            extrapolateLeft: "clamp",
            extrapolateRight: "clamp",
            easing: Easing.bezier(0.16, 1, 0.3, 1),
          }),
        }}
      >
        <CleanFrame variant="sheet" theme="light">
          <Img
            src={staticFile("images/panel-theme-settings.png")}
            style={{ width: "100%", display: "block" }}
          />
        </CleanFrame>
      </div>

      {/* Clean Right Column Notes */}
      <div
        style={{
          position: "absolute",
          right: 88,
          top: 230,
          width: 390,
          display: "flex",
          flexDirection: "column",
          gap: 36,
          fontFamily: APP_FONT_FAMILY,
          color: "#1B1B19",
          opacity: interpolate(frame, [10, 26], [0, 1], {
            extrapolateLeft: "clamp",
            extrapolateRight: "clamp",
          }),
        }}
      >
        <div>
          <div style={{ fontSize: 32, fontWeight: 700 }}>跟随封面取色</div>
          <div style={{ fontSize: 24, color: "#64615B", marginTop: 8 }}>
            可选浅色、深色或 OLED 纯黑。
          </div>
        </div>
        <div style={{ height: 1, backgroundColor: "rgba(0,0,0,0.1)" }} />
        <div>
          <div style={{ fontSize: 32, fontWeight: 700 }}>插件自由导入</div>
          <div style={{ fontSize: 24, color: "#64615B", marginTop: 8 }}>
            音源与歌词插件统一管理。
          </div>
        </div>
        <div style={{ height: 1, backgroundColor: "rgba(0,0,0,0.1)" }} />
        <div>
          <div style={{ fontSize: 32, fontWeight: 700 }}>外部推流 & 同步</div>
          <div style={{ fontSize: 24, color: "#64615B", marginTop: 8 }}>
            局域网同步，支持推流外部端。
          </div>
        </div>
      </div>
    </>
  );
};

export const ThemePluginRealScene = Interactive.create({
  Component: ThemePluginRealInner,
  layout: "absolute-fill",
  schema: {
    ...Interactive.backgroundSchema,
    caption: {
      type: "string",
      default: "外观与插件",
      description: "Caption",
    },
    detail: {
      type: "string",
      default: "界面按你习惯调，音源按需要装",
      description: "Detail",
    },
  },
});
