// The ODRL offers of a dataset as filterable terms: which actions they permit, prohibit or oblige to,
// and the conditions they set.

import type { DspNode } from "../data/dsp";
import { Odrl } from "../data/odrl";
import type { Term } from "./model";

type RuleKind = "permission" | "prohibition" | "obligation";

const LOGICAL = ["and", "andSequence", "or", "xone"];

const OPERATORS: Record<string, string> = {
  eq: "=",
  neq: "≠",
  gt: ">",
  gteq: "≥",
  lt: "<",
  lteq: "≤",
  isAnyOf: "any of",
  isNoneOf: "none of",
  isAllOf: "all of",
  isPartOf: "part of",
  hasPart: "has part",
  isA: "is a",
};

/** An ODRL term, the same whether it is written plain, compact or as an IRI. */
const odrlTerm = (value: unknown): Term => ({ value: Odrl.key(Odrl.term(value)), label: Odrl.label(value) });

/** The rules of one kind; the duties of a permission are obligations too. */
const rulesOf = (offers: DspNode[], kind: RuleKind): DspNode[] =>
  offers.flatMap((offer) => [
    ...Odrl.list<DspNode>(offer[kind]),
    ...(kind === "obligation" ? Odrl.list<DspNode>(offer.permission).flatMap((p) => Odrl.list<DspNode>(p.duty)) : []),
  ]);

/** An action as published: a term, or a node with the term in `rdf:value` and its refinements. */
const actionTerm = (action: unknown): unknown =>
  action && typeof action === "object" && !("@id" in action)
    ? ((action as DspNode)["rdf:value"] ?? (action as DspNode).value ?? action)
    : action;

/** The actions the offers permit, prohibit or oblige to. */
export const actionsOf = (offers: DspNode[], kind: RuleKind): Term[] =>
  rulesOf(offers, kind).flatMap((rule) => Odrl.list(rule.action).map((action) => odrlTerm(actionTerm(action))));

/** Single constraints, taken out of the logical ones that group them. */
const flatten = (constraint: DspNode): DspNode[] => {
  const operator = LOGICAL.find((key) => constraint[key] !== undefined);
  if (!operator) return [constraint];
  return Odrl.list<DspNode>(constraint[operator]?.["@list"] ?? constraint[operator]).flatMap(flatten);
};

/** Every constraint of the offers, on the rules and on their actions. */
const constraintsOf = (offers: DspNode[]): DspNode[] =>
  (["permission", "prohibition", "obligation"] as const)
    .flatMap((kind) => rulesOf(offers, kind))
    .flatMap((rule) => [
      ...Odrl.list<DspNode>(rule.constraint),
      ...Odrl.list<DspNode>(rule.action).flatMap((action) => Odrl.list<DspNode>(action?.refinement)),
    ])
    .flatMap(flatten)
    .filter((constraint) => constraint?.leftOperand !== undefined);

/** What the offers put conditions on (`purpose`, `dateTime`, `count`…). */
export const operandsOf = (offers: DspNode[]): Term[] =>
  constraintsOf(offers).map((constraint) => odrlTerm(constraint.leftOperand));

/** The whole conditions of the offers, as `count ≤ 5`. */
export const conditionsOf = (offers: DspNode[]): Term[] =>
  constraintsOf(offers).map(({ leftOperand, operator, rightOperand }) => {
    const [left, relation, right] = [odrlTerm(leftOperand), odrlTerm(operator), odrlTerm(rightOperand)];
    const symbol = OPERATORS[relation.label] ?? relation.label;
    return {
      value: `${left.value} ${relation.value} ${Odrl.term(rightOperand)}`,
      label: `${left.label} ${symbol} ${right.label}`,
    };
  });
