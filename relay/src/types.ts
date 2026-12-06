// The phone's snapshot (Kotlin `AiSnapshot`) and the ops the relay queues (Kotlin `AiOp`).
// Field names match the Kotlin @Serializable classes exactly: they are the wire format.

export interface Vocab {
  muscles: string[];
  equipment: string[];
  patterns: string[];
  workoutKinds: string[];
  intensities: string[];
  sports: Record<string, string[]>;
  workoutSessionTypes: string[];
  typeIntensity: Record<string, string>;
  limits: Record<string, number>;
}

export interface ExerciseDto {
  id: string;
  name: string;
  primary: string[];
  secondary: string[];
  equipment: string;
  pattern: string;
  timed: boolean;
  oneSided: boolean;
  /** catalog = built into the app; mine = made by the owner; ai = made by you (the AI); family = shared by a family member. */
  source: 'catalog' | 'mine' | 'ai' | 'family';
  /** You created it. */
  byAi?: boolean;
  /** update_exercise may change it. */
  editable?: boolean;
  notes?: string;
  /** P29, dumbbell and kettlebell exercises: 2 = a pair, 1 = one implement. The load is one implement. */
  implements?: number;
  pending?: boolean;
}

export interface WorkoutRow {
  exerciseId: string;
  sets: number;
  reps?: number;
  seconds?: number;
  loadKg?: number;
  restSec?: number;
  note?: string;
  sourceLine?: string;
  warmup?: boolean;
  supersetGroup?: string;
}

export interface WorkoutStep {
  kind: string;
  repeat?: number;
  durationSec?: number;
  distanceMeters?: number;
  target?: string;
  zone?: number;
  paceLowSecPerKm?: number;
  paceHighSecPerKm?: number;
  powerLowW?: number;
  powerHighW?: number;
  children?: WorkoutStep[];
  note?: string;
}

export interface WorkoutStructure {
  version?: number;
  templateId?: string;
  steps: WorkoutStep[];
}

export interface MealTemplateItemSpec {
  ingredientId: number;
  quantity: number;
  unit?: string;
}

export interface NutritionTargetDto {
  day: string;
  dayType: string;
  kcal: number;
  proteinG: number;
  carbsG: number;
  fatG: number;
  fiberG: number;
  waterMl: number;
}

export interface DayIntakeDto {
  day: string;
  kcal: number;
  proteinG: number;
  carbsG: number;
  fatG: number;
  waterMl: number;
  slots?: Record<string, number>;
}

export interface MealTemplateDto {
  id: string;
  name: string;
  servings: number;
  defaultSlot?: string;
  kcalPerServing: number;
  proteinPerServing: number;
  carbsPerServing: number;
  fatPerServing: number;
  ingredients?: string[];
  byAi?: boolean;
  pending?: boolean;
}

export interface IngredientDto {
  id: number;
  name: string;
  brand?: string;
  basis: string;
  kcal: number;
  proteinG?: number;
  carbsG?: number;
  fatG?: number;
}

export interface NutritionDto {
  targets: NutritionTargetDto[];
  intake: DayIntakeDto[];
  templates: MealTemplateDto[];
  ingredients: IngredientDto[];
}

export interface WorkoutDto {
  id: string;
  name: string;
  kind: string;
  minutes: number;
  rows: WorkoutRow[];
  video: boolean;
  byAi: boolean;
  notes?: string;
  videoUrl?: string;
  videoTitle?: string;
  videoMinutes?: number;
  /** P29: HOME or GYM (absent from phones before 0.14.0). */
  place?: string;
  pending?: boolean;
}

export interface SessionFields {
  day?: string;
  start?: string;
  sport?: string;
  sessionType?: string;
  intensity?: string;
  durationMin?: number;
  distanceKm?: number;
  pace?: string;
  workout?: string;
  description?: string;
  rationale?: string;
  structure?: WorkoutStructure;
}

export interface SessionDto {
  id: string;
  day: string;
  start?: string;
  sport: string;
  sessionType: string;
  intensity: string;
  durationMin?: number;
  distanceKm?: number;
  pace?: string;
  loadAu?: number;
  workout?: string;
  description?: string;
  rationale?: string;
  status: string;
  locked: boolean;
  changeable: boolean;
  byAi: boolean;
  structure?: WorkoutStructure;
  pending?: boolean;
}

