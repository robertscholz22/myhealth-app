import { describe, expect, it } from 'vitest';
import { possibleLoads } from '../src/weights';
import { auth, call, mcp, pairConnector, putSnapshot, register, REG_KEY, snapshot, tool } from './helpers';

async function connected() {
  const space = await register();
  expect((await putSnapshot(space.spaceToken)).status).toBe(200);
  const { accessToken } = await pairConnector(space.spaceToken);
  expect(accessToken).toBeTruthy();
  return { ...space, accessToken: accessToken! };
}

async function pull(token: string) {
  const res = await call('/v1/ops', { headers: auth(token) });
  return ((await res.json()) as { ops: { opId: string; op: any }[] }).ops;
}

async function ack(token: string, results: unknown[]) {
  return call('/v1/ack', { method: 'POST', headers: { ...auth(token), 'Content-Type': 'application/json' }, body: JSON.stringify({ results }) });
}

describe('registration and the app API', () => {
  it('needs the registration key', async () => {
    expect((await call('/v1/space', { method: 'POST' })).status).toBe(401);
    expect((await call('/v1/space', { method: 'POST', headers: auth('wrong-key-wrong-key-wrong-key-00') })).status).toBe(401);
    const space = await register();
    expect(space.spaceToken.startsWith(space.spaceId + '.')).toBe(true);
  });

  it('refuses unknown tokens and a token for another space', async () => {
    const a = await register();
    const b = await register();
    expect((await call('/v1/status', { headers: auth('nope') })).status).toBe(401);
    const forged = `${b.spaceId}.${a.spaceToken.split('.')[1]}`;
    expect((await call('/v1/status', { headers: auth(forged) })).status).toBe(401);
    expect((await call('/v1/status', { headers: auth(a.spaceToken) })).status).toBe(200);
    expect((await call('/v1/status', { headers: auth(REG_KEY) })).status).toBe(401);
  });

  it('stores a snapshot and reports status', async () => {
    const s = await register();
    expect((await putSnapshot(s.spaceToken)).status).toBe(200);
    const st = (await (await call('/v1/status', { headers: auth(s.spaceToken) })).json()) as any;
    expect(st.today).toBe('2026-12-01');
    expect(st.groups).toEqual(['BASICS', 'LOAD', 'BODY', 'CYCLE']);
    expect(st.pending).toBe(0);
    expect(st.connectors).toEqual([]);
  });

  it('refuses a snapshot over 1 MB and one that is not a snapshot', async () => {
    const s = await register();
    const big = { ...snapshot, padding: 'x'.repeat(1_000_001) };
    expect((await putSnapshot(s.spaceToken, big)).status).toBe(400);
    expect((await putSnapshot(s.spaceToken, { hello: 1 })).status).toBe(400);
  });
});

describe('pairing a connector', () => {
  it('pairs with the code from the app and lists the connector', async () => {
    const s = await connected();
    const st = (await (await call('/v1/status', { headers: auth(s.spaceToken) })).json()) as any;
    expect(st.connectors).toEqual(['Claude']);
  });

  it('refuses a wrong code, and a code works once', async () => {
    const s = await register();
    const bad = await pairConnector(s.spaceToken, { code: 'ZZZZZZZZ' });
    expect(bad.accessToken).toBeUndefined();
    expect(bad.page.status).toBe(400);
    expect(await bad.page.text()).toContain('wrong or has expired');

    const pr = await call('/v1/pairing', { method: 'POST', headers: auth(s.spaceToken) });
    const { code } = (await pr.json()) as { code: string };
    expect(code).toMatch(/^[A-HJ-NP-Z2-9]{8}$/);
    expect((await pairConnector(s.spaceToken, { code })).accessToken).toBeTruthy();
    expect((await pairConnector(s.spaceToken, { code })).accessToken).toBeUndefined();
  });

  it('the MCP endpoint needs a token', async () => {
    const res = await call('/mcp', { method: 'POST', headers: { 'Content-Type': 'application/json' }, body: '{}' });
    expect(res.status).toBe(401);
    expect(res.headers.get('WWW-Authenticate')).toContain('resource_metadata');
  });
});

