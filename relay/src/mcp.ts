// The MCP server Claude / ChatGPT talk to: read tools over the phone's snapshot, write tools that queue
// changes for the phone. Stateless Streamable HTTP with JSON responses, one server per request.
import { McpServer } from '@modelcontextprotocol/sdk/server/mcp.js';
import { WebStandardStreamableHTTPServerTransport } from '@modelcontextprotocol/sdk/server/webStandardStreamableHttp.js';
import { z } from 'zod';
import { OpError, resolve, type View } from './rules';
import type { Space } from './space';
import { WEIGHT_SECTIONS, type Op, type SessionDto, type SessionFields, type WorkoutRow } from './types';
import { possibleLoads } from './weights';

export const SERVER_NAME = 'MyHealth training planner';

const INSTRUCTIONS = `You are planning training in the owner's MyHealth app (Android / iPhone).
- Start with get_overview, then get_calendar for the weeks you plan.
- The app measures load in AU (session RPE x minutes x 0.3, close to TRIMP). Fitness = 42-day average load (CTL),
  fatigue = 7-day (ATL); ACWR = acute:chronic ratio, keep it about 0.8-1.3 and raise weekly load by at most ~10%.
- A strength session that runs a workout gets its load from the workout's sets, not its duration: each set counts
  0.3 x effort x (work + rest) minutes, squats, hinges and lunges more, isolation and core less, warm-ups little. A
  done strength session counts its logged sets and how they felt, not heart rate. More sets or longer rests = more AU.
- Calendar events (matches, team training, imported calendars) and locked or done sessions are fixed: plan around them.
- You may create exercises, workouts and planned sessions; change or delete workouts you created and planned sessions
  marked changeable. Never touch the owner's own workouts: create new ones instead.
- You may correct exercises with update_exercise. byAi: true marks the ones you created; change the owner's own
  exercises (source "mine") only when the owner asks. Built-in and family-shared exercises stay as they are.
- Changes are applied on the phone when the app syncs (on open, and in the background); until then they show as
  pending. get_sync_status shows what the phone applied or refused, with the reason.
- Give each session a short rationale: the owner sees it in the app.
- Workouts from a training video (e.g. YouTube): take the moves from its title, description, chapters or transcript
  (or a list the user pastes), reuse matching exercises from list_exercises, create only the missing ones, and pass
  videoUrl with create_workout so the app links the video.
- Weights: get_equipment shows the owner's plates, dumbbells and kettlebells at home and at the gym and every load they
  make. Dumbbell and kettlebell loads are per implement (one dumbbell); a dumbbell exercise's implements says 2 (a
  pair) or 1, a kettlebell exercise uses one kettlebell. dumbbellPair / kettlebellPair list only loads the owner has two
  of; without such a list, plan one-implement work, never a pair.
  Give each workout a place (HOME or GYM); its loads are rounded to the weights there and the result names each change.
- Call set_weights only with what the owner told you they have; never guess their weights. count is how many of that
  weight they have: one of each unless they say pairs.
- Strength levels come from the owner's sessions: marking a workout done logs its sets at the workout's loads and reps,
  and what was done plus the feedback (too easy, easy, hard, too hard) sets each exercise's level (strength progress in
  get_training_status) and that workout's next loads and reps. You don't set levels: plan from them, and read a
  workout again before update_workout, since a session may have changed it.
- Mark warm-up rows with warmup: true (rows keep it only when you pass it again in update_workout). Warm-ups are
  ticked off but never rated, never set a level and never change; put them first.`;

type Text = { content: { type: 'text'; text: string }[]; isError?: boolean };

const ok = (value: unknown): Text => ({ content: [{ type: 'text', text: JSON.stringify(value) }] });
const err = (message: string): Text => ({ content: [{ type: 'text', text: message }], isError: true });

export async function handleMcp(request: Request, space: Space): Promise<Response> {
  const server = buildServer(space);
  const transport = new WebStandardStreamableHTTPServerTransport({ sessionIdGenerator: undefined, enableJsonResponse: true });
  await server.connect(transport);
  return transport.handleRequest(request);
}

const newAiId = () => 'ai-' + crypto.randomUUID().replace(/-/g, '').slice(0, 10);
const newOpId = () => crypto.randomUUID();

