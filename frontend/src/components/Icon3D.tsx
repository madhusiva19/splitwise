"use client";

import { useEffect, useRef } from "react";

export type Icon3DName = "coin" | "receipt" | "bell" | "pie" | "shield" | "undo" | "repeat" | "clock";

// Body colours are fixed, since these are illustrations: they read on both the light and dark
// surfaces and on the purple active tab (none of them is the primary purple).
const COLORS: Record<Icon3DName, string> = {
  coin: "#e9a50c",
  receipt: "#3f86f2",
  bell: "#e0620f",
  pie: "#12a06a",
  shield: "#d03a3a",
  undo: "#e0479e",
  repeat: "#1fa7b8",
  clock: "#ff7a59",
};

interface Icon3DProps {
  name: Icon3DName;
  /** Width and height in px. */
  size?: number;
  /** A slow floating motion while at rest (use for big, decorative placements, not for small controls). */
  idle?: boolean;
  className?: string;
}

// An icon with real depth: the artwork is stacked in thin layers (dark at the back, bright in
// front), tilts toward the pointer, and does one small move when the button or link it sits in
// is hovered or focused. The artwork itself lives in <Icon3DDefs /> (rendered once, in the layout).
// Purely decorative: it is hidden from assistive tech, so the control around it needs its own label.
export default function Icon3D({ name, size = 28, idle = false, className }: Icon3DProps) {
  const ref = useRef<HTMLSpanElement>(null);

  useEffect(() => {
    const el = ref.current;
    if (!el) return;
    const rot = el.querySelector<HTMLElement>(".ico3d-rot");
    const host = el.closest<HTMLElement>("button, a, [data-ico-host]") ?? el;
    if (!rot) return;
    const reduced = window.matchMedia("(prefers-reduced-motion: reduce)");

    function onMove(e: PointerEvent) {
      if (reduced.matches) return;
      const r = el!.getBoundingClientRect();
      const x = (e.clientX - (r.left + r.width / 2)) / Math.max(r.width, 60);
      const y = (e.clientY - (r.top + r.height / 2)) / Math.max(r.height, 60);
      rot!.style.setProperty("--ry", `${Math.max(-1, Math.min(1, x * 2)) * 26}deg`);
      rot!.style.setProperty("--rx", `${Math.max(-1, Math.min(1, y * 2)) * -22}deg`);
    }
    function reset() {
      rot!.style.removeProperty("--rx");
      rot!.style.removeProperty("--ry");
    }
    const hot = () => el!.setAttribute("data-hot", "");
    const cool = () => {
      el!.removeAttribute("data-hot");
      reset();
    };

    host.addEventListener("pointermove", onMove);
    host.addEventListener("pointerenter", hot);
    host.addEventListener("pointerleave", cool);
    host.addEventListener("focusin", hot);
    host.addEventListener("focusout", cool);
    return () => {
      host.removeEventListener("pointermove", onMove);
      host.removeEventListener("pointerenter", hot);
      host.removeEventListener("pointerleave", cool);
      host.removeEventListener("focusin", hot);
      host.removeEventListener("focusout", cool);
    };
  }, []);

  const depth = size < 40 ? 4 : 8;
  const step = Math.max(0.5, size * 0.017);
  const half = (depth * step) / 2;
  const color = COLORS[name];

  const layers = [];
  for (let i = 0; i < depth; i++) {
    const t = i / (depth - 1); // 0 = back, 1 = front
    layers.push(
      <svg
        key={i}
        className="ico3d-layer"
        viewBox="0 0 100 100"
        focusable="false"
        style={{
          color: `color-mix(in srgb, ${color} ${Math.round(45 + 55 * t)}%, #000)`,
          transform: `translateZ(${(i * step - half).toFixed(2)}px)`,
        }}
      >
        <use href={`#i3-${name}-b`} />
      </svg>
    );
  }

  return (
    <span ref={ref} className={`ico3d ${className ?? ""}`} style={{ width: size, height: size }} aria-hidden="true">
      <span className="ico3d-rot">
        <span className={`ico3d-anim ${idle ? "ico3d-idle" : ""}`} data-icon={name} style={{ width: size, height: size }}>
          {layers}
          <svg
            className="ico3d-layer"
            viewBox="0 0 100 100"
            focusable="false"
            style={{ color: "#fff", transform: `translateZ(${(half + 0.6).toFixed(2)}px)` }}
          >
            <use href={`#i3-${name}-f`} />
          </svg>
        </span>
      </span>
    </span>
  );
}