describe('MCP tools', () => {
  it('initializes and lists the tools with hints', async () => {
    const s = await connected();
    const init = await mcp(s.accessToken, 'initialize', { protocolVersion: '2025-06-18', capabilities: {}, clientInfo: { name: 't', version: '1' } });
    expect(init.result.serverInfo.name).toBe('MyHealth training planner');
    expect(init.result.instructions).toContain('locked');
    const list = await mcp(s.accessToken, 'tools/list');
    const names = list.result.tools.map((t: any) => t.name);
    expect(names).toEqual(expect.arrayContaining([
      'get_overview', 'list_exercises', 'get_exercise', 'create_exercise', 'get_equipment', 'set_equipment',
      'update_exercise', 'list_workouts', 'get_workout', 'create_workout', 'update_workout', 'delete_workout', 'get_calendar',
      'schedule_sessions', 'update_session', 'delete_session', 'get_training_status', 'get_sync_status', 'set_weights',
    ]));
    const hints = Object.fromEntries(list.result.tools.map((t: any) => [t.name, t.annotations]));
    expect(hints.get_calendar.readOnlyHint).toBe(true);
    expect(hints.delete_session.destructiveHint).toBe(true);
  });

  it('reads the overview, exercises, workouts and calendar', async () => {
    const s = await connected();
    const o = await tool(s.accessToken, 'get_overview');
    expect(o.today).toBe('2026-12-01');
    expect(o.equipment).toEqual(['BODYWEIGHT', 'DUMBBELL', 'BAND']);
    expect(o.vocab.sports.CYCLING).toContain('ENDURANCE_RIDE');

    const ex = await tool(s.accessToken, 'list_exercises', { muscle: 'lats', source: 'mine' });
    expect(ex.exercises.map((e: any) => e.name)).toEqual(['Towel row']);
    const db = await tool(s.accessToken, 'list_exercises', { equipment: 'barbell', onlyMyEquipment: true });
    expect(db.total).toBe(0);

    const w = await tool(s.accessToken, 'get_workout', { id: 'w1' });
    expect(w.rows.map((r: any) => r.name)).toEqual(['Goblet squat', 'Push-up', 'Plank']);

    const cal = await tool(s.accessToken, 'get_calendar', {});
    expect(cal.sessions.map((x: any) => `${x.id}:${x.changeable}`)).toEqual(['s10:true', 's12:true', 's11:false']);
    expect(cal.sessions.find((x: any) => x.id === 's12').workoutName).toBe('My full body');
    expect(cal.events[0].title).toBe('Team training');

    const ts = await tool(s.accessToken, 'get_training_status');
    expect(ts.cycle.phase).toBe('FOLLICULAR');
  });

  it('plans a week: exercise → workout → sessions, visible as pending, queued for the phone', async () => {
    const s = await connected();
    const ex = await tool(s.accessToken, 'create_exercise', { name: 'Banded face pull', primary: ['SHOULDERS_REAR'], equipment: 'band', pattern: 'HORIZONTAL_PULL' });
    expect(ex.id).toMatch(/^ai-/);
    expect(ex.status).toBe('pending');
    const w = await tool(s.accessToken, 'create_workout', {
      name: 'Home pull A', kind: 'UPPER',
      rows: [{ exerciseId: ex.id, sets: 3, reps: 15 }, { exerciseId: 'USER_TOWELROW01', sets: 3, reps: 10 }, { exerciseId: 'PLANK', sets: 2, seconds: 45 }],
    });
    expect(w.id).toMatch(/^ai-/);
    const sched = await tool(s.accessToken, 'schedule_sessions', {
      sessions: [
        { day: '2026-12-02', workout: w.id, rationale: 'Pull balance' },
        { day: '2026-12-05', sport: 'RUN_OUTDOOR', sessionType: 'TEMPO_RUN', durationMin: 40, pace: '5:10', description: '3 x 8 min tempo' },
      ],
    });
    expect(sched.ids).toHaveLength(2);

    const cal = await tool(s.accessToken, 'get_calendar', { from: '2026-12-01', to: '2026-12-07' });
    const planned = cal.sessions.find((x: any) => x.id === sched.ids[0]);
    expect(planned).toMatchObject({ sessionType: 'STRENGTH_UPPER', sport: 'STRENGTH', pending: true, workoutName: 'Home pull A', byAi: true });
    expect(cal.sessions.find((x: any) => x.id === sched.ids[1]).intensity).toBe('HIGH');

    const ops = await pull(s.spaceToken);
    expect(ops.map((o) => o.op.type)).toEqual(['create_exercise', 'create_workout', 'schedule_session', 'schedule_session']);
    expect(ops[2].op).toMatchObject({ aiId: sched.ids[0], session: { day: '2026-12-02', workout: w.id } });
    const sync = await tool(s.accessToken, 'get_sync_status');
    expect(sync.pending).toBe(4);
  });

  it('passes a warm-up row on to the phone', async () => {
    const s = await connected();
    await tool(s.accessToken, 'create_workout', {
      name: 'Upper', kind: 'UPPER', place: 'HOME',
      rows: [{ exerciseId: 'JUMPING_JACK', sets: 1, seconds: 60, restSec: 0, warmup: true }, { exerciseId: 'PUSH_UP', sets: 3, reps: 10 }],
    });
    const [op] = await pull(s.spaceToken);
    expect(op.op.rows[0].warmup).toBe(true);
    expect(op.op.rows[1].warmup).toBeUndefined();
  });

  it('creates a video workout from a training video and checks its link', async () => {
    const s = await connected();
    const w = await tool(s.accessToken, 'create_workout', {
      name: 'Glutes 20', kind: 'LOWER',
      rows: [{ exerciseId: 'PLANK', sets: 2, seconds: 40, sourceLine: '3:10 Plank 40s' }],
      videoUrl: 'https://youtu.be/dQw4w9WgXcQ', videoTitle: '20 min glutes', videoMinutes: 21, sourceText: '3:10 Plank 40s',
    });
    expect(w.id).toMatch(/^ai-/);
    const got = await tool(s.accessToken, 'get_workout', { id: w.id });
    expect(got).toMatchObject({ video: true, videoUrl: 'https://youtu.be/dQw4w9WgXcQ', videoTitle: '20 min glutes', minutes: 21 });
    const [op] = await pull(s.spaceToken);
    expect(op.op).toMatchObject({ type: 'create_workout', videoUrl: 'https://youtu.be/dQw4w9WgXcQ', videoMinutes: 21, sourceText: '3:10 Plank 40s' });
    expect(op.op.rows[0].sourceLine).toBe('3:10 Plank 40s');

    const removed = await tool(s.accessToken, 'update_workout', { id: w.id, videoUrl: '' });
    expect(removed.error).toBeUndefined();
    const after = await tool(s.accessToken, 'get_workout', { id: w.id });
    expect(after.video).toBe(false);
    expect(after.minutes).not.toBe(21);

    const rows = [{ exerciseId: 'PLANK', sets: 1, seconds: 30 }];
    expect((await tool(s.accessToken, 'create_workout', { name: 'X', rows, videoUrl: 'http://youtu.be/dQw4w9WgXcQ' })).error).toContain('https');
    expect((await tool(s.accessToken, 'create_workout', { name: 'X', rows, videoTitle: 'T' })).error).toContain('need a videoUrl');
    expect((await tool(s.accessToken, 'create_workout', { name: 'X', rows, videoUrl: 'https://youtu.be/x', videoMinutes: 0 })).error).toContain('videoMinutes');
    const list = await mcp(s.accessToken, 'tools/list');
    expect(list.result.tools.find((t: any) => t.name === 'create_workout').description).toContain('videoUrl');
  });

  it('corrects its own and the owner\'s exercises, never built-in ones', async () => {
    const s = await connected();
    const towel = (await tool(s.accessToken, 'list_exercises', { source: 'mine' })).exercises[0];
    expect(towel).toMatchObject({ id: 'USER_TOWELROW01', byAi: false, editable: true });
    expect((await tool(s.accessToken, 'list_exercises', { query: 'push-up' })).exercises[0].editable).toBe(false);

    const ex = await tool(s.accessToken, 'create_exercise', { name: 'Deep lunge stretch', primary: ['GLUTES', 'QUADS'], pattern: 'MOBILITY', timed: true });
    const fixed = await tool(s.accessToken, 'update_exercise', { id: ex.id, primary: ['QUADS'], secondary: ['GLUTES'] });
    expect(fixed.error).toBeUndefined();
    expect(await tool(s.accessToken, 'get_exercise', { id: ex.id })).toMatchObject({ primary: ['QUADS'], secondary: ['GLUTES'], byAi: true, source: 'ai' });
    expect((await tool(s.accessToken, 'update_exercise', { id: 'USER_TOWELROW01', notes: 'Door anchor' })).error).toBeUndefined();

    expect((await tool(s.accessToken, 'update_exercise', { id: 'PUSH_UP', name: 'x' })).error).toContain('built-in');
    expect((await tool(s.accessToken, 'update_exercise', { id: 'USER_TOWELROW01', name: 'Push-up' })).error).toContain('exists already');
    expect((await tool(s.accessToken, 'update_exercise', { id: ex.id, primary: ['QUADS'] })).error).toContain('Nothing to change');
    expect((await tool(s.accessToken, 'update_exercise', { id: 'USER_TOWELROW01', timed: true })).error).toBeUndefined();
    await tool(s.accessToken, 'create_workout', { name: 'Stretch', rows: [{ exerciseId: ex.id, sets: 2, seconds: 45 }] });
    expect((await tool(s.accessToken, 'update_exercise', { id: ex.id, timed: false })).error).toContain('timed can only change');

    const ops = await pull(s.spaceToken);
    expect(ops.map((o) => o.op.type)).toEqual(['create_exercise', 'update_exercise', 'update_exercise', 'update_exercise', 'create_workout']);
    expect(ops[2].op).toMatchObject({ ref: 'USER_TOWELROW01', notes: 'Door anchor' });
  });

  it('refuses changes outside the AI\'s scope with a reason', async () => {
    const s = await connected();
    expect((await tool(s.accessToken, 'update_session', { id: 's11', durationMin: 60 })).error).toContain('locked');
    expect((await tool(s.accessToken, 'delete_session', { id: 's9' })).error).toContain('done');
    expect((await tool(s.accessToken, 'delete_session', { id: 's404' })).error).toContain('No planned session');
    expect((await tool(s.accessToken, 'update_workout', { id: 'w1', name: 'Mine now' })).error).toContain('not a workout the AI created');
    expect((await tool(s.accessToken, 'create_exercise', { name: 'push-up', primary: ['CHEST'] })).error).toContain('PUSH_UP');
    expect((await tool(s.accessToken, 'schedule_sessions', { sessions: [{ day: '2026-11-20', sport: 'WALK' }] })).error).toContain('past');
    expect((await tool(s.accessToken, 'schedule_sessions', { sessions: [{ day: '2026-12-03', sport: 'CYCLING', sessionType: 'LONG_RUN' }] })).error).toContain('does not fit');
    const batch = await tool(s.accessToken, 'schedule_sessions', { sessions: [{ day: '2026-12-03', sport: 'WALK' }, { day: 'soon', sport: 'WALK' }] });
    expect(batch.error).toContain('Item 2');
    expect(await pull(s.spaceToken)).toEqual([]);
  });

  it('may replace the owner\'s unlocked sessions', async () => {
    const s = await connected();
    expect((await tool(s.accessToken, 'update_session', { id: 's10', durationMin: 30, rationale: 'Lighter' })).status).toBe('pending');
    expect((await tool(s.accessToken, 'delete_session', { id: 's12' })).status).toBe('pending');
    const cal = await tool(s.accessToken, 'get_calendar', {});
    expect(cal.sessions.map((x: any) => x.id)).toEqual(['s10', 's11']);
    expect(cal.sessions[0].durationMin).toBe(30);
  });
});

