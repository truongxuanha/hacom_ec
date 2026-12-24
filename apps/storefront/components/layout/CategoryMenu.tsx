import { Icon } from "@/components/Icon";
import { CATEGORIES } from "@/lib/navigation";

const MENU_ID = "danh-muc-san-pham";

/** Opens the menu below. The browser does that, and closes it with Escape or a click elsewhere. */
export function CategoryMenuButton() {
  return (
    <button
      className="category-menu-button group flex flex-[0_0_250px] items-center gap-[11px] rounded-t-[6px] bg-brand px-[18px] text-14 font-bold whitespace-nowrap text-white transition-colors duration-200 hover:bg-brand-dark max-2xl:basis-[228px] max-lg:flex-none max-lg:focus-visible:-outline-offset-3 max-sm:px-3 max-sm:text-13"
      type="button"
      popoverTarget={MENU_ID}
    >
      <Icon name="menu" className="size-5" /> Danh mục sản phẩm
      <Icon
        name="down"
        className="ml-auto size-5 transition-transform duration-200 max-sm:hidden in-[nav:has(:popover-open)]:rotate-180"
      />
    </button>
  );
}

const row = "flex items-center rounded-[6px] text-left hover:bg-[#edf4f9] hover:text-brand";

/**
 * Must not be inside the bar, which scrolls sideways on narrow screens. Its links load the page anew: the header stays
 * when Next.js changes the page, and the open menu would stay with it.
 */
export function CategoryMenu() {
  return (
    <div
      id={MENU_ID}
      popover="auto"
      className="category-menu w-[340px] max-w-[calc(100vw-28px)] overflow-y-auto rounded-panel border bg-white p-1.5 text-ink shadow-menu"
    >
      {CATEGORIES.map((group) => (
        <details key={group.href} name={MENU_ID} className="group">
          <summary
            className={`${row} min-h-[47px] cursor-pointer list-none gap-3 px-[15px] py-[13px] text-14 font-semibold max-sm:text-13 [&::-webkit-details-marker]:hidden`}
          >
            <Icon name={group.icon} className="size-5 text-[#275d82]" />
            {group.name}
            <Icon
              name="chevron"
              className="ml-auto size-5 text-[#275d82] transition-transform duration-200 group-open:rotate-90"
            />
          </summary>
          <ul className="pb-2 text-13 leading-[1.4]">
            <li>
              <a className={`${row} py-2 pr-[15px] pl-[47px] font-semibold text-brand`} href={group.href}>
                Xem tất cả<span className="sr-only"> {group.name}</span>
              </a>
            </li>
            {group.children.map((category) => (
              <li key={category.href}>
                <a className={`${row} py-2 pr-[15px] pl-[47px]`} href={category.href}>
                  {category.name}
                </a>
              </li>
            ))}
          </ul>
        </details>
      ))}
    </div>
  );
}
