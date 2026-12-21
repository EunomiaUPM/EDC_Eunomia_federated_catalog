import type { ReactNode } from "react";
import { Ban, CheckCircle2, ClipboardList } from "lucide-react";
import { Badge, cn, formatOperator } from "@eunomia/ui";
import { Odrl } from "../data/odrl";

// Port of the ds-protocol console's OdrlRulesView (gui/shared/src/components/policy/OdrlRulesView.tsx),
// without its loaded vocabulary: only obligations are marked as not checked.

type Json = Record<string, unknown>;
type Rule = Json & { action?: unknown; constraint?: unknown; duty?: unknown };

const KINDS = [
  { key: "permission", label: "Permissions", Icon: CheckCircle2, tone: "text-success-600 dark:text-success-400" },
  { key: "prohibition", label: "Prohibitions", Icon: Ban, tone: "text-danger-600 dark:text-danger-400" },
  { key: "obligation", label: "Obligations", Icon: ClipboardList, tone: "text-warn-600 dark:text-warn-400" },
] as const;

const LOGICAL_KEYS: Record<string, string> = {
  and: "All of",
  andSequence: "In sequence",
  or: "Any of",
  xone: "Exactly one of",
};

/** The rules of an ODRL offer: one row per permission, prohibition or obligation. */
export function OdrlRulesView({ policy, className }: { policy: unknown; className?: string }) {
  const p = (policy ?? {}) as Json;
  const groups = KINDS.map((k) => ({ ...k, rules: Odrl.list<Rule>(p[k.key]) })).filter((g) => g.rules.length > 0);

  if (groups.length === 0)
    return <p className={cn("text-sm text-muted-foreground", className)}>The policy has no rules.</p>;

  return (
    <div className={cn("overflow-hidden rounded-lg border border-line", className)}>
      <table className="w-full text-sm">
        <thead className="bg-surface-2 text-left text-xs font-medium text-muted-foreground">
          <tr>
            <th className="w-40 px-3 py-2 font-medium">Rule</th>
            <th className="w-48 px-3 py-2 font-medium">Action</th>
            <th className="px-3 py-2 font-medium">Constraints</th>
          </tr>
        </thead>
        <tbody>
          {groups.flatMap(({ key, label, Icon, tone, rules }) =>
            rules.map((rule, i) => (
              <tr key={`${key}-${i}`} className="border-t border-line align-top">
                <td className="px-3 py-2.5">
                  <span className={cn("inline-flex items-center gap-1.5 font-medium", tone)}>
                    <Icon className="h-4 w-4" />
                    {label.slice(0, -1)}
                  </span>
                </td>
                <td className="px-3 py-2.5">
                  <span className="inline-flex flex-wrap items-center gap-1.5">
                    <span className="rounded-md bg-surface-2 px-2 py-0.5 font-mono text-xs" title={Odrl.term(rule.action)}>
                      {Odrl.label(rule.action)}
                    </span>
                    {key === "obligation" && (
                      <Badge
                        variant="outline"
                        size="xs"
                        title="Published and signed as a commitment; not evaluated by the policy engine"
                      >
                        Not checked
                      </Badge>
                    )}
                  </span>
                </td>
                <td className="px-3 py-2.5">
                  <Constraints rule={rule} />
                </td>
              </tr>
            )),
          )}
        </tbody>
      </table>
    </div>
  );
}

function Constraints({ rule }: { rule: Rule }) {
  const constraints = Odrl.list<Json>(rule.constraint);
  const duties = Odrl.list<Rule>(rule.duty);
  if (constraints.length === 0 && duties.length === 0)
    return <span className="text-muted-foreground">Unconstrained</span>;

  const render = (c: Json, key: string | number): ReactNode => {
    const logical = Object.keys(LOGICAL_KEYS).find((op) => c[op] !== undefined);
    if (logical) {
      const children = Odrl.list<Json>((c[logical] as Json)?.["@list"] ?? c[logical]);
      return (
        <div key={key} className="space-y-1">
          <span className="text-2xs font-medium uppercase text-muted-foreground">{LOGICAL_KEYS[logical]}</span>
          <div className="flex flex-col gap-1 border-l-2 border-line pl-2.5">
            {children.map((child, idx) => render(child, `${key}-${idx}`))}
          </div>
        </div>
      );
    }
    return (
      <span key={key} className="inline-flex flex-wrap items-center gap-1.5 text-xs">
        <span className="font-mono text-xs text-foreground-300" title={Odrl.term(c.leftOperand)}>
          {Odrl.label(c.leftOperand)}
        </span>
        <span className="text-muted-foreground">{formatOperator(Odrl.value(Odrl.key(Odrl.term(c.operator))))}</span>
        <span className="font-medium" title={Odrl.term(c.rightOperand)}>
          {Odrl.label(c.rightOperand)}
        </span>
      </span>
    );
  };

  return (
    <div className="flex flex-col gap-1.5">
      {constraints.map((c, i) => render(c, i))}
      {duties.map((d, i) => (
        <span key={`d${i}`} className="text-xs text-foreground-300">
          Duty: <span className="font-mono text-xs">{Odrl.label(d.action)}</span>
        </span>
      ))}
    </div>
  );
}
