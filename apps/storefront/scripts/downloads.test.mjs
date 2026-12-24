import { EventEmitter } from "node:events";
import { expect, it } from "vitest";
import { downloadScripts } from "./downloads.mjs";

const ADDRESS = "http://localhost/page";

/** A page of a browser that loads these files; `status: 0` is one that fails before there is an answer. */
function pageWith(files, pageStatus = 200) {
  const page = new EventEmitter();
  const answer = (status, type, body = "") => ({
    status: () => status,
    ok: () => status >= 200 && status < 300,
    headers: () => (type ? { "content-type": type } : {}),
    body: async () => Buffer.from(body),
  });
  return Object.assign(page, {
    async goto() {
      for (const { path, status = 200, kind = "script", type = "application/javascript" } of files) {
        const request = {
          url: () => `http://localhost${path}`,
          resourceType: () => kind,
          failure: () => ({ errorText: "net::ERR_FAILED" }),
        };
        if (status === 0) page.emit("requestfailed", request);
        else page.emit("response", { ...answer(status, type, "code"), url: request.url, request: () => request });
      }
      return answer(pageStatus, "text/html");
    },
    evaluate: async () => {},
    waitForTimeout: async () => {},
    waitForLoadState: async () => {},
  });
}

const names = async (page) => (await downloadScripts(page, ADDRESS)).map(({ name }) => name);

it("lists each script once, with its size after gzip, and nothing else", async () => {
  const files = [
    { path: "/a.js" },
    { path: "/a.js" },
    { path: "/preloaded.js", kind: "other" },
    { path: "/style.css", kind: "stylesheet", type: "text/css" },
    { path: "/unknown", kind: "image", type: null },
  ];
  expect(await names(pageWith(files))).toEqual(["/a.js", "/preloaded.js"]);
  expect((await downloadScripts(pageWith(files), ADDRESS))[0].bytes).toBeGreaterThan(20);
});

it("fails when a script does, with or without an answer, and names it", async () => {
  await expect(names(pageWith([{ path: "/a.js" }, { path: "/lost.js", status: 0 }]))).rejects.toThrow("/lost.js");
  await expect(names(pageWith([{ path: "/a.js" }, { path: "/gone.js", status: 404 }]))).rejects.toThrow("/gone.js");
});

it("does not mind another file that fails", async () => {
  expect(await names(pageWith([{ path: "/a.js" }, { path: "/a.png", kind: "image", status: 0 }]))).toEqual(["/a.js"]);
});

it("fails when the page itself is an error", async () => {
  await expect(names(pageWith([{ path: "/a.js" }], 500))).rejects.toThrow("500");
});
