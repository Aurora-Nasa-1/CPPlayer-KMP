import type React from "react";

type CleanFrameProps = {
  readonly children: React.ReactNode;
  readonly variant?: "window" | "phone" | "sheet";
  readonly theme?: "dark" | "light";
  readonly style?: React.CSSProperties;
};

export const CleanFrame: React.FC<CleanFrameProps> = ({
  children,
  variant = "window",
  theme = "dark",
  style,
}) => {
  if (variant === "phone") {
    return (
      <div
        style={{
          position: "relative",
          borderRadius: 42,
          padding: 9,
          backgroundColor: "#1B1B1E",
          boxShadow:
            theme === "light"
              ? "0 34px 70px rgba(0,0,0,0.18), 0 8px 20px rgba(0,0,0,0.08)"
              : "0 36px 80px rgba(0,0,0,0.55)",
          ...style,
        }}
      >
        <div
          style={{
            width: "100%",
            height: "100%",
            borderRadius: 34,
            overflow: "hidden",
            backgroundColor: "#FFFFFF",
          }}
        >
          {children}
        </div>
      </div>
    );
  }

  if (variant === "sheet") {
    return (
      <div
        style={{
          position: "relative",
          borderRadius: 20,
          overflow: "hidden",
          backgroundColor: theme === "light" ? "#FFFFFF" : "#161519",
          border:
            theme === "light"
              ? "1px solid rgba(0,0,0,0.08)"
              : "1px solid rgba(255,255,255,0.08)",
          boxShadow:
            theme === "light"
              ? "0 28px 64px rgba(0,0,0,0.14), 0 4px 14px rgba(0,0,0,0.06)"
              : "0 32px 72px rgba(0,0,0,0.48)",
          ...style,
        }}
      >
        {children}
      </div>
    );
  }

  return (
    <div
      style={{
        position: "relative",
        borderRadius: 16,
        overflow: "hidden",
        backgroundColor: theme === "light" ? "#FFFFFF" : "#141218",
        border:
          theme === "light"
            ? "1px solid rgba(0,0,0,0.1)"
            : "1px solid rgba(255,255,255,0.1)",
        boxShadow:
          theme === "light"
            ? "0 36px 84px rgba(0,0,0,0.16), 0 6px 18px rgba(0,0,0,0.06)"
            : "0 40px 90px rgba(0,0,0,0.52)",
        ...style,
      }}
    >
      {children}
    </div>
  );
};
