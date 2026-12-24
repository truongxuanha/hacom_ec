import { Icon } from "@/components/Icon";
import { Button } from "@/components/ui/Button";
import { Panel } from "@/components/ui/Panel";
import { CATEGORIES } from "@/lib/navigation";

const MENU_ID = "danh-muc-san-pham";
const LINK_ID = "mo-danh-muc";

const opener =
  "flex-[0_0_250px] items-center gap-[11px] rounded-t-[6px] bg-brand px-[18px] text-14 font-bold whitespace-nowrap text-white transition-colors duration-200 hover:bg-brand-dark max-2xl:basis-[228px] max-lg:flex-none max-lg:focus-visible:-outline-offset-3 max-sm:px-3 max-sm:text-13";

/**
 * Opens the menu below. The browser does that, and closes it with Escape or a click elsewhere. One without popover gets
 * links in place of the button (globals.css): the menu is open as long as the address names it.
 */
export function CategoryMenuButton() {
  const content = (
    <>
      <Icon name="menu" className="size-5" /> Danh mục sản phẩm
      <Icon
        name="down"
        className="ml-auto size-5 transition-transform duration-200 max-sm:hidden in-[nav:has(:popover-open)]:rotate-180"
      />
    </>
  );
  return (
    <>
      <Button variant="bare" className={`category-menu-button flex ${opener}`} popoverTarget={MENU_ID}>
        {content}
      </Button>
      <a id={LINK_ID} className={`category-menu-link hidden ${opener}`} href={`#${MENU_ID}`}>
        {content}
      </a>
    </>
  );
}

const row = "items-center rounded-[6px] text-left hover:bg-menu-hover hover:text-brand";

/**
 * Must not be inside the bar, which scrolls sideways on narrow screens. Its links load the page anew: the header stays
 * when Next.js changes the page, and the open menu would stay with it.
 */
export function CategoryMenu() {
  return (
    <Panel
      id={MENU_ID}
      popover="auto"
      // Without popover a link leads here: the focus has to come along, or Firefox goes on behind the first link.
      tabIndex={-1}
      className="category-menu outline-none w-[340px] max-w-[calc(100vw-28px)] overflow-y-auto p-1.5 text-ink shadow-menu"
    >
      {/* Leads back to the link that opened the menu, and so does the focus. */}
      <a
        className={`category-menu-link hidden ${row} min-h-[47px] px-[15px] py-[13px] text-14 font-semibold text-brand`}
        href={`#${LINK_ID}`}
      >
        Đóng danh mục
      </a>
      {CATEGORIES.map((group) => (
        <details key={group.href} name={MENU_ID} className="group">
          <summary
            className={`flex ${row} min-h-[47px] cursor-pointer list-none gap-3 px-[15px] py-[13px] text-14 font-semibold max-sm:text-13 [&::-webkit-details-marker]:hidden`}
          >
            <Icon name={group.icon} className="size-5 text-menu-icon" />
            {group.name}
            <Icon
              name="chevron"
              className="ml-auto size-5 text-menu-icon transition-transform duration-200 group-open:rotate-90"
            />
          </summary>
          <ul className="pb-2 text-13 leading-[1.4]">
            <li>
              <a className={`flex ${row} py-2 pr-[15px] pl-[47px] font-semibold text-brand`} href={group.href}>
                Xem tất cả<span className="sr-only"> {group.name}</span>
              </a>
            </li>
            {group.children.map((category) => (
              <li key={category.href}>
                <a className={`flex ${row} py-2 pr-[15px] pl-[47px]`} href={category.href}>
                  {category.name}
                </a>
              </li>
            ))}
          </ul>
        </details>
      ))}
    </Panel>
  );
}
