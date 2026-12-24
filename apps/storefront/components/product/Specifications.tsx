import type { Product } from "@/lib/api";
import { Panel } from "@/components/ui/Panel";
import { panelTitle, SECTIONS } from "./styles";

export function Specifications({ product, sku }: { product: Product; sku: string | null }) {
  const general = [
    { label: "Mã sản phẩm", value: sku },
    { label: "Thương hiệu", value: product.brand?.name },
    { label: "Danh mục", value: product.breadcrumb.at(-1)?.name },
  ];
  const rows = [...general, ...product.specifications].filter(({ value }) => value);
  return (
    <Panel
      as="aside"
      id={SECTIONS.specifications}
      className="scroll-mt-[18px] p-[22px] max-sm:px-[15px] max-sm:py-[17px]"
    >
      <h2 className={panelTitle}>Thông số kỹ thuật</h2>
      {rows.length > 0 && (
        <dl className="mt-[15px] overflow-hidden rounded-control border border-table-line text-13 leading-[1.55] wrap-anywhere">
          {rows.map(({ label, value }, i) => (
            <div key={i} className="grid grid-cols-[39%_61%] border-table-divider not-first:border-t">
              <dt className="bg-soft px-3 py-[11px] font-semibold text-table-label">{label}</dt>
              <dd className="px-3 py-[11px] font-[650] text-table-value">{value}</dd>
            </div>
          ))}
        </dl>
      )}
      {product.specifications.length === 0 && (
        <p className="mt-3 text-12 text-muted">Thông số chi tiết sẽ được bổ sung khi có dữ liệu đã xác minh.</p>
      )}
    </Panel>
  );
}
