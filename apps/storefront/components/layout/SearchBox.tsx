import { Icon } from "@/components/Icon";
import { Button } from "@/components/ui/Button";
import { Input } from "@/components/ui/Input";

export function SearchBox() {
  return (
    <search className="min-w-0 flex-1 max-sm:col-span-full max-sm:row-start-2">
      <form
        className="flex h-12 items-center overflow-hidden rounded-field border border-search-line bg-white transition-[border-color,box-shadow] duration-200 focus-within:border-search-focus focus-within:shadow-search-focus max-sm:h-11"
        action="/search"
      >
        <span className="pl-[17px] text-search-icon max-sm:pl-2.5">
          <Icon name="search" className="size-[22px]" />
        </span>
        <Input
          variant="bare"
          className="h-full min-w-0 flex-1 px-3 text-14 max-sm:px-2 max-sm:text-12 [&::-webkit-search-cancel-button]:hidden"
          type="search"
          name="q"
          required
          autoComplete="off"
          aria-label="Tìm kiếm thiết bị"
          placeholder="Tìm tên thiết bị, mã linh kiện, thương hiệu..."
        />
        <Button variant="brand" size="search" className="self-stretch" type="submit">
          Tìm kiếm
        </Button>
      </form>
    </search>
  );
}
