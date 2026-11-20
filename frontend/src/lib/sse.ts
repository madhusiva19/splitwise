import { authedFetch } from "./api";

// Streams a text/event-stream endpoint via authedFetch (rather than native EventSource) and
// parses it by hand, so an expired access token is refreshed and the stream reconnects instead
// of failing with 401 on every retry. Reconnects with a fixed delay whenever the stream ends or
// errors (server restart, brief network drop, the server-side 30-minute timeout). The caller
// gets a stop() function to tear it down on unmount.
export function subscribeToSse<T>(path: string, eventName: string, onEvent: (data: T) => void): () => void {
  const RECONNECT_DELAY_MS = 3000;
  let stopped = false;
  let abortController: AbortController | null = null;

  async function connectOnce() {
    abortController = new AbortController();
    const res = await authedFetch(path, { signal: abortController.signal });
    if (res.status === 401) {
      // Refresh already failed and authedFetch is sending the user to /login — stop retrying.
      stopped = true;
      return;
    }
    if (res.status === 403 || res.status === 404) {
      // No access, or it no longer exists — retrying can't help.
      stopped = true;
      return;
    }
    if (!res.ok || !res.body) throw new Error(`Stream failed: ${res.status}`);

    const reader = res.body.getReader();
    const decoder = new TextDecoder();
    let buffer = "";

    while (!stopped) {
      const { done, value } = await reader.read();
      if (done) return;
      buffer += decoder.decode(value, { stream: true });

      let separatorIndex: number;
      while ((separatorIndex = buffer.indexOf("\n\n")) !== -1) {
        const rawEvent = buffer.slice(0, separatorIndex);
        buffer = buffer.slice(separatorIndex + 2);
        handleRawEvent(rawEvent, eventName, onEvent);
      }
    }
  }

  async function loop() {
    while (!stopped) {
      try {
        await connectOnce();
      } catch {
        // network error, server restart, or abort — fall through to reconnect below
      }
      if (stopped) return;
      await new Promise((resolve) => setTimeout(resolve, RECONNECT_DELAY_MS));
    }
  }

  loop();

  return () => {
    stopped = true;
    abortController?.abort();
  };
}

function handleRawEvent<T>(rawEvent: string, eventName: string, onEvent: (data: T) => void) {
  let name = "message";
  const dataLines: string[] = [];

  for (const line of rawEvent.split("\n")) {
    if (line.startsWith("event:")) name = line.slice(6).trim();
    else if (line.startsWith("data:")) dataLines.push(line.slice(5).trim());
    // lines starting with ":" are comments (connection/heartbeat pings) — nothing to parse
  }

  if (name !== eventName || dataLines.length === 0) return;
  try {
    onEvent(JSON.parse(dataLines.join("\n")));
  } catch {
    // malformed event — skip it, the connection itself is still fine
  }
}
