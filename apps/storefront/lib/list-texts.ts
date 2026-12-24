import { MAX_ITEMS, type Outcome } from "./browser-store";

/** For a list that the browser does not store. */
export const TEMPORARY = "Trình duyệt không cho lưu: danh sách sẽ mất khi bạn tải lại hoặc đóng trang.";

/** For changes of this tab that were not stored, when another tab has stored the list. */
export function describeLoss(list: string): string {
  return `${list} vừa đổi ở một tab khác. Những thay đổi chưa lưu được ở tab này đã mất.`;
}

/** Says what came of a change to a list, `done` when all is well. `list` is the name of the list. */
export function describeOutcome(outcome: Outcome, list: string, done: string): string {
  switch (outcome) {
    case "stored":
      return done;
    case "temporary":
      return `${done}. ${TEMPORARY}`;
    case "full":
      return `${list} đã đủ ${MAX_ITEMS} sản phẩm. Hãy bỏ bớt trước khi thêm sản phẩm mới.`;
  }
}
