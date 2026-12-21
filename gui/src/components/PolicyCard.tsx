import { Eye, ShieldCheck } from "lucide-react";
import {
  Button,
  Dialog,
  DialogContent,
  DialogDescription,
  DialogHeader,
  DialogTitle,
  DialogTrigger,
  FieldGrid,
  Identifier,
  JsonViewer,
  Tabs,
  TabsContent,
  TabsList,
  TabsTrigger,
} from "@eunomia/ui";
import { dspDescription, idOf, type DspNode } from "../data/dsp";
import { Odrl } from "../data/odrl";
import { OdrlRulesView } from "./OdrlRules";

// Port of the ds-protocol console's PolicyCard and PolicyDetailDialog
// (gui/shared/src/components/policy/). A peer's offer is plain ODRL: it has no record, template or
// composition, so the card shows what the offer itself carries.

const ruleCount = (offer: DspNode) =>
  ["permission", "prohibition", "obligation"].reduce((n, k) => n + Odrl.list(offer[k]).length, 0);

/** An offer of a dataset: what it says, its rules as a table, and its details. */
export function PolicyCard({ offer }: { offer: DspNode }) {
  const id = idOf(offer);
  const rules = ruleCount(offer);
  return (
    <article className="flex flex-col rounded-xl border border-line bg-surface-2">
      <header className="flex items-start gap-3 border-b border-line px-4 py-3">
        <ShieldCheck className="mt-0.5 h-4 w-4 shrink-0 text-brand-sky" />
        <div className="min-w-0 flex-1">
          <p className="flex flex-wrap items-center gap-2 text-sm font-medium">
            {dspDescription(offer) || "Untitled offer"}
          </p>
          <p className="mt-0.5 flex flex-wrap items-center gap-x-2 text-xs text-muted-foreground">
            {id && <Identifier value={id} />}
            {id && <span>·</span>}
            <span>{String(offer["@type"] ?? "Offer")}</span>
            <span>·</span>
            <span>
              {rules} {rules === 1 ? "rule" : "rules"}
            </span>
          </p>
        </div>
      </header>
      <div className="flex-1 p-4">
        <OdrlRulesView policy={offer} />
      </div>
      <footer className="flex justify-end gap-2 border-t border-line px-4 py-2.5">
        <PolicyDetailDialog offer={offer} />
      </footer>
    </article>
  );
}

/** A button opening the offer in full: its rules and the ODRL the participant publishes. */
export function PolicyDetailDialog({ offer }: { offer: DspNode }) {
  const id = idOf(offer);
  return (
    <Dialog>
      <DialogTrigger asChild>
        <Button size="sm" variant="ghost">
          <Eye /> Details
        </Button>
      </DialogTrigger>
      <DialogContent className="flex max-h-[90vh] max-w-4xl flex-col gap-0 p-0">
        <DialogHeader className="border-b border-line px-6 py-4">
          <DialogTitle>{dspDescription(offer) || "Untitled offer"}</DialogTitle>
          <DialogDescription asChild>
            <span className="flex flex-wrap items-center gap-x-2 text-xs">{id && <Identifier value={id} />}</span>
          </DialogDescription>
        </DialogHeader>

        <div className="min-h-0 flex-1 space-y-5 overflow-y-auto px-6 py-5">
          <FieldGrid
            columns={3}
            fields={[
              { label: "Type", value: String(offer["@type"] ?? "Offer") },
              { label: "Rules", value: String(ruleCount(offer)) },
              { label: "Target", value: offer.target ? <Identifier value={Odrl.term(offer.target)} /> : "The dataset" },
            ]}
          />
          <Tabs defaultValue="rules">
            <TabsList>
              <TabsTrigger value="rules">Rules</TabsTrigger>
              <TabsTrigger value="odrl">ODRL</TabsTrigger>
            </TabsList>
            <TabsContent value="rules" className="pt-4">
              <OdrlRulesView policy={offer} />
            </TabsContent>
            <TabsContent value="odrl" className="space-y-2 pt-4">
              <p className="text-xs text-muted-foreground">The offer as the participant publishes it in its catalog.</p>
              <JsonViewer value={offer} />
            </TabsContent>
          </Tabs>
        </div>
      </DialogContent>
    </Dialog>
  );
}
