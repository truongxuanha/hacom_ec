import { Icon } from "@/components/Icon";

export function SearchBox() {
  return (
    <search className="min-w-0 flex-1 max-sm:col-span-full max-sm:row-start-2">
      <form
        className="flex h-12 items-center overflow-hidden rounded-field border border-[#bfd3dc] bg-white transition-[border-color,box-shadow] duration-200 focus-within:border-[#0879b6] focus-within:shadow-[0_0_0_3px_#0c70a815] max-sm:h-11"
        action="/search"
      >
        <span className="pl-[17px] text-[#7894a6] max-sm:pl-2.5">
          <Icon name="search" className="size-[22px]" />
        </span>
        <input
          // The form shows the focus.
          className="h-full min-w-0 flex-1 px-3 text-14 outline-0! placeholder:text-[#718598] max-sm:px-2 max-sm:text-12 [&::-webkit-search-cancel-button]:hidden"
          type="search"
          name="q"
          required
          autoComplete="off"
          aria-label="Tìm kiếm thiết bị"
          placeholder="Tìm tên thiết bị, mã linh kiện, thương hiệu..."
        />
        <button
          className="min-h-12 self-stretch bg-brand px-[23px] text-14 font-bold tracking-control whitespace-nowrap text-white transition duration-200 hover:-translate-y-px hover:bg-brand-dark active:translate-y-px focus-visible:-outline-offset-3 max-sm:min-h-11 max-sm:px-[13px] max-sm:text-12"
          type="submit"
        >
          Tìm kiếm
        </button>
      </form>
    </search>
  );
}
