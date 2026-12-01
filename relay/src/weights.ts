// P29: the relay's copy of the phone's weights rules (Kotlin `EquipmentWeightsRules`, `LoadLadders`),
// so set_weights answers at once and workout loads are rounded the way the phone will round them.
// The phone decides; `test/relay.test.ts` checks this copy against the lists the phone puts in its
// snapshot (`possibleLoads`).
import type { DumbbellWeights, PlaceWeights, WeightCount } from './types';

/** Every comparison is in whole grams, as on the phone. */
export const grams = (kg: number): number => Math.round(kg * 1000);
const kg = (g: number): number => g / 1000;

const MAX_SIDE_G = grams(250);
const MAX_SUMS = 4000;
const DEFAULT_BAR_KG = 20;
/** The snapshot's lists stop at the lightest this many (Kotlin `AiSnapshotBuilder.MAX_LISTED_LOADS`). */
export const MAX_LISTED_LOADS = 200;

/** The loads one kind of equipment can make: a stack's step, or a sorted list of grams. */
export type Ladder = { stepG: number } | { loads: number[] };

/** 12 → "12", 2.5 → "2.5", 2.268 → "2.268" (Kotlin `AiOpPlanner.kgText`). */
export const kgText = (value: number): string => String(kg(grams(value)));

export function isEmpty(p: PlaceWeights | undefined): boolean {
  return !p || (p.barbell == null && p.dumbbells == null && p.kettlebells == null && p.medicineBalls == null &&
    p.machineStepKg == null && p.cableStepKg == null);
}

/**
 * Kotlin `LoadLadders.of`: `undefined` = no limit (the fixed steps). With `fallBackToOne` an exercise that needs more
 * implements than any size has falls back to one at a time; without it (the pair lists, P29.9) there is no ladder.
 */
export function ladderOf(p: PlaceWeights, equipment: string, implementsNeeded: number, fallBackToOne = true): Ladder | undefined {
  const one = fallBackToOne && implementsNeeded > 1;
  switch (equipment) {
    case 'BARBELL':
      return p.barbell ? discrete(barbell(p.barbell.bars ?? [], p.barbell.plates ?? [])) : undefined;
    case 'DUMBBELL': {
      const d = p.dumbbells;
      if (!d) return undefined;
      const plates = d.useBarbellPlates ? (p.barbell?.plates ?? []) : (d.plates ?? []);
      return discrete(dumbbells(d, plates, implementsNeeded)) ?? (one ? discrete(dumbbells(d, plates, 1)) : undefined);
    }
    case 'KETTLEBELL':
      return p.kettlebells ? (discrete(sized(p.kettlebells, implementsNeeded)) ?? (one ? discrete(sized(p.kettlebells, 1)) : undefined)) : undefined;
    case 'MEDICINE_BALL':
      return p.medicineBalls ? (discrete(sized(p.medicineBalls, implementsNeeded)) ?? (one ? discrete(sized(p.medicineBalls, 1)) : undefined)) : undefined;
    case 'MACHINE':
      return p.machineStepKg != null ? { stepG: Math.max(grams(p.machineStepKg), 1) } : undefined;
    case 'CABLE':
      return p.cableStepKg != null ? { stepG: Math.max(grams(p.cableStepKg), 1) } : undefined;
    default:
      return undefined;
  }
}

/** The closest load to [value]; a tie goes to the heavier one. */
export function nearest(ladder: Ladder, value: number): number {
  const g = grams(value);
  if ('stepG' in ladder) {
    const s = ladder.stepG;
    return kg(Math.max(s, Math.floor((2 * g + s) / (2 * s)) * s));
  }
  const loads = ladder.loads;
  const upper = loads.find((x) => x >= g);
  if (upper === undefined) return kg(loads[loads.length - 1]);
  let lower: number | undefined;
  for (const x of loads) if (x <= g) lower = x; else break;
  if (lower === undefined) return kg(upper);
  return kg(g - lower < upper - g ? lower : upper);
}

/** Kotlin `AiSnapshotBuilder.possibleLoads`: kind → loads (kg), for the kinds with a list. */
export function possibleLoads(p: PlaceWeights | undefined): Record<string, number[]> {
  const out: Record<string, number[]> = {};
  if (!p) return out;
  // A pair list only names loads the owner has two of; without a pair it is left out (P29.9).
  const put = (key: string, equipment: string, n: number) => {
    const l = ladderOf(p, equipment, n, false);
    if (l && 'loads' in l) out[key] = l.loads.slice(0, MAX_LISTED_LOADS).map(kg);
  };
  put('barbell', 'BARBELL', 1);
  put('dumbbellPair', 'DUMBBELL', 2);
  put('dumbbellSingle', 'DUMBBELL', 1);
  put('kettlebellPair', 'KETTLEBELL', 2);
  put('kettlebellSingle', 'KETTLEBELL', 1);
  put('medicineBall', 'MEDICINE_BALL', 1);
  return out;
}

function discrete(found: Set<number>): Ladder | undefined {
  return found.size ? { loads: [...found].sort((a, b) => a - b) } : undefined;
}

function barbell(bars: number[], plates: WeightCount[]): Set<number> {
  const sides = perSide(plates, 2);
  const found = new Set<number>();
  for (const bar of bars.length ? bars : [DEFAULT_BAR_KG]) {
    const barG = grams(bar);
    for (const side of sides) found.add(barG + 2 * side);
  }
  return found;
}

function dumbbells(d: DumbbellWeights, plates: WeightCount[], n: number): Set<number> {
  const found = new Set<number>();
  for (const f of d.fixed ?? []) if (f.count >= n) found.add(grams(f.kg));
  const usable = (d.handles ?? []).filter((h) => h.count >= n);
  if (usable.length) {
    const sides = perSide(plates, 2 * n);
    for (const h of usable) for (const side of sides) found.add(grams(h.kg) + 2 * side);
  }
  return found;
}

