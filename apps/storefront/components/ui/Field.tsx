import { type ReactNode, useId } from "react";
import { classes } from "./classes";

interface Props {
  label: string;
  hint?: string;
  /** Says what is wrong and how to put it right. */
  error?: string;
  required?: boolean;
  /** For the place in the layout only. */
  className?: string;
  /** Gets what ties the control to its label and texts: `{(control) => <Input {...control} name="email" />}`. */
  children: (control: {
    id: string;
    required: boolean | undefined;
    "aria-describedby": string | undefined;
    "aria-invalid": true | undefined;
  }) => ReactNode;
}

export function Field({ label, hint, error, required, className, children }: Props) {
  const id = useId();
  const hintId = `${id}-hint`;
  const errorId = `${id}-error`;
  return (
    <div className={classes("flex min-w-0 flex-col gap-1.5 text-14", className)}>
      <label className="font-[650]" htmlFor={id}>
        {label}
        {required && <span aria-hidden="true"> *</span>}
      </label>
      {children({
        id,
        required,
        "aria-describedby": classes(hint && hintId, error && errorId) || undefined,
        "aria-invalid": error ? true : undefined,
      })}
      {hint && (
        <p id={hintId} className="text-12 text-hint">
          {hint}
        </p>
      )}
      {error && (
        <p id={errorId} className="text-12 font-[650] text-danger">
          {error}
        </p>
      )}
    </div>
  );
}