const READ = { readOnlyHint: true, openWorldHint: false } as const;
const WRITE = { readOnlyHint: false, destructiveHint: false, openWorldHint: false } as const;
const DELETE = { readOnlyHint: false, destructiveHint: true, openWorldHint: false } as const;

const rowSchema = z.object({
  exerciseId: z.string().describe('Exercise id from list_exercises, or the ai-… id of one you created'),
  sets: z.number().int(),
  reps: z.number().int().optional().describe('Reps per set (not for timed exercises)'),
  seconds: z.number().int().optional().describe('Seconds per set, for timed exercises'),
  loadKg: z.number().optional().describe('kg; for dumbbells and kettlebells the weight of one. Rounded to a load the weights at the workout\'s place make'),
  restSec: z.number().int().optional(),
  note: z.string().optional(),
  sourceLine: z.string().optional().describe('For a video workout: the line of the video text this row came from, e.g. "0:45 Glute bridge x15"'),
  warmup: z.boolean().optional().describe('true for a warm-up row: the owner ticks its sets, but it is never rated, never sets a level and keeps its numbers'),
  supersetGroup: z.string().optional().describe('Optional superset group label such as "A" or "B" linking paired rows'),
});

const workoutLeafStepSchema = z.object({
  kind: z.string().describe('WARMUP, WORK, RECOVERY, COOLDOWN, REST'),
  repeat: z.number().int().optional(),
  durationSec: z.number().int().optional(),
  distanceMeters: z.number().optional(),
  target: z.string().optional().describe('NONE, ZONE, PACE, POWER, RPE'),
  zone: z.number().int().optional(),
  paceLowSecPerKm: z.number().int().optional(),
  paceHighSecPerKm: z.number().int().optional(),
  powerLowW: z.number().int().optional(),
  powerHighW: z.number().int().optional(),
  note: z.string().optional(),
});

const workoutStepSchema = workoutLeafStepSchema.extend({
  children: z.array(workoutLeafStepSchema).optional().describe('For REPEAT steps (one nesting level max)'),
});

const workoutStructureSchema = z.object({
  version: z.number().int().optional(),
  templateId: z.string().optional(),
  steps: z.array(workoutStepSchema),
});

const videoShape = {
  videoUrl: z.string().optional().describe('The training video this workout follows (https, e.g. a YouTube link). The app shows a Watch button on the workout and its sessions.'),
  videoTitle: z.string().optional().describe('The video\'s title'),
  videoMinutes: z.number().int().optional().describe('The video\'s length in minutes; the workout then counts this long'),
  sourceText: z.string().optional().describe('The text you took the exercises from: description, chapter list or transcript excerpt (up to 5000 characters)'),
};

const weightCount = z.object({
  kg: z.number().describe('Weight of one piece in kg'),
  count: z.number().int().describe('How many of this weight'),
});

const placeField = z.string().optional().describe('HOME or GYM: whose weights the loads are rounded to. Default: HOME once home weights exist, else GYM');

const sessionShape = {
  day: z.string().optional().describe('YYYY-MM-DD'),
  start: z.string().optional().describe('HH:MM, or "" for no time'),
  sport: z.string().optional().describe('One of the sports in get_overview.vocab.sports'),
  sessionType: z.string().optional().describe('One of the session types for that sport; default is the first'),
  intensity: z.string().optional().describe('RECOVERY, LOW, MODERATE, HIGH or MAX'),
  durationMin: z.number().int().optional(),
  distanceKm: z.number().optional(),
  pace: z.string().optional().describe('Target pace m:ss per km'),
  workout: z.string().optional().describe('Workout id (w12 or ai-…) for a strength or mobility session; "" for none'),
  description: z.string().optional().describe('What to do, e.g. "6 x 3 min at 10k pace, 2 min jog"'),
  rationale: z.string().optional().describe('Why this session, shown to the owner'),
  structure: workoutStructureSchema.optional().describe('Optional structured interval steps (warmup, repeat blocks, cooldown)'),
};

