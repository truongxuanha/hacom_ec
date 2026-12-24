import { endAnswer, onExpire } from "./page-cache";

const TIMEOUT_MS = 5000;

export interface BackendRequestInit extends RequestInit {
  /** The same as `next.tags`, which Next.js removes before it calls the `fetch` below. Fields it does not know stay. */
  cacheTags?: readonly string[];
}

/**
 * Limits every request to the backend, with its body, to 5 seconds. Other requests pass unchanged.
 *
 * This has to be the `fetch` that Next.js calls, not one around it: when Next.js refreshes an old answer it drops the
 * signal of the caller (`doOriginalFetch(true)` in its patch-fetch.js), and nothing would ever end the request.
 *
 * A request is made again, within the same 5 seconds, when one of its tags expires on the way: its answer may be from
 * before the change.
 */
export function limitBackendTime(send: typeof fetch, backend: string): typeof fetch {
  return async (input, init?: BackendRequestInit) => {
    const url = input instanceof Request ? input.url : String(input);
    if (URL.parse(url)?.origin !== backend) return send(input, init);

    const deadline = AbortSignal.timeout(TIMEOUT_MS);
    for (;;) {
      const outdated = new AbortController();
      const forget = onExpire(init?.cacheTags ?? [], () => outdated.abort());
      try {
        const signals = [deadline, outdated.signal, ...(init?.signal ? [init.signal] : [])];
        const response = await send(input, { ...init, signal: AbortSignal.any(signals) });
        const body = await response.arrayBuffer();
        if (outdated.signal.aborted) continue;
        if (response.status === 404) endAnswer(url);
        return new Response(response.body === null ? null : body, response);
      } catch (error) {
        if (!outdated.signal.aborted) throw error;
      } finally {
        forget();
      }
    }
  };
}