describe('my weights (P29)', () => {
  it('works out the same possible loads as the phone', async () => {
    // The fixture's gym has pound plates, two bars and shared dumbbell plates on purpose.
    for (const place of ['home', 'gym'] as const) {
      expect(possibleLoads(snapshot.weights![place])).toEqual(snapshot.possibleLoads![place]);
    }
    const s = await connected();
    const eq = await tool(s.accessToken, 'get_equipment');
    expect(eq.possibleLoads).toEqual(snapshot.possibleLoads);
    expect(eq.weights.home.barbell.bars).toEqual([20]);
    const ex = await tool(s.accessToken, 'list_exercises', { equipment: 'dumbbell' });
    const implementsById = Object.fromEntries(ex.exercises.map((e: any) => [e.id, e.implements]));
    expect(implementsById).toMatchObject({ GOBLET_SQUAT: 1, BICEPS_CURL: 2 });
  });

  it('never assumes a pair: one bell of each size lists no pair, a kettlebell exercise uses one (P29.9)', async () => {
    const singles = {
      kettlebells: [{ kg: 12, count: 1 }, { kg: 16, count: 1 }, { kg: 24, count: 1 }],
      dumbbells: { handles: [{ kg: 2, count: 1 }], plates: [{ kg: 2.5, count: 2 }] },
    };
    const loads = possibleLoads(singles);
    expect(Object.keys(loads).sort()).toEqual(['dumbbellSingle', 'kettlebellSingle']);
    expect(loads.kettlebellSingle).toEqual([12, 16, 24]);
    expect(possibleLoads({ kettlebells: [{ kg: 12, count: 1 }, { kg: 16, count: 2 }, { kg: 24, count: 1 }] }).kettlebellPair).toEqual([16]);

    const s = await connected();
    const ex = await tool(s.accessToken, 'create_exercise', { name: 'Suitcase carry', primary: ['OBLIQUES', 'FOREARMS'], equipment: 'kettlebell', pattern: 'CARRY' });
    const listed = await tool(s.accessToken, 'list_exercises', { equipment: 'kettlebell' });
    expect(listed.exercises.find((e: any) => e.id === ex.id)?.implements).toBe(1);
  });

  it('set_weights replaces sections at one place and returns the new loads', async () => {
    const s = await connected();
    const r = await tool(s.accessToken, 'set_weights', {
      place: 'home', kettlebells: [{ kg: 20, count: 1 }, { kg: 8, count: 1 }, { kg: 8, count: 1 }], barbell: null,
    });
    expect(r.status).toBe('pending');
    expect(r.weights.kettlebells).toEqual([{ kg: 8, count: 2 }, { kg: 20, count: 1 }]);
    expect(r.weights.barbell).toBeUndefined();
    expect(r.possibleLoads).toMatchObject({ kettlebellPair: [8], kettlebellSingle: [8, 20] });
    expect(r.possibleLoads.barbell).toBeUndefined();

    const eq = await tool(s.accessToken, 'get_equipment');
    expect(eq.weights.home.dumbbells.handles).toEqual([{ kg: 2, count: 2 }]);
    expect(eq.possibleLoads.gym).toEqual(snapshot.possibleLoads!.gym);

    // The phone gets the sections as given; null became remove.
    const ops = await pull(s.spaceToken);
    expect(ops[0].op).toEqual({
      type: 'set_weights', opId: ops[0].opId, place: 'home',
      kettlebells: [{ kg: 20, count: 1 }, { kg: 8, count: 1 }, { kg: 8, count: 1 }], remove: ['barbell'],
    });
  });

  it('set_weights refuses what the phone refuses', async () => {
    const s = await connected();
    const bells = [{ kg: 8, count: 1 }];
    const reason = async (args: object) => (await tool(s.accessToken, 'set_weights', { place: 'home', ...args })).error as string;
    expect(await reason({ place: 'garage', machineStepKg: 5 })).toContain('Unknown place');
    expect(await reason({})).toContain('at least one section');
    expect(await reason({ remove: ['plates'] })).toContain('Unknown section');
    expect(await reason({ kettlebells: bells, remove: ['kettlebells'] })).toContain('both given and removed');
    expect(await reason({ kettlebells: [{ kg: 16, count: 0 }] })).toContain('count must be 1–20');
    expect(await reason({ kettlebells: [{ kg: 300, count: 1 }] })).toContain('outside');
    expect(await reason({ kettlebells: Array.from({ length: 21 }, (_, i) => ({ kg: 4 + i, count: 1 })) })).toContain('at most 20');
    expect(await reason({ machineStepKg: 40 })).toContain('machineStepKg');
    expect(await reason({ kettlebells: [] })).toContain('at least one');
    expect(await reason({ dumbbells: {} })).toContain('fixed dumbbells or handles');
    expect(await reason({ kettlebells: [...snapshot.weights!.home.kettlebells!].reverse() })).toContain('already the weights at home');
    expect(await pull(s.spaceToken)).toEqual([]);
  });

  it('rounds workout loads to the weights at its place and names each change', async () => {
    const s = await connected();
    const w = await tool(s.accessToken, 'create_workout', {
      name: 'Home strength', kind: 'FULL',
      rows: [
        { exerciseId: 'BARBELL_BACK_SQUAT', sets: 3, reps: 5, loadKg: 61 },
        { exerciseId: 'GOBLET_SQUAT', sets: 3, reps: 10, loadKg: 13 },
        { exerciseId: 'BICEPS_CURL', sets: 3, reps: 10, loadKg: 21 },
        { exerciseId: 'KETTLEBELL_SWING', sets: 3, reps: 15, loadKg: 17 },
        { exerciseId: 'LEG_PRESS', sets: 3, reps: 10, loadKg: 62.5 },
        { exerciseId: 'PUSH_UP', sets: 3, reps: 10 },
      ],
    });
    // Home weights exist, so the workout is a home workout; a tie (62.5 on 5 kg steps) goes up.
    expect(w.loadsRounded).toEqual([
      'Barbell back squat 61 → 60 kg', 'Goblet squat 13 → 12 kg', 'Biceps curl 21 → 19.5 kg',
      'Kettlebell swing 17 → 16 kg', 'Leg press 62.5 → 65 kg',
    ]);
    const got = await tool(s.accessToken, 'get_workout', { id: w.id });
    expect(got.place).toBe('HOME');
    expect(got.rows.map((r: any) => r.loadKg)).toEqual([60, 12, 19.5, 16, 65, undefined]);
    // The phone gets the loads as asked and rounds them itself.
    const ops = await pull(s.spaceToken);
    expect(ops[0].op.rows[0].loadKg).toBe(61);

    // At the gym the machines have no step entered: the load stays. Moving it home rounds it.
    const gym = await tool(s.accessToken, 'create_workout', { name: 'Gym legs', place: 'gym', rows: [{ exerciseId: 'LEG_PRESS', sets: 3, reps: 10, loadKg: 61 }] });
    expect(gym.loadsRounded).toBeUndefined();
    expect((await tool(s.accessToken, 'update_workout', { id: gym.id, name: 'Gym legs 2' })).loadsRounded).toBeUndefined();
    const moved = await tool(s.accessToken, 'update_workout', { id: gym.id, place: 'HOME' });
    expect(moved.loadsRounded).toEqual(['Leg press 61 → 60 kg']);
    expect((await tool(s.accessToken, 'get_workout', { id: gym.id })).place).toBe('HOME');
    expect((await tool(s.accessToken, 'create_workout', { name: 'x', place: 'attic', rows: [{ exerciseId: 'PUSH_UP', sets: 1, reps: 5 }] })).error).toContain('Unknown place');
  });

  it('set_weights in the same conversation changes how later loads round', async () => {
    const s = await connected();
    await tool(s.accessToken, 'set_weights', { place: 'HOME', kettlebells: [{ kg: 12, count: 1 }, { kg: 20, count: 1 }] });
    const w = await tool(s.accessToken, 'create_workout', { name: 'Swings', rows: [{ exerciseId: 'KETTLEBELL_SWING', sets: 5, reps: 15, loadKg: 17 }] });
    expect(w.loadsRounded).toEqual(['Kettlebell swing 17 → 20 kg']);
  });

  it('a phone before 0.14.0 gets no weights and no places', async () => {
    const space = await register();
    const old = structuredClone(snapshot) as any;
    delete old.weights;
    delete old.possibleLoads;
    for (const w of old.workouts) delete w.place;
    for (const e of old.exercises) delete e.implements;
    expect((await putSnapshot(space.spaceToken, old)).status).toBe(200);
    const { accessToken } = await pairConnector(space.spaceToken);
    const eq = await tool(accessToken!, 'get_equipment');
    expect(eq.weights).toBeUndefined();
    expect(eq.about).toContain('before 0.14.0');
    expect((await tool(accessToken!, 'set_weights', { place: 'home', machineStepKg: 5 })).error).toContain('0.14.0');
    expect((await tool(accessToken!, 'create_workout', { name: 'x', place: 'HOME', rows: [{ exerciseId: 'PUSH_UP', sets: 1, reps: 5 }] })).error).toContain('0.14.0');
    const w = await tool(accessToken!, 'create_workout', { name: 'Squats', rows: [{ exerciseId: 'BARBELL_BACK_SQUAT', sets: 3, reps: 5, loadKg: 61 }] });
    expect(w.loadsRounded).toBeUndefined();
    expect((await tool(accessToken!, 'get_workout', { id: w.id })).rows[0].loadKg).toBe(61);
  });

  it('the phone\'s rounding note reaches get_sync_status', async () => {
    const s = await connected();
    await tool(s.accessToken, 'create_workout', { name: 'Squats', rows: [{ exerciseId: 'BARBELL_BACK_SQUAT', sets: 3, reps: 5, loadKg: 61 }] });
    const ops = await pull(s.spaceToken);
    await ack(s.spaceToken, [{ opId: ops[0].opId, status: 'applied', reason: "Applied; loads rounded to the owner's weights: Barbell back squat 61 → 60 kg." }]);
    const sync = await tool(s.accessToken, 'get_sync_status');
    expect(sync.recent[0]).toMatchObject({ status: 'applied' });
    expect(sync.recent[0].reason).toContain('61 → 60');
  });
});

