const KB = 1000;

const inKb = (bytes) => `${(bytes / KB).toFixed(1).padStart(6)} KB`;

/** @param {{ name: string, bytes: number }[]} files each with its size after gzip */
export function judgeBundle(files, limitKb) {
  const total = files.reduce((sum, { bytes }) => sum + bytes, 0);
  const ok = files.length > 0 && total <= limitKb * KB;
  const lines = files.toSorted((a, b) => b.bytes - a.bytes).map(({ name, bytes }) => `${inKb(bytes)}  ${name}`);
  const verdict = `${inKb(total)}  in ${files.length} files, ${ok ? "within" : "NOT WITHIN"} the limit of ${limitKb} KB`;
  return { ok, text: [...lines, verdict].join("\n") };
}

export function median(values) {
  const sorted = values.toSorted((a, b) => a - b);
  const middle = sorted.length >> 1;
  return sorted.length % 2 === 1 ? sorted[middle] : (sorted[middle - 1] + sorted[middle]) / 2;
}

/**
 * @param {{ lcp: number, cls: number }[]} runs seconds, and the score of the layout shifts
 * @param {{ lcp: number, cls: number }} limits for the median of each: a single run depends too much on the machine
 */
export function judgeLighthouse(runs, limits) {
  const isMeasured = runs.length > 0 && runs.every(({ lcp, cls }) => Number.isFinite(lcp) && Number.isFinite(cls));
  const middle = { lcp: median(runs.map(({ lcp }) => lcp)), cls: median(runs.map(({ cls }) => cls)) };
  const ok = isMeasured && middle.lcp <= limits.lcp && middle.cls <= limits.cls;
  const show = ({ lcp, cls }) => `LCP ${lcp?.toFixed(2)} s  CLS ${cls?.toFixed(3)}`;
  const lines = runs.map((run, i) => `run ${i + 1}   ${show(run)}`);
  const verdict = `median  ${show(middle)}, ${ok ? "within" : "NOT WITHIN"} the limits of ${limits.lcp} s and ${limits.cls}`;
  return { ok, text: [...lines, verdict].join("\n") };
}
