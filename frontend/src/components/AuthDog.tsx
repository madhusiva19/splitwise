"use client";

import { useEffect, useRef } from "react";

// A small dog that sits on top of the auth card and reacts to what you do:
//   - its eyes follow the pointer, and slide along as you type your email
//   - when a password field has focus it covers its eyes with both paws
//   - when an error message appears it droops, looks down and gives a little shake
// It is decoration only (hidden from screen readers), and it needs no props: it listens for focus
// and for role="alert" elements on the page, so every auth page gets it without any wiring.
// The look is driven by a data-state attribute and two CSS variables (see "dog" in globals.css),
// set directly on the element so typing never re-renders React.
export default function AuthDog() {
  const ref = useRef<SVGSVGElement>(null);

  useEffect(() => {
    const dog = ref.current;
    if (!dog) return;

    let errorTimer: ReturnType<typeof setTimeout> | undefined;
    let calm = true; // no focus-driven state active

    function setState(state: string) {
      dog!.setAttribute("data-state", state);
    }
    function look(x: number, y: number) {
      dog!.style.setProperty("--px", `${x.toFixed(2)}px`);
      dog!.style.setProperty("--py", `${y.toFixed(2)}px`);
    }
    // What the dog should be doing given where the focus is right now.
    function restingState(): string {
      const el = document.activeElement;
      if (el instanceof HTMLInputElement) {
        if (el.type === "password") return "password";
        return "typing";
      }
      return "idle";
    }
    function settle() {
      const s = restingState();
      calm = s === "idle";
      setState(s);
      if (s === "idle") look(0, 0);
    }

    function onFocusIn() {
      settle();
    }
    function onFocusOut() {
      // activeElement is the body for a moment while focus moves, so wait a tick.
      setTimeout(settle, 0);
    }
    function onInput(e: Event) {
      const t = e.target;
      if (!(t instanceof HTMLInputElement) || t.type === "password") return;
      // Look further along as the text gets longer, a little downwards like reading it.
      const progress = Math.min(t.value.length, 24) / 24;
      look(-4.5 + progress * 9, 3.5);
    }
    function onPointerMove(e: PointerEvent) {
      if (!calm) return;
      const r = dog!.getBoundingClientRect();
      const dx = (e.clientX - (r.left + r.width / 2)) / (window.innerWidth / 2);
      const dy = (e.clientY - (r.top + r.height / 2)) / (window.innerHeight / 2);
      look(Math.max(-1, Math.min(1, dx)) * 4.5, Math.max(-1, Math.min(1, dy)) * 4);
    }

    // An error banner appearing anywhere on the page makes the dog sad for a moment.
    const observer = new MutationObserver((mutations) => {
      for (const m of mutations) {
        m.addedNodes.forEach((node) => {
          if (!(node instanceof Element)) return;
          if (node.matches('[role="alert"]') || node.querySelector('[role="alert"]')) {
            setState("error");
            look(0, 3.5);
            clearTimeout(errorTimer);
            errorTimer = setTimeout(settle, 2200);
          }
        });
      }
    });
    observer.observe(document.body, { childList: true, subtree: true });

    document.addEventListener("focusin", onFocusIn);
    document.addEventListener("focusout", onFocusOut);
    document.addEventListener("input", onInput);
    window.addEventListener("pointermove", onPointerMove);
    settle(); // e.g. a field already has autofocus

    return () => {
      observer.disconnect();
      clearTimeout(errorTimer);
      document.removeEventListener("focusin", onFocusIn);
      document.removeEventListener("focusout", onFocusOut);
      document.removeEventListener("input", onInput);
      window.removeEventListener("pointermove", onPointerMove);
    };
  }, []);

  return (
    <svg ref={ref} className="dog" data-state="idle" viewBox="0 0 200 150" aria-hidden="true" focusable="false">
      {/* shoulders: mostly tucked behind the card */}
      <ellipse cx="100" cy="158" rx="74" ry="44" fill="#dba35f" />

      <g className="dog-head">
        {/* ears */}
        <g className="dog-ear dog-ear-l">
          <ellipse cx="50" cy="80" rx="20" ry="38" transform="rotate(16 50 80)" fill="#8a5a2b" />
        </g>
        <g className="dog-ear dog-ear-r">
          <ellipse cx="150" cy="80" rx="20" ry="38" transform="rotate(-16 150 80)" fill="#8a5a2b" />
        </g>

        {/* head, blaze and muzzle */}
        <ellipse cx="100" cy="86" rx="56" ry="52" fill="#e3a967" />
        <path d="M100 36c-15 20-11 42-9 52h18c2-10 6-32-9-52z" fill="#fff3df" opacity=".9" />
        <ellipse cx="100" cy="108" rx="31" ry="23" fill="#fff3df" />
        <ellipse cx="62" cy="100" rx="7" ry="5" fill="#ff8f9d" opacity=".45" />
        <ellipse cx="138" cy="100" rx="7" ry="5" fill="#ff8f9d" opacity=".45" />

        {/* eyes (the whole eye slides to look around) and blink lids */}
        <g className="dog-eye">
          <circle cx="76" cy="76" r="9.5" fill="#2a1d16" />
          <circle cx="79" cy="72.5" r="3" fill="#fff" />
          <circle cx="124" cy="76" r="9.5" fill="#2a1d16" />
          <circle cx="127" cy="72.5" r="3" fill="#fff" />
        </g>
        <ellipse className="dog-lid" cx="76" cy="76" rx="12" ry="12" fill="#e3a967" />
        <ellipse className="dog-lid" cx="124" cy="76" rx="12" ry="12" fill="#e3a967" />
        {/* eyebrows: little lifts that make it look curious */}
        <path className="dog-brow" d="M64 60q12-8 24-2" stroke="#8a5a2b" strokeWidth="3.5" fill="none" strokeLinecap="round" />
        <path className="dog-brow" d="M112 58q12-6 24 2" stroke="#8a5a2b" strokeWidth="3.5" fill="none" strokeLinecap="round" />

        {/* nose and mouth */}
        <ellipse cx="100" cy="98" rx="11.5" ry="8" fill="#2a1d16" />
        <ellipse cx="97" cy="95.5" rx="3.5" ry="2" fill="#fff" opacity=".6" />
        <path d="M100 106v6" stroke="#2a1d16" strokeWidth="3" strokeLinecap="round" />
        <g className="dog-smile">
          <path d="M100 112q-9 9-19 2M100 112q9 9 19 2" stroke="#2a1d16" strokeWidth="3" fill="none" strokeLinecap="round" />
          <path className="dog-tongue" d="M91 116q9 17 18 0z" fill="#ff6f8a" />
        </g>
        <path className="dog-frown" d="M100 114q-9-7-19-1M100 114q9-7 19-1" stroke="#2a1d16" strokeWidth="3" fill="none" strokeLinecap="round" />
      </g>

      {/* paws: rest below the card edge, rise over the eyes when a password is being typed */}
      <g className="dog-paw dog-paw-l">
        <ellipse cx="78" cy="80" rx="21" ry="16" fill="#cf9455" />
        <path d="M70 74v7M78 72v8M86 74v7" stroke="#8a5a2b" strokeWidth="3" strokeLinecap="round" />
      </g>
      <g className="dog-paw dog-paw-r">
        <ellipse cx="122" cy="80" rx="21" ry="16" fill="#cf9455" />
        <path d="M114 74v7M122 72v8M130 74v7" stroke="#8a5a2b" strokeWidth="3" strokeLinecap="round" />
      </g>
    </svg>
  );
}