function sized(list: WeightCount[], n: number): Set<number> {
  return new Set(list.filter((x) => x.count >= n).map((x) => grams(x.kg)));
}

/**
 * Every per-side total (grams) the plates allow, each weight at most `count / divisor` times per
 * side. The same search as the phone, in the same order and with the same cap, so a set of odd
 * plates that hits the cap keeps the same totals on both sides.
 */
function perSide(plates: WeightCount[], divisor: number): number[] {
  const counts = new Map<number, number>();
  for (const p of plates) counts.set(grams(p.kg), (counts.get(grams(p.kg)) ?? 0) + p.count);
  const byWeight = [...counts.entries()]
    .map(([g, c]) => [g, Math.floor(c / divisor)] as const)
    .filter(([g, n]) => g > 0 && n > 0)
    .sort((a, b) => b[0] - a[0]);
  let sums = new Map<number, number>([[0, 0]]);
  for (const [plateG, most] of byWeight) {
    const next = new Map(sums);
    for (const [sum, used] of sums) {
      for (let k = 1; k <= most; k++) {
        const total = sum + k * plateG;
        if (total > MAX_SIDE_G) break;
        const known = next.get(total);
        if (known === undefined) {
          if (next.size < MAX_SUMS) next.set(total, used + k);
        } else if (used + k < known) {
          next.set(total, used + k);
        }
      }
    }
    sums = next;
  }
  return [...sums.keys()];
}

// --- validation and clean-up (Kotlin `EquipmentWeightsRules`) ----------------------------------

/** The first thing wrong with [p], or undefined. [l] = the snapshot's vocab limits. */
export function weightsProblem(p: PlaceWeights, l: Record<string, number>): string | undefined {
  const minKg = l.minWeightKg ?? 0.25;
  const maxKg = l.maxWeightKg ?? 200;
  const maxCount = l.maxWeightCount ?? 20;
  const maxEntries = l.maxWeightEntries ?? 20;
  const minStep = l.minStepKg ?? 0.25;
  const maxStep = l.maxStepKg ?? 25;
  const kgOk = (x: number) => typeof x === 'number' && x >= minKg && x <= maxKg;
  const list = (field: string, xs: WeightCount[] | undefined): string | undefined => {
    if (!xs) return undefined;
    if (xs.length > maxEntries) return `${field}: at most ${maxEntries} entries.`;
    const badKg = xs.find((x) => !kgOk(x.kg));
    if (badKg) return `${field}: ${badKg.kg} kg is outside ${minKg}–${maxKg} kg.`;
    const badCount = xs.find((x) => !(Number.isInteger(x.count) && x.count >= 1 && x.count <= maxCount));
    if (badCount) return `${field}: count must be 1–${maxCount} (got ${badCount.count}).`;
    return undefined;
  };
  if (p.barbell) {
    const bars = p.barbell.bars ?? [];
    if (bars.length > maxEntries) return `barbell.bars: at most ${maxEntries} bars.`;
    const bad = bars.find((b) => !kgOk(b));
    if (bad !== undefined) return `barbell.bars: ${bad} kg is outside ${minKg}–${maxKg} kg.`;
    const e = list('barbell.plates', p.barbell.plates);
    if (e) return e;
  }
  if (p.dumbbells) {
    const e = list('dumbbells.fixed', p.dumbbells.fixed) ?? list('dumbbells.handles', p.dumbbells.handles) ?? list('dumbbells.plates', p.dumbbells.plates);
    if (e) return e;
  }
  const e = list('kettlebells', p.kettlebells) ?? list('medicineBalls', p.medicineBalls);
  if (e) return e;
  const stepOk = (x: number) => typeof x === 'number' && x >= minStep && x <= maxStep;
  if (p.machineStepKg != null && !stepOk(p.machineStepKg)) return `machineStepKg must be ${minStep}–${maxStep} kg.`;
  if (p.cableStepKg != null && !stepOk(p.cableStepKg)) return `cableStepKg must be ${minStep}–${maxStep} kg.`;
  return undefined;
}

/** What the phone stores: grams precision, the same weight merged into one entry, light to heavy. */
export function normalise(p: PlaceWeights, maxCount = 20): PlaceWeights {
  const g3 = (x: number) => grams(x) / 1000;
  const merge = (xs: WeightCount[] | undefined): WeightCount[] => {
    const m = new Map<number, number>();
    for (const x of xs ?? []) m.set(g3(x.kg), (m.get(g3(x.kg)) ?? 0) + x.count);
    return [...m.entries()].map(([k, c]) => ({ kg: k, count: Math.min(c, maxCount) })).sort((a, b) => a.kg - b.kg);
  };
  const out: PlaceWeights = {};
  if (p.barbell) out.barbell = { bars: [...new Set((p.barbell.bars ?? []).map(g3))].sort((a, b) => a - b), plates: merge(p.barbell.plates) };
  if (p.dumbbells) {
    const d = p.dumbbells;
    out.dumbbells = { fixed: merge(d.fixed), handles: merge(d.handles), plates: d.useBarbellPlates ? [] : merge(d.plates), useBarbellPlates: !!d.useBarbellPlates };
  }
  if (p.kettlebells) out.kettlebells = merge(p.kettlebells);
  if (p.medicineBalls) out.medicineBalls = merge(p.medicineBalls);
  if (p.machineStepKg != null) out.machineStepKg = g3(p.machineStepKg);
  if (p.cableStepKg != null) out.cableStepKg = g3(p.cableStepKg);
  return out;
}