// The artwork: a solid body (extruded into the layers) and a face drawn only on the front layer.
export function Icon3DDefs() {
  return (
    <svg width="0" height="0" style={{ position: "absolute" }} aria-hidden="true" focusable="false">
      <defs>
        <symbol id="i3-coin-b" viewBox="0 0 100 100"><circle cx="50" cy="50" r="44" fill="currentColor" /></symbol>
        <symbol id="i3-coin-f" viewBox="0 0 100 100">
          <circle cx="50" cy="50" r="34" fill="none" stroke="currentColor" strokeWidth="5" opacity=".7" />
          <path d="M50 28v44M40 40c0-6 20-6 20 0s-20 8-20 14 20 6 20 0" fill="none" stroke="currentColor" strokeWidth="6" strokeLinecap="round" />
        </symbol>

        <symbol id="i3-receipt-b" viewBox="0 0 100 100">
          <path d="M22 8h56a4 4 0 0 1 4 4v80l-8-6-7 6-7-6-7 6-7-6-7 6-7-6-8 6V12a4 4 0 0 1 4-4z" fill="currentColor" />
        </symbol>
        <symbol id="i3-receipt-f" viewBox="0 0 100 100">
          <path d="M34 28h32M34 42h32M34 56h20" stroke="currentColor" strokeWidth="5" strokeLinecap="round" opacity=".9" />
        </symbol>

        <symbol id="i3-bell-b" viewBox="0 0 100 100">
          <path d="M50 10c-16 0-26 12-26 28 0 22-10 28-10 28h72s-10-6-10-28c0-16-10-28-26-28z" fill="currentColor" />
          <path d="M41 74a9 9 0 0 0 18 0z" fill="currentColor" />
        </symbol>
        <symbol id="i3-bell-f" viewBox="0 0 100 100">
          <path d="M36 38c0-8 6-14 14-14" fill="none" stroke="currentColor" strokeWidth="5" strokeLinecap="round" opacity=".8" />
        </symbol>

        <symbol id="i3-pie-b" viewBox="0 0 100 100"><circle cx="50" cy="50" r="42" fill="currentColor" /></symbol>
        <symbol id="i3-pie-f" viewBox="0 0 100 100">
          <path d="M50 50V8a42 42 0 0 1 36 62z" fill="currentColor" opacity=".55" />
          <path d="M50 50V8M50 50l36 20" stroke="currentColor" strokeWidth="4" strokeLinecap="round" />
        </symbol>

        <symbol id="i3-shield-b" viewBox="0 0 100 100">
          <path d="M50 6l36 12v28c0 24-16 40-36 48C30 86 14 70 14 46V18z" fill="currentColor" />
        </symbol>
        <symbol id="i3-shield-f" viewBox="0 0 100 100">
          <path d="M50 28v26" stroke="currentColor" strokeWidth="8" strokeLinecap="round" />
          <circle cx="50" cy="70" r="5" fill="currentColor" />
        </symbol>

        <symbol id="i3-undo-b" viewBox="0 0 100 100"><circle cx="50" cy="50" r="44" fill="currentColor" /></symbol>
        <symbol id="i3-undo-f" viewBox="0 0 100 100">
          <path d="M34 40h26a16 16 0 0 1 0 32H40" fill="none" stroke="currentColor" strokeWidth="7" strokeLinecap="round" strokeLinejoin="round" />
          <path d="M44 28L32 40l12 12" fill="none" stroke="currentColor" strokeWidth="7" strokeLinecap="round" strokeLinejoin="round" />
        </symbol>

        <symbol id="i3-repeat-b" viewBox="0 0 100 100"><circle cx="50" cy="50" r="44" fill="currentColor" /></symbol>
        <symbol id="i3-repeat-f" viewBox="0 0 100 100">
          <g fill="none" stroke="currentColor" strokeWidth="6" strokeLinecap="round" strokeLinejoin="round">
            <path d="M30 46a22 22 0 0 1 38-12" /><path d="M70 22v14H56" />
            <path d="M70 54a22 22 0 0 1-38 12" /><path d="M30 78V64h14" />
          </g>
        </symbol>

        <symbol id="i3-clock-b" viewBox="0 0 100 100"><circle cx="50" cy="50" r="44" fill="currentColor" /></symbol>
        <symbol id="i3-clock-f" viewBox="0 0 100 100">
          <circle cx="50" cy="50" r="34" fill="none" stroke="currentColor" strokeWidth="5" opacity=".7" />
          <path d="M50 30v22l15 9" fill="none" stroke="currentColor" strokeWidth="6" strokeLinecap="round" strokeLinejoin="round" />
        </symbol>
      </defs>
    </svg>
  );
}