describe('the phone applies and reports back', () => {
  it('applied ops stay in the view until a newer snapshot, rejected ones show their reason', async () => {
    const s = await connected();
    const a = await tool(s.accessToken, 'schedule_sessions', { sessions: [{ day: '2026-12-03', sport: 'MOBILITY', durationMin: 20 }] });
    await tool(s.accessToken, 'update_session', { id: 's10', durationMin: 50 });
    const ops = await pull(s.spaceToken);
    expect((await ack(s.spaceToken, [
      { opId: ops[0].opId, status: 'applied' },
      { opId: ops[1].opId, status: 'rejected', reason: 'Session s10 is locked by the owner and stays as it is.' },
    ])).status).toBe(200);
    expect(await pull(s.spaceToken)).toEqual([]);

    let cal = await tool(s.accessToken, 'get_calendar', {});
    expect(cal.sessions.some((x: any) => x.id === a.ids[0])).toBe(true);
    expect(cal.sessions.find((x: any) => x.id === 's10').durationMin).toBe(45);

    const sync = await tool(s.accessToken, 'get_sync_status');
    expect(sync.recent.map((r: any) => r.status)).toEqual(['rejected', 'applied']);
    expect(sync.recent[0].reason).toContain('locked');

    // The phone's next snapshot carries the session as s77 with the link.
    const next = structuredClone(snapshot);
    next.sessions.push({ ...next.sessions[0], id: 's77', day: '2026-12-03', sport: 'MOBILITY', sessionType: 'MOBILITY', status: 'PLANNED', changeable: true, byAi: true });
    next.links = { [a.ids[0]]: 's77' };
    await putSnapshot(s.spaceToken, next);
    cal = await tool(s.accessToken, 'get_calendar', {});
    expect(cal.sessions.filter((x: any) => x.day === '2026-12-03').map((x: any) => x.id)).toEqual(['s77']);
    // The ai id keeps working after the phone applied it.
    expect((await tool(s.accessToken, 'update_session', { id: a.ids[0], durationMin: 25 })).status).toBe('pending');
    expect((await pull(s.spaceToken))[0].op.ref).toBe(a.ids[0]);
  });

  it('a space cannot see another space\'s data', async () => {
    const a = await connected();
    const b = await connected();
    await tool(a.accessToken, 'schedule_sessions', { sessions: [{ day: '2026-12-03', sport: 'WALK' }] });
    expect(await pull(b.spaceToken)).toEqual([]);
    expect((await tool(b.accessToken, 'get_sync_status')).pending).toBe(0);
  });

  it('disconnect wipes the space and revokes the connector', async () => {
    const s = await connected();
    expect((await call('/v1/space', { method: 'DELETE', headers: auth(s.spaceToken) })).status).toBe(200);
    expect((await call('/v1/status', { headers: auth(s.spaceToken) })).status).toBe(401);
    const r = await mcp(s.accessToken, 'tools/list');
    expect(r.httpStatus).toBe(401);
  });

  it('enforces the daily change limit', async () => {
    const s = await connected();
    const sessions = Array.from({ length: 60 }, (_, i) => ({ day: '2026-12-10', sport: 'WALK', description: `walk ${i}` }));
    for (let i = 0; i < 3; i++) expect((await tool(s.accessToken, 'schedule_sessions', { sessions })).status).toBe('pending');
    expect((await tool(s.accessToken, 'schedule_sessions', { sessions })).error).toContain('Daily limit');
  });
});

