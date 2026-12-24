import { createHash, timingSafeEqual } from "node:crypto";
import { env } from "@/lib/env";
import { expireTags } from "@/lib/page-cache";
import { isCacheTag, type CacheTag } from "@/lib/tags";

const MAX_TAGS = 100;
/** 100 tags of the greatest length take less than 21 KB. */
const MAX_BODY_BYTES = 32 * 1024;

/**
 * The backend calls this after a change, and requests the pages again right after the answer. Only 204 counts as done
 * for it. The proxy in front of the site does not pass on `/internal`.
 */
export async function POST(request: Request): Promise<Response> {
  if (!isKey(request.headers.get("X-OKS-Revalidate-Key") ?? "")) return answer(401);

  const body = await readBody(request);
  if (body === null) return answer(413);
  const tags = parseTags(body);
  if (tags === null) return answer(400);

  // Not revalidateTag of Next.js: after it, a page that is being refreshed is still answered with its old content.
  // The tags have expired in any case; 503 has the backend send them again.
  return answer((await expireTags(tags)) ? 204 : 503);
}

function answer(status: number): Response {
  return new Response(null, { status, headers: { "Cache-Control": "no-store" } });
}

/** Compares hashes, which have one length: timingSafeEqual refuses texts of different lengths, and that would show. */
function isKey(sent: string): boolean {
  const hash = (text: string) => createHash("sha256").update(text).digest();
  return timingSafeEqual(hash(sent), hash(env().revalidateKey));
}

/** The body, or null as soon as it is too large. Content-Length is not asked: a sender may leave it out. */
async function readBody(request: Request): Promise<string | null> {
  if (request.body === null) return "";
  const chunks: Uint8Array[] = [];
  let size = 0;
  for await (const chunk of request.body) {
    size += chunk.byteLength;
    if (size > MAX_BODY_BYTES) return null;
    chunks.push(chunk);
  }
  return Buffer.concat(chunks).toString("utf8");
}

/** The tags of `{"tags": [...]}`, or null unless there are 1 to 100 and every one is known. */
function parseTags(body: string): CacheTag[] | null {
  let tags: unknown;
  try {
    tags = (JSON.parse(body) as { tags?: unknown } | null)?.tags;
  } catch {
    return null;
  }
  const isValid =
    Array.isArray(tags) &&
    tags.length >= 1 &&
    tags.length <= MAX_TAGS &&
    tags.every((tag) => typeof tag === "string" && isCacheTag(tag));
  return isValid ? (tags as CacheTag[]) : null;
}
