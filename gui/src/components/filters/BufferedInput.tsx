import { useEffect, useRef, useState } from "react";
import { Input } from "@eunomia/ui";

const PAUSE_MS = 200;

/** A text field that reports what was typed after a short pause, so the list and the URL follow words, not keys. */
export function BufferedInput({
  value,
  onCommit,
  ...input
}: Omit<React.ComponentProps<typeof Input>, "value" | "onChange" | "onClear"> & {
  value: string;
  onCommit: (value: string) => void;
}) {
  const [draft, setDraft] = useState(value);
  const timer = useRef<number>();
  const commit = useRef(onCommit);
  commit.current = onCommit;
  const sent = useRef(value);

  // Changed from outside (a chip removed, the back button): that wins over the draft. What this field
  // reported itself comes back too, and must not undo what was typed since.
  useEffect(() => {
    if (value === sent.current) return;
    sent.current = value;
    window.clearTimeout(timer.current);
    setDraft(value);
  }, [value]);
  useEffect(() => () => window.clearTimeout(timer.current), []);

  const type = (next: string, pause = PAUSE_MS) => {
    setDraft(next);
    window.clearTimeout(timer.current);
    timer.current = window.setTimeout(() => {
      sent.current = next;
      commit.current(next);
    }, pause);
  };

  return <Input {...input} value={draft} onChange={(e) => type(e.target.value)} onClear={() => type("", 0)} />;
}
