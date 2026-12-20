export interface SseFrame {
  event?: string;
  data: string;
}

export function formatSseEvent(event: string, payload: unknown): string {
  return `event: ${event}\ndata: ${JSON.stringify(payload)}\n\n`;
}

/**
 * Incrementally parses text/event-stream bodies into discrete SSE data frames.
 */
export async function* readSseFrames(
  body: ReadableStream<Uint8Array>,
): AsyncIterable<SseFrame> {
  const reader = body.getReader();
  const decoder = new TextDecoder();
  let buffer = "";
  let currentEvent: string | undefined;
  let dataLines: string[] = [];

  try {
    while (true) {
      const { value, done } = await reader.read();
      if (done) break;

      buffer += decoder.decode(value, { stream: true });
      let lineBreakIndex = buffer.indexOf("\n");

      while (lineBreakIndex !== -1) {
        const rawLine = buffer.slice(0, lineBreakIndex);
        buffer = buffer.slice(lineBreakIndex + 1);
        const line = rawLine.endsWith("\r") ? rawLine.slice(0, -1) : rawLine;

        if (line === "") {
          if (dataLines.length > 0) {
            yield {
              event: currentEvent,
              data: dataLines.join("\n"),
            };
          }
          currentEvent = undefined;
          dataLines = [];
        } else if (line.startsWith(":")) {
          // SSE comment / keep-alive heartbeat
        } else if (line.startsWith("event:")) {
          currentEvent = line.slice(6).trim();
        } else if (line.startsWith("data:")) {
          dataLines.push(line.slice(5).trimStart());
        }

        lineBreakIndex = buffer.indexOf("\n");
      }
    }

    buffer += decoder.decode();
    if (buffer.length > 0) {
      const trailing = buffer.endsWith("\r") ? buffer.slice(0, -1) : buffer;
      if (trailing.startsWith("data:")) {
        dataLines.push(trailing.slice(5).trimStart());
      }
    }
    if (dataLines.length > 0) {
      yield {
        event: currentEvent,
        data: dataLines.join("\n"),
      };
    }
  } finally {
    reader.releaseLock();
  }
}
