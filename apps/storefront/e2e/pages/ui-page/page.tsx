"use client";

import { useState } from "react";
import { Button } from "@/components/ui/Button";
import { Dialog } from "@/components/ui/Dialog";
import { Field } from "@/components/ui/Field";
import { Input, Select, Textarea } from "@/components/ui/Input";
import { QuantityInput } from "@/components/ui/QuantityInput";

/** Shows the shared components that no page uses in this way yet. Only the build of the browser tests has it (e2e/build.ts). */
export default function UiPage() {
  const [opened, setOpened] = useState<"form" | "picture" | "removable" | null>(null);
  const [isStacked, setIsStacked] = useState(false);
  const [error, setError] = useState<string>();
  const [quantity, setQuantity] = useState(5);
  const close = () => setOpened(null);
  return (
    <main className="mx-auto w-page py-5">
      <h1>Component dùng chung</h1>
      <div className="flex flex-wrap gap-2.5 py-5">
        <Button variant="primary" onClick={() => setOpened("form")}>
          Mở biểu mẫu
        </Button>
        <Button variant="outline" onClick={() => setOpened("picture")}>
          Mở ảnh
        </Button>
        <Button variant="outline" onClick={() => setOpened("removable")}>
          Mở hộp tạm
        </Button>
        <Button variant="primary" disabled>
          Không bấm được
        </Button>
        <QuantityInput label="số lượng của Servo" size="row" value={quantity} onChange={setQuantity} />
        <output>Đã nhận: {quantity}</output>
        <Button variant="outline" onClick={() => setQuantity(8)}>
          Đặt lại 8
        </Button>
      </div>

      <Dialog title="Yêu cầu tư vấn" open={opened === "form"} onClose={close}>
        <form
          className="grid gap-3"
          noValidate
          onSubmit={(event) => {
            event.preventDefault();
            setError("Nhập email để OKS trả lời.");
          }}
        >
          <Field label="Email" hint="OKS chỉ dùng để trả lời." error={error} required>
            {(control) => <Input {...control} name="email" type="email" placeholder="email@congty.vn" />}
          </Field>
          <Field label="Lĩnh vực">
            {(control) => (
              <Select {...control} name="field">
                <option>Điện</option>
                <option>Cơ khí</option>
              </Select>
            )}
          </Field>
          {Array.from({ length: 12 }, (_, i) => (
            <Field key={i} label={`Ghi chú ${i + 1}`}>
              {(control) => <Textarea {...control} name={`note-${i}`} rows={3} defaultValue="Nội dung" />}
            </Field>
          ))}
          <Button variant="primary" type="submit">
            Gửi yêu cầu
          </Button>
        </form>
      </Dialog>

      <Dialog title="Động cơ Servo" size="picture" open={opened === "picture"} onClose={close}>
        {opened === "picture" && (
          <img className="mx-auto max-h-[65vh] object-contain" src="https://cdn.example/servo.jpg" alt="Động cơ" />
        )}
      </Dialog>

      {opened === "removable" && (
        <Dialog title="Hộp tạm" open onClose={close}>
          <Button variant="outline" onClick={close}>
            Gỡ hộp
          </Button>
          <Button variant="outline" onClick={() => setOpened("picture")}>
            Đổi sang ảnh
          </Button>
          <Button variant="outline" onClick={() => setIsStacked(true)}>
            Mở thêm
          </Button>
        </Dialog>
      )}
      <Dialog title="Hộp thứ hai" open={isStacked} onClose={() => setIsStacked(false)}>
        Nằm trên hộp tạm.
      </Dialog>

      <div className="h-[3000px]" />
    </main>
  );
}
