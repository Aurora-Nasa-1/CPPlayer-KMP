import { loadFont } from "@remotion/fonts";
import { continueRender, delayRender, staticFile } from "remotion";

export const APP_FONT_FAMILY =
  '"Google Sans Flex", "MiSans", "PingFang SC", "Microsoft YaHei", system-ui, sans-serif';

let fontsPromise: Promise<void> | null = null;

export const ensureAppFonts = () => {
  if (fontsPromise) {
    return fontsPromise;
  }

  const handle =
    typeof window !== "undefined" ? delayRender("Loading CPPlayer fonts") : null;

  fontsPromise = Promise.all([
    loadFont({
      family: "Google Sans Flex",
      url: staticFile("fonts/google_sans_flex.ttf"),
      weight: "100 900",
      display: "block",
    }),
    loadFont({
      family: "MiSans",
      url: staticFile("fonts/misans_vf.ttf"),
      weight: "100 900",
      display: "block",
    }),
  ])
    .then(() => {
      if (handle !== null) {
        continueRender(handle);
      }
    })
    .catch((err) => {
      console.warn("Font load warning:", err);
      if (handle !== null) {
        continueRender(handle);
      }
    });

  return fontsPromise;
};

if (typeof window !== "undefined") {
  void ensureAppFonts();
}