export interface Snapshot {
  version: number;
  generatedAtMillis: number;
  today: string;
  groups: string[];
  window: { from: string; to: string };
  sports: string[];
  equipment: string[];
  exercises: ExerciseDto[];
  workouts: WorkoutDto[];
  goals: unknown[];
  sessions: SessionDto[];
  events: { day: string; start?: string; title: string; type: string; sport?: string; intensity?: string; key: boolean; durationMin?: number }[];
  activities: { day: string; sport: string; durationMin: number; distanceKm?: number; loadAu?: number; avgHr?: number }[];
  links: Record<string, string>;
  load?: unknown;
  body?: unknown;
  cycle?: unknown;
  nutrition?: NutritionDto;
  vocab: Vocab;
  /** P29: absent from phones before 0.14.0. */
  weights?: Weights;
  possibleLoads?: Record<'home' | 'gym', Record<string, number[]>>;
}

// --- P29 my weights (Kotlin `EquipmentWeights`) --------------------------------------------------

export interface WeightCount {
  kg: number;
  count: number;
}

export interface BarbellWeights {
  /** Empty or absent = one 20 kg bar. */
  bars?: number[];
  plates?: WeightCount[];
}

export interface DumbbellWeights {
  fixed?: WeightCount[];
  handles?: WeightCount[];
  plates?: WeightCount[];
  useBarbellPlates?: boolean;
}

/** One place's weights; a missing section means the fixed steps. */
export interface PlaceWeights {
  barbell?: BarbellWeights;
  dumbbells?: DumbbellWeights;
  kettlebells?: WeightCount[];
  medicineBalls?: WeightCount[];
  machineStepKg?: number;
  cableStepKg?: number;
}

export interface Weights {
  home: PlaceWeights;
  gym: PlaceWeights;
}

export const WEIGHT_SECTIONS = ['barbell', 'dumbbells', 'kettlebells', 'medicineBalls', 'machineStepKg', 'cableStepKg'] as const;
export type WeightSection = (typeof WEIGHT_SECTIONS)[number];

export type Op =
  | { type: 'create_exercise'; opId: string; aiId: string; name: string; primary: string[]; secondary?: string[]; equipment?: string; pattern?: string; timed?: boolean; oneSided?: boolean; notes?: string }
  | { type: 'set_equipment'; opId: string; equipment: string[] }
  | { type: 'update_exercise'; opId: string; ref: string; name?: string; primary?: string[]; secondary?: string[]; equipment?: string; pattern?: string; timed?: boolean; oneSided?: boolean; notes?: string }
  | ({ type: 'set_weights'; opId: string; place: string; remove?: string[] } & PlaceWeights)
  | { type: 'create_workout'; opId: string; aiId: string; name: string; kind?: string; rows: WorkoutRow[]; notes?: string; videoUrl?: string; videoTitle?: string; videoMinutes?: number; sourceText?: string; place?: string }
  | { type: 'update_workout'; opId: string; ref: string; name?: string; kind?: string; rows?: WorkoutRow[]; notes?: string; videoUrl?: string; videoTitle?: string; videoMinutes?: number; sourceText?: string; place?: string }
  | { type: 'delete_workout'; opId: string; ref: string }
  | { type: 'schedule_session'; opId: string; aiId: string; session: SessionFields }
  | { type: 'update_session'; opId: string; ref: string; session: SessionFields }
  | { type: 'delete_session'; opId: string; ref: string }
  | { type: 'create_meal_template'; opId: string; aiId: string; name: string; servings?: number; defaultSlot?: string; note?: string; items: MealTemplateItemSpec[] }
  | { type: 'log_meal'; opId: string; aiId: string; day: string; slot: string; templateRef?: string; servings?: number; name?: string; kcal?: number; proteinG?: number; carbsG?: number; fatG?: number; note?: string }
  | { type: 'create_calendar_event'; opId: string; aiId: string; day: string; title: string; eventType?: string; start?: string; durationMin?: number; sport?: string; isKeyEvent?: boolean; note?: string };

export type OpStatus = 'pending' | 'applied' | 'rejected';

export interface Env {
  SPACE: DurableObjectNamespace<import('./space').Space>;
  OAUTH_KV: KVNamespace;
  /** Worker secret: required to register a phone's space. */
  REGISTRATION_KEY: string;
  OAUTH_PROVIDER: import('@cloudflare/workers-oauth-provider').OAuthHelpers;
}