describe('Plan 07: nutrition, structured intervals & calendar events', () => {
  it('hides nutrition when NUTRITION group is off and allows read/write when enabled', async () => {
    const s = await connected();
    const offStatus = await tool(s.accessToken, 'get_nutrition_status', {});
    expect(offStatus).toContain('Not shared');
    const offWrite = await tool(s.accessToken, 'log_meal', { day: '2026-12-03', slot: 'DINNER', name: 'Pasta', kcal: 700 });
    expect(offWrite.error).toContain('Nutrition group is not shared');

    // Push snapshot with NUTRITION enabled
    const withNutr: any = structuredClone(snapshot);
    withNutr.groups = [...withNutr.groups, 'NUTRITION'];
    withNutr.nutrition = {
      targets: [{ day: '2026-12-03', dayType: 'TRAINING_DAY', kcal: 2600, proteinG: 150, carbsG: 320, fatG: 80, fiberG: 35, waterMl: 2800 }],
      intake: [{ day: '2026-12-01', kcal: 2450, proteinG: 145, carbsG: 300, fatG: 75, waterMl: 2600, slots: { DINNER: 800 } }],
      templates: [{ id: 'm1', name: 'Oats & berries', servings: 1, defaultSlot: 'BREAKFAST', kcalPerServing: 500, proteinPerServing: 25, carbsPerServing: 70, fatPerServing: 12, ingredients: ['Oats'] }],
      ingredients: [{ id: 10, name: 'Rolled oats', basis: 'PER_100G', kcal: 370, proteinG: 13, carbsG: 60, fatG: 7 }],
    };
    await putSnapshot(s.spaceToken, withNutr);

    const status = await tool(s.accessToken, 'get_nutrition_status', {});
    expect(status.targets).toHaveLength(1);
    expect(status.intake).toHaveLength(1);

    const ings = await tool(s.accessToken, 'list_ingredients', { query: 'oats' });
    expect(ings.total).toBe(1);

    const created = await tool(s.accessToken, 'create_meal_template', {
      name: 'Pre-match oats',
      servings: 1,
      defaultSlot: 'BREAKFAST',
      items: [{ ingredientId: 10, quantity: 100, unit: 'G' }],
    });
    expect(created.status).toBe('pending');
    expect(created.id).toMatch(/^ai-/);

    const tpls = await tool(s.accessToken, 'list_meal_templates', { query: 'Pre-match' });
    expect(tpls.total).toBe(1);

    const logged = await tool(s.accessToken, 'log_meal', { day: '2026-12-03', slot: 'BREAKFAST', templateRef: created.id, servings: 1 });
    expect(logged.status).toBe('pending');
  });

  it('passes structured intervals, supersetGroup and manual calendar events through to the phone', async () => {
    const s = await connected();
    const w = await tool(s.accessToken, 'create_workout', {
      name: 'Superset upper',
      rows: [
        { exerciseId: 'PUSH_UP', sets: 3, reps: 12, supersetGroup: 'A' },
        { exerciseId: 'PULL_UP', sets: 3, reps: 8, supersetGroup: 'A' },
      ],
    });
    expect(w.status).toBe('pending');

    const sched = await tool(s.accessToken, 'schedule_sessions', {
      sessions: [{
        day: '2026-12-04',
        sport: 'RUN_OUTDOOR',
        sessionType: 'INTERVAL_RUN',
        durationMin: 45,
        structure: {
          version: 1,
          steps: [
            { kind: 'WARMUP', durationSec: 600, target: 'ZONE', zone: 2 },
            { kind: 'REPEAT', repeat: 5, children: [{ kind: 'WORK', durationSec: 180, target: 'ZONE', zone: 4 }, { kind: 'RECOVERY', durationSec: 120, target: 'ZONE', zone: 1 }] },
            { kind: 'COOLDOWN', durationSec: 600, target: 'ZONE', zone: 1 },
          ],
        },
      }],
    });
    expect(sched.status).toBe('pending');

    const ev = await tool(s.accessToken, 'create_calendar_event', {
      day: '2026-12-06',
      title: '10k Race',
      eventType: 'RACE',
      isKeyEvent: true,
    });
    expect(ev.status).toBe('pending');

    const ops = await pull(s.spaceToken);
    expect(ops.map((o: any) => o.op.type)).toEqual(['create_workout', 'schedule_session', 'create_calendar_event']);
    expect(ops[0].op.rows[0].supersetGroup).toBe('A');
    expect(ops[1].op.session.structure.steps).toHaveLength(3);
    expect(ops[2].op.title).toBe('10k Race');
  });
});