function buildServer(space: Space): McpServer {
  const server = new McpServer({ name: SERVER_NAME, version: '1.0.0' }, { instructions: INSTRUCTIONS });

  const withView = (fn: (view: View) => unknown): Text => {
    const view = space.view();
    if (!view) return err('The phone has not synced yet. Ask the owner to open MyHealth › More › AI planning.');
    try {
      return ok(fn(view));
    } catch (e) {
      if (e instanceof OpError) return err(e.message);
      throw e;
    }
  };

  const submit = (ops: { op: Op; summary: string }[], result: unknown, after?: () => object): Text => {
    try {
      const { rounded } = space.submit(ops);
      return ok({
        ...(result as object),
        status: 'pending',
        note: 'Applied on the phone at its next sync.',
        ...(rounded.length ? { loadsRounded: rounded } : {}),
        ...(after ? after() : {}),
      });
    } catch (e) {
      if (e instanceof OpError) return err(e.message);
      throw e;
    }
  };

  // --- overview ---------------------------------------------------------------------------------

  server.registerTool(
    'get_overview',
    {
      title: 'Overview',
      description: 'The owner\'s planning context: today on the phone, goals, sports, equipment, the planning window, data groups shared, when the phone last synced, and the values every field accepts (vocab).',
      annotations: READ,
    },
    () => withView((v) => {
      const s = v.snapshot;
      const status = space.status();
      return {
        today: s.today,
        phoneSyncedAt: status.snapshotAt ? new Date(status.snapshotAt).toISOString() : null,
        pendingChanges: status.pending,
        dataGroups: s.groups,
        window: s.window,
        goals: s.goals,
        sports: s.sports,
        equipment: v.equipment,
        counts: {
          exercises: v.exercises.length,
          workouts: v.workouts.length,
          sessionsAhead: v.sessions.filter((x) => x.day >= s.today).length,
          eventsAhead: s.events.filter((x) => x.day >= s.today).length,
        },
        vocab: s.vocab,
      };
    }),
  );

  // --- exercises and equipment ------------------------------------------------------------------

  server.registerTool(
    'list_exercises',
    {
      title: 'List exercises',
      description: 'Exercises the owner can use. source: catalog = built into the app; mine = made by the owner; ai = made by you (byAi: true); family = shared by a family member (read-only). editable = update_exercise may change it. Filter by text, muscle, equipment, pattern or source.',
      inputSchema: {
        query: z.string().optional(),
        muscle: z.string().optional(),
        equipment: z.string().optional(),
        pattern: z.string().optional(),
        source: z.enum(['catalog', 'mine', 'ai', 'family']).optional(),
        onlyMyEquipment: z.boolean().optional().describe('Only exercises the owner\'s equipment allows'),
        limit: z.number().int().optional(),
      },
      annotations: READ,
    },
    (a) => withView((v) => {
      const q = a.query?.toLowerCase().trim();
      const up = (s?: string) => s?.trim().toUpperCase().replace(/[ -]/g, '_');
      const rows = v.exercises.filter((e) =>
        (!q || e.name.toLowerCase().includes(q) || e.id.toLowerCase().includes(q)) &&
        (!a.muscle || e.primary.includes(up(a.muscle)!) || e.secondary.includes(up(a.muscle)!)) &&
        (!a.equipment || e.equipment === up(a.equipment)) &&
        (!a.pattern || e.pattern === up(a.pattern)) &&
        (!a.source || e.source === a.source) &&
        (!a.onlyMyEquipment || v.equipment.includes(e.equipment)));
      const limit = Math.min(Math.max(a.limit ?? 100, 1), 300);
      return { total: rows.length, exercises: rows.slice(0, limit) };
    }),
  );

  server.registerTool(
    'get_exercise',
    { title: 'Get exercise', description: 'One exercise by id.', inputSchema: { id: z.string() }, annotations: READ },
    (a) => withView((v) => v.exercises.find((e) => e.id === resolve(v, a.id)) ?? `No exercise ${a.id}.`),
  );

  server.registerTool(
    'create_exercise',
    {
      title: 'Create exercise',
      description: 'Adds an exercise to the owner\'s own list, for workouts. Check list_exercises first: an exercise with the same name is refused. Returns its ai-… id, usable in workouts right away.',
      inputSchema: {
        name: z.string(),
        primary: z.array(z.string()).describe('Primary muscles (vocab.muscles)'),
        secondary: z.array(z.string()).optional(),
        equipment: z.string().optional().describe('vocab.equipment; default BODYWEIGHT'),
        pattern: z.string().optional().describe('vocab.patterns; default OTHER'),
        timed: z.boolean().optional().describe('Done for seconds instead of reps (planks, holds)'),
        oneSided: z.boolean().optional(),
        notes: z.string().optional().describe('How to do it'),
      },
      annotations: WRITE,
    },
    (a) => {
      const aiId = newAiId();
      return submit([{ op: { type: 'create_exercise', opId: newOpId(), aiId, ...a }, summary: `Create exercise ${a.name}` }], { id: aiId });
    },
  );

  server.registerTool(
    'update_exercise',
    {
      title: 'Correct exercise',
      description: 'Corrects an editable exercise (source "ai" or "mine"): name, muscles, equipment, pattern, timed, one side, notes. Fields left out stay; notes "" clears them. '
        + 'Built-in (catalog) and family exercises cannot be changed. Exercises with byAi: true are the ones you created; change the owner\'s own ("mine") only when the owner asks for it. '
        + 'The owner can undo every change in the app.',
      inputSchema: {
        id: z.string().describe('Exercise id from list_exercises, or the ai-… id you got from create_exercise'),
        name: z.string().optional(),
        primary: z.array(z.string()).optional().describe('Replaces the primary muscles (vocab.muscles)'),
        secondary: z.array(z.string()).optional().describe('Replaces the secondary muscles'),
        equipment: z.string().optional(),
        pattern: z.string().optional(),
        timed: z.boolean().optional().describe('Only while no workout uses the exercise'),
        oneSided: z.boolean().optional(),
        notes: z.string().optional(),
      },
      annotations: WRITE,
    },
    ({ id, ...fields }) => submit([{ op: { type: 'update_exercise', opId: newOpId(), ref: id, ...fields }, summary: `Correct exercise ${id}` }], { id }),
  );

  server.registerTool(
    'get_equipment',
    {
      title: 'My equipment',
      description: 'The equipment the owner has (kinds, and every kind the app knows), their weights at home and at the gym, and every load those weights make.',
      annotations: READ,
    },
    () => withView((v) => ({
      equipment: v.equipment,
      allOptions: v.snapshot.vocab.equipment,
      ...(v.weights
        ? {
          weights: v.weights,
          possibleLoads: { home: possibleLoads(v.weights.home), gym: possibleLoads(v.weights.gym) },
          about: 'A missing section means the fixed steps (barbell, machine, cable 2.5 kg; dumbbell, kettlebell 1 kg) and no list. '
            + 'possibleLoads are per implement: dumbbellPair / kettlebellPair need two alike and list only the weights the owner has two of '
            + '(left out when there is no pair), dumbbellSingle / kettlebellSingle one. A kettlebell exercise uses one kettlebell. '
            + 'Workout loads are rounded to the list of the workout\'s place.',
        }
        : { about: 'The phone runs a MyHealth version before 0.14.0: no weights yet.' }),
    })),
  );

  server.registerTool(
    'set_equipment',
    {
      title: 'Set my equipment',
      description: 'Replaces the owner\'s equipment list (bodyweight is always included). Only when the owner told you what they have.',
      inputSchema: { equipment: z.array(z.string()) },
      annotations: WRITE,
    },
    (a) => submit([{ op: { type: 'set_equipment', opId: newOpId(), equipment: a.equipment }, summary: `Set equipment: ${a.equipment.join(', ')}` }], {}),
  );

  server.registerTool(
    'set_weights',
    {
      title: 'Set my weights',
      description: 'The owner\'s weights at one place (HOME or GYM), so suggested and planned loads are ones they can make. '
        + 'A section you give replaces that section; sections in remove (or null) go back to the fixed steps; the others stay. '
        + 'Only with what the owner told you they have. Returns the loads the weights make.',
      inputSchema: {
        place: z.string().describe('HOME or GYM'),
        barbell: z.object({
          bars: z.array(z.number()).optional().describe('Bar weights in kg, e.g. [20] or [20, 10] with an EZ bar; default one 20 kg bar'),
          plates: z.array(weightCount).describe('Every barbell plate, e.g. {kg: 5, count: 4} = four 5 kg plates (two a side)'),
        }).nullable().optional(),
        dumbbells: z.object({
          fixed: z.array(weightCount).optional().describe('Fixed dumbbells: {kg: 12, count: 2} = a pair of 12s'),
          handles: z.array(weightCount).optional().describe('Adjustable handles, empty: {kg: 2, count: 2}'),
          plates: z.array(weightCount).optional().describe('Every plate for the handles (a pair shares them)'),
          useBarbellPlates: z.boolean().optional().describe('The handles take the barbell plates (leave plates out)'),
        }).nullable().optional(),
        kettlebells: z.array(weightCount).nullable().optional().describe('{kg: 16, count: 1} = one 16 kg kettlebell; count 2 only when the owner has two of that weight'),
        medicineBalls: z.array(weightCount).nullable().optional(),
        machineStepKg: z.number().nullable().optional().describe('Weight-stack step of the machines, e.g. 5'),
        cableStepKg: z.number().nullable().optional().describe('Weight-stack step of the cables'),
        remove: z.array(z.string()).optional().describe(`Sections back to the fixed steps: ${WEIGHT_SECTIONS.join(', ')}`),
      },
      annotations: WRITE,
    },
    (a) => {
      const remove = [...(a.remove ?? [])];
      const op: Record<string, unknown> = { type: 'set_weights', opId: newOpId(), place: a.place };
      for (const k of WEIGHT_SECTIONS) {
        if (a[k] === null) remove.push(k);
        else if (a[k] !== undefined) op[k] = a[k];
      }
      if (remove.length) op.remove = remove;
      const named = WEIGHT_SECTIONS.filter((k) => a[k] != null);
      const summary = `Set my weights (${String(a.place).toLowerCase()}): ${[...named, ...remove.map((r) => `no ${r}`)].join(', ')}`;
      return submit([{ op: op as Op, summary }], { place: a.place }, () => {
        const w = space.view()?.weights;
        const at = String(a.place).trim().toUpperCase() === 'HOME' ? w?.home : w?.gym;
        return { weights: at, possibleLoads: possibleLoads(at) };
      });
    },
  );

  // --- workouts ---------------------------------------------------------------------------------

  server.registerTool(
    'list_workouts',
    { title: 'List workouts', description: 'Strength, mobility and video workouts, with estimated minutes. byAi = you created it and may change it.', annotations: READ },
    () => withView((v) => v.workouts.map(({ rows, ...w }) => ({ ...w, exercises: rows.length }))),
  );

  server.registerTool(
    'get_workout',
    { title: 'Get workout', description: 'One workout with its exercises, sets and reps.', inputSchema: { id: z.string() }, annotations: READ },
    (a) => withView((v) => {
      const w = v.workouts.find((x) => x.id === resolve(v, a.id));
      if (!w) return `No workout ${a.id}.`;
      return { ...w, rows: w.rows.map((r) => ({ ...r, name: v.exercises.find((e) => e.id === resolve(v, r.exerciseId))?.name })) };
    }),
  );

  server.registerTool(
    'create_workout',
    {
      title: 'Create workout',
      description: 'A new strength or mobility workout from exercises (ids from list_exercises). Plan it on a day with schedule_sessions (workout = the returned id). '
        + 'From a training video (e.g. YouTube): read its title, description, chapters or transcript; match each move to list_exercises (search by name and synonyms) and create_exercise only for moves that are really missing; '
        + 'then pass videoUrl (and videoTitle, videoMinutes, sourceText, and per row sourceLine) so the workout links the video. If you cannot read the video, ask the user to paste its exercise list.',
      inputSchema: {
        name: z.string(),
        kind: z.string().optional().describe('vocab.workoutKinds: FULL, UPPER, LOWER, CORE, CUSTOM, MOBILITY_…'),
        rows: z.array(rowSchema),
        notes: z.string().optional(),
        place: placeField,
        ...videoShape,
      },
      annotations: WRITE,
    },
    (a) => {
      const aiId = newAiId();
      return submit([{ op: { type: 'create_workout', opId: newOpId(), aiId, name: a.name, kind: a.kind, rows: a.rows as WorkoutRow[], notes: a.notes, videoUrl: a.videoUrl, videoTitle: a.videoTitle, videoMinutes: a.videoMinutes, sourceText: a.sourceText, place: a.place }, summary: `Create ${a.videoUrl ? 'video ' : ''}workout ${a.name}` }], { id: aiId });
    },
  );

  server.registerTool(
    'update_workout',
    {
      title: 'Update workout',
      description: 'Changes a workout you created (byAi). Fields left out stay; rows, when given, replace all rows. videoUrl "" removes the video link. '
        + 'A new place (HOME or GYM) rounds the loads to the weights there.',
      inputSchema: {
        id: z.string(), name: z.string().optional(), kind: z.string().optional(), rows: z.array(rowSchema).optional(), notes: z.string().optional(),
        place: z.string().optional().describe('HOME or GYM; left out keeps the workout\'s place'), ...videoShape,
      },
      annotations: WRITE,
    },
    (a) => submit([{ op: { type: 'update_workout', opId: newOpId(), ref: a.id, name: a.name, kind: a.kind, rows: a.rows as WorkoutRow[] | undefined, notes: a.notes, videoUrl: a.videoUrl, videoTitle: a.videoTitle, videoMinutes: a.videoMinutes, sourceText: a.sourceText, place: a.place }, summary: `Update workout ${a.id}` }], { id: a.id }),
  );

  server.registerTool(
    'delete_workout',
    { title: 'Delete workout', description: 'Deletes a workout you created that no session uses.', inputSchema: { id: z.string() }, annotations: DELETE },
    (a) => submit([{ op: { type: 'delete_workout', opId: newOpId(), ref: a.id }, summary: `Delete workout ${a.id}` }], { id: a.id }),
  );

  // --- calendar ---------------------------------------------------------------------------------

  server.registerTool(
    'get_calendar',
    {
      title: 'Calendar',
      description: 'Planned sessions (locked / changeable / done), fixed calendar events and done activities between two days (default: today and the next 14 days). The phone shares 4 weeks back to 12 weeks ahead.',
      inputSchema: { from: z.string().optional().describe('YYYY-MM-DD'), to: z.string().optional().describe('YYYY-MM-DD') },
      annotations: READ,
    },
    (a) => withView((v) => {
      const s = v.snapshot;
      const from = a.from ?? s.today;
      const to = a.to ?? addDays(s.today, 14);
      const inRange = (d: string) => d >= from && d <= to;
      const workoutName = (id?: string) => (id ? v.workouts.find((w) => w.id === id)?.name : undefined);
      return {
        from, to,
        sessions: v.sessions.filter((x) => inRange(x.day)).sort(byDay).map((x) => ({ ...x, workoutName: workoutName(x.workout) })),
        events: v.events.filter((x) => inRange(x.day)),
        activities: s.activities.filter((x) => inRange(x.day)),
      };
    }),
  );

  server.registerTool(
    'schedule_sessions',
    {
      title: 'Schedule sessions',
      description: 'Adds planned sessions (all or none). Each needs day and sport (or a workout). Returns their ai-… ids.',
      inputSchema: { sessions: z.array(z.object(sessionShape)).min(1).max(60) },
      annotations: WRITE,
    },
    (a) => {
      const items = a.sessions.map((f) => ({ aiId: newAiId(), f: f as SessionFields }));
      return submit(
        items.map(({ aiId, f }) => ({ op: { type: 'schedule_session', opId: newOpId(), aiId, session: f }, summary: `Schedule ${f.sessionType ?? f.sport ?? 'session'} on ${f.day}` })),
        { ids: items.map((i) => i.aiId) },
      );
    },
  );

  server.registerTool(
    'update_session',
    {
      title: 'Update session',
      description: 'Changes a planned session marked changeable (not locked, not done, not past). Fields left out stay.',
      inputSchema: { id: z.string().describe('s34 or ai-…'), ...sessionShape },
      annotations: WRITE,
    },
    ({ id, ...f }) => submit([{ op: { type: 'update_session', opId: newOpId(), ref: id, session: f as SessionFields }, summary: `Update session ${id}` }], { id }),
  );

  server.registerTool(
    'delete_session',
    { title: 'Delete session', description: 'Removes a planned session marked changeable.', inputSchema: { id: z.string() }, annotations: DELETE },
    (a) => submit([{ op: { type: 'delete_session', opId: newOpId(), ref: a.id }, summary: `Delete session ${a.id}` }], { id: a.id }),
  );

  server.registerTool(
    'create_calendar_event',
    {
      title: 'Create calendar event',
      description: 'Adds a manual calendar event (race, match, appointment, custom). Never touches imported device calendars; fully undoable.',
      inputSchema: {
        day: z.string().describe('YYYY-MM-DD'),
        title: z.string(),
        eventType: z.string().optional().describe('SOCCER_MATCH, SOCCER_TRAINING, RACE, WORK, TRAVEL, APPOINTMENT, CUSTOM'),
        start: z.string().optional().describe('HH:MM'),
        durationMin: z.number().int().optional(),
        sport: z.string().optional(),
        isKeyEvent: z.boolean().optional(),
        note: z.string().optional(),
      },
      annotations: WRITE,
    },
    (a) => {
      const aiId = newAiId();
      return submit(
        [{
          op: {
            type: 'create_calendar_event',
            opId: newOpId(),
            aiId,
            day: a.day,
            title: a.title,
            eventType: a.eventType ?? 'CUSTOM',
            start: a.start,
            durationMin: a.durationMin,
            sport: a.sport,
            isKeyEvent: a.isKeyEvent,
            note: a.note,
          },
          summary: `Add event ${a.title} on ${a.day}`,
        }],
        { id: aiId },
      );
    },
  );

  // --- nutrition (Plan 07, opt-in NUTRITION group) ----------------------------------------------

  const nutritionOff = 'Not shared: the owner has not enabled the Nutrition data group in MyHealth › More › AI planning.';

  server.registerTool(
    'get_nutrition_status',
    {
      title: 'Nutrition status',
      description: 'Daily nutrition targets vs logged intake & water when the owner enabled the Nutrition group.',
      inputSchema: { from: z.string().optional().describe('YYYY-MM-DD'), to: z.string().optional().describe('YYYY-MM-DD') },
      annotations: READ,
    },
    (a) => withView((v) => {
      const s = v.snapshot;
      if (!s.groups.includes('NUTRITION') || !s.nutrition) return nutritionOff;
      const from = a.from ?? addDays(s.today, -14);
      const to = a.to ?? addDays(s.today, 7);
      const inRange = (d: string) => d >= from && d <= to;
      return {
        from,
        to,
        targets: s.nutrition.targets.filter((t) => inRange(t.day)),
        intake: s.nutrition.intake.filter((i) => inRange(i.day)),
      };
    }),
  );

  server.registerTool(
    'list_meal_templates',
    {
      title: 'List meal templates',
      description: 'Active meal templates (recipes) with per-serving calories & macros when the Nutrition group is shared.',
      inputSchema: { query: z.string().optional(), slot: z.string().optional() },
      annotations: READ,
    },
    (a) => withView((v) => {
      if (!v.snapshot.groups.includes('NUTRITION') || !v.snapshot.nutrition) return nutritionOff;
      const q = a.query?.toLowerCase().trim();
      const slot = a.slot?.toUpperCase().trim();
      const rows = v.mealTemplates.filter((t) =>
        (!q || t.name.toLowerCase().includes(q) || (t.ingredients ?? []).some((i) => i.toLowerCase().includes(q))) &&
        (!slot || t.defaultSlot === slot));
      return { total: rows.length, templates: rows };
    }),
  );

  server.registerTool(
    'list_ingredients',
    {
      title: 'List ingredients',
      description: 'Top/favorite ingredients in the owner\'s nutrition library when the Nutrition group is shared.',
      inputSchema: { query: z.string().optional() },
      annotations: READ,
    },
    (a) => withView((v) => {
      if (!v.snapshot.groups.includes('NUTRITION') || !v.snapshot.nutrition) return nutritionOff;
      const q = a.query?.toLowerCase().trim();
      const rows = v.snapshot.nutrition.ingredients.filter((i) =>
        !q || i.name.toLowerCase().includes(q) || (i.brand ?? '').toLowerCase().includes(q));
      return { total: rows.length, ingredients: rows };
    }),
  );

  server.registerTool(
    'create_meal_template',
    {
      title: 'Create meal template',
      description: 'Creates a reusable meal template from existing ingredient ids (from list_ingredients). Undoable on the phone.',
      inputSchema: {
        name: z.string(),
        servings: z.number().optional().describe('Number of servings the recipe yields (default 1)'),
        defaultSlot: z.string().optional().describe('BREAKFAST, LUNCH, DINNER, SNACK, PRE_WORKOUT, POST_WORKOUT'),
        note: z.string().optional(),
        items: z.array(z.object({
          ingredientId: z.number().int(),
          quantity: z.number(),
          unit: z.string().optional().describe('G, ML, PIECE, SERVING (default G)'),
        })).min(1).max(40),
      },
      annotations: WRITE,
    },
    (a) => {
      const aiId = newAiId();
      return submit(
        [{
          op: { type: 'create_meal_template', opId: newOpId(), aiId, name: a.name, servings: a.servings, defaultSlot: a.defaultSlot, note: a.note, items: a.items },
          summary: `Create meal template ${a.name}`,
        }],
        { id: aiId },
      );
    },
  );

  server.registerTool(
    'log_meal',
    {
      title: 'Plan or log meal',
      description: 'Logs/plans a meal on a day & slot using either an existing templateRef (m12 or ai-…) or quick-add name + kcal/macros. Undoable.',
      inputSchema: {
        day: z.string().describe('YYYY-MM-DD'),
        slot: z.string().describe('BREAKFAST, LUNCH, DINNER, SNACK, PRE_WORKOUT, DURING_WORKOUT, POST_WORKOUT'),
        templateRef: z.string().optional().describe('Meal template id (m12 or ai-…)'),
        servings: z.number().optional().describe('Servings (default 1)'),
        name: z.string().optional().describe('Meal name (required when templateRef is omitted)'),
        kcal: z.number().optional().describe('Total kcal (required when templateRef is omitted)'),
        proteinG: z.number().optional(),
        carbsG: z.number().optional(),
        fatG: z.number().optional(),
        note: z.string().optional(),
      },
      annotations: WRITE,
    },
    (a) => {
      const aiId = newAiId();
      return submit(
        [{
          op: { type: 'log_meal', opId: newOpId(), aiId, day: a.day, slot: a.slot, templateRef: a.templateRef, servings: a.servings, name: a.name, kcal: a.kcal, proteinG: a.proteinG, carbsG: a.carbsG, fatG: a.fatG, note: a.note },
          summary: `Plan meal ${a.name ?? a.templateRef ?? a.slot} on ${a.day}`,
        }],
        { id: aiId },
      );
    },
  );

  // --- status -----------------------------------------------------------------------------------

  server.registerTool(
    'get_training_status',
    {
      title: 'Training status',
      description: 'Load (daily load, fitness, fatigue, ACWR, recovery) and strength progress, body (age, HR, sleep, readiness) and cycle phase — whichever groups the owner shares.',
      annotations: READ,
    },
    () => withView((v) => {
      const s = v.snapshot;
      const off = 'Not shared: the owner turned this group off in the app.';
      const none = 'Shared, but the app has no data for it yet.';
      const pick = <T,>(group: string, value: T | undefined | null) => value ?? (s.groups.includes(group) ? none : off);
      return { load: pick('LOAD', s.load), body: pick('BODY', s.body), cycle: pick('CYCLE', s.cycle) };
    }),
  );

  server.registerTool(
    'get_sync_status',
    {
      title: 'Sync status',
      description: 'When the phone last synced, and your recent changes: pending (not on the phone yet), applied, or rejected with the reason.',
      annotations: READ,
    },
    () => {
      const st = space.status();
      return ok({
        phoneSyncedAt: st.snapshotAt ? new Date(st.snapshotAt).toISOString() : null,
        pending: st.pending,
        recent: space.recentOps(30).map((r) => ({ summary: r.summary, status: r.status, reason: r.reason, at: new Date(r.createdAt).toISOString() })),
      });
    },
  );

  return server;
}

function addDays(day: string, n: number): string {
  return new Date(Date.parse(day + 'T00:00:00Z') + n * 86_400_000).toISOString().slice(0, 10);
}

const byDay = (a: SessionDto, b: SessionDto) => (a.day + (a.start ?? '')).localeCompare(b.day + (b.start ?? ''));
