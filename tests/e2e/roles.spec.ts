import { randomUUID } from 'node:crypto';
import {
  ENVIRONMENTS,
  ISO_UTC,
  RESPONSIBILITIES,
  RESPONSIBILITY_NAMES,
  ROLES,
  ROLE_KEYS,
  UUID,
  VIEWS,
  SEEDED_ENVIRONMENTS,
  expect,
  expectGrantOrder,
  expectProblem,
  fieldError,
  grantPath,
  keysOf,
  onEnvironment,
  onSeeded,
  rolePath,
  seededEnvironments,
  seededExplicitGrants,
  test,
  withImplied,
  type Role,
} from './support/roles';

// Role API (specs/roles/spec.md). Journeys create their own roles through the `roles` fixture and only ever add or
// remove grants on those. The seeded roles are read, and refused writes are sent to them, but none is changed: a
// seeded role's ETag cannot be restored once it moves. Seeded-state journeys run only with E2E_FRESH_DB=1.

const fieldErrorOn = (field: string) =>
  expect.objectContaining({ field, code: expect.stringMatching(/\S/), message: expect.stringMatching(/\S/) });

const validRole = { description: 'e2e role' };

// Read-only. Runs first, and only against a freshly migrated database.
test.describe('fresh system', () => {
  test.skip(process.env.E2E_FRESH_DB !== '1', 'set E2E_FRESH_DB=1 for a freshly migrated database');

  test('a fresh system lists the six seeded roles in name order, each at ETag "1"', async ({ request, roles }) => {
    // GIVEN a freshly migrated deployment
    // WHEN a client with the admin token lists roles twice and retrieves each one
    const first = await request.get(ROLES);
    const listed = (await first.json()) as Role[];
    const second = (await roles.list()).map((role) => role.id);

    // THEN exactly six roles are returned in name order, each with the seven body properties, a stable UUID, a
    // non-blank description of at most 255 characters, ISO-8601 UTC timestamps, and ETag "1" when retrieved
    expect(first.status()).toBe(200);
    expect(first.headers()['content-type']).toContain('application/json');
    expect(listed.map((role) => role.name)).toEqual([
      'Admin',
      'Business-Owner',
      'Developer',
      'Manager',
      'Team-Lead',
      'Tester',
    ]);
    expect(second).toEqual(listed.map((role) => role.id));
    for (const role of listed) {
      expect(Object.keys(role).sort(), role.name).toEqual(ROLE_KEYS);
      expect(role.id).toMatch(UUID);
      expect(role.description).toMatch(/\S/);
      expect(role.description.length).toBeLessThanOrEqual(255);
      expect(role.createdAt).toMatch(ISO_UTC);
      expect(role.updatedAt).toMatch(ISO_UTC);
      const read = await request.get(rolePath(role.id));
      expect(read.status()).toBe(200);
      expect(read.headers()['etag'], role.name).toBe('"1"');
      expect(await read.json()).toEqual(role);
    }
  });

  test('every seeded role holds exactly its documented grants and effective grants', async ({ request, roles }) => {
    // GIVEN a freshly migrated deployment and its four seeded environments
    const seeded = await seededEnvironments(request);
    const seededIds = Object.values(seeded).map((environment) => environment.id);

    // WHEN the client lists the seeded roles
    const listed = await roles.list();

    // THEN each role's grants are exactly the four default views on every environment plus its own extras, with the
    // documented counts, and its effective grants add the implied ones; every grant sits on a seeded environment by
    // identifier, in the documented order
    const counts: Record<string, [number, number]> = {
      Admin: [32, 32],
      Developer: [17, 18],
      Tester: [18, 18],
      'Team-Lead': [20, 20],
      Manager: [28, 32],
      'Business-Owner': [20, 20],
    };
    expect(listed.map((role) => role.name).sort()).toEqual(Object.keys(counts).sort());
    for (const role of listed) {
      const explicit = seededExplicitGrants(role.name);
      expect(keysOf(role.grants), `${role.name} grants`).toEqual(explicit);
      expect(keysOf(role.effectiveGrants), `${role.name} effectiveGrants`).toEqual(withImplied(explicit));
      expect([role.grants.length, role.effectiveGrants.length], role.name).toEqual(counts[role.name]);
      for (const grant of [...role.grants, ...role.effectiveGrants]) {
        expect(Object.keys(grant).sort()).toEqual(['environment', 'responsibility']);
        expect(Object.keys(grant.environment).sort()).toEqual(['id', 'name']);
        expect(seededIds).toContain(grant.environment.id);
        expect(grant.environment.id).toBe(seeded[grant.environment.name as keyof typeof seeded].id);
      }
      expectGrantOrder(role.grants);
      expectGrantOrder(role.effectiveGrants);
    }
  });
});

test('the eight responsibilities are a fixed read-only list', async ({ request }) => {
  // GIVEN the deployed API
  // WHEN a client with the admin token lists responsibilities, then tries to create one
  const response = await request.get(RESPONSIBILITIES);
  const body = (await response.json()) as { name: string; implies: string[] }[];
  const write = await request.post(RESPONSIBILITIES, { data: { name: 'Delete-Flag' } });

  // THEN exactly eight are listed in name order, each with only `name` and `implies`; Manage-Flag implies Edit-Flag
  // then View-Flag, Manage-Workspace implies View-Workspace, the rest imply nothing; the write is a 405 problem and
  // the list is unchanged
  expect(response.status()).toBe(200);
  expect(response.headers()['content-type']).toContain('application/json');
  expect(body.map((responsibility) => responsibility.name)).toEqual(RESPONSIBILITY_NAMES);
  for (const responsibility of body) {
    expect(Object.keys(responsibility).sort()).toEqual(['implies', 'name']);
  }
  expect(Object.fromEntries(body.map((responsibility) => [responsibility.name, responsibility.implies]))).toEqual({
    'Approve-Propagation': [],
    'Edit-Flag': [],
    'Manage-Flag': ['Edit-Flag', 'View-Flag'],
    'Manage-Workspace': ['View-Workspace'],
    'View-Environment': [],
    'View-Flag': [],
    'View-Workflow': [],
    'View-Workspace': [],
  });
  await expectProblem(write, 405, RESPONSIBILITIES);
  expect(write.headers()['allow']).toContain('GET');
  expect(await (await request.get(RESPONSIBILITIES)).json()).toEqual(body);
});

test('a role lives through create, read, list, update and delete', async ({ request, roles }) => {
  // GIVEN the four seeded environments and an unused role name
  const seeded = await seededEnvironments(request);
  const name = roles.name('life');
  const defaults = VIEWS.flatMap((view) => SEEDED_ENVIRONMENTS.map((environment) => `${view}@${environment}`)).sort();

  // WHEN the client creates the role
  const { response: created, body } = await roles.create(name, 'first');

  // THEN it is 201 at ETag "1" with a Location, exactly the seven properties, equal timestamps, and the four default
  // views on each seeded environment as both grants and effective grants, in order
  expect(created.headers()['content-type']).toContain('application/json');
  expect(created.headers()['location']).toMatch(new RegExp(`${rolePath(body.id)}$`));
  expect(created.headers()['etag']).toBe('"1"');
  expect(Object.keys(body).sort()).toEqual(ROLE_KEYS);
  expect(body).toMatchObject({ name, description: 'first' });
  expect(body.id).toMatch(UUID);
  expect(body.createdAt).toMatch(ISO_UTC);
  expect(body.updatedAt).toBe(body.createdAt);
  expect(keysOf(onSeeded(body.grants, seeded))).toEqual(defaults);
  expect(keysOf(onSeeded(body.effectiveGrants, seeded))).toEqual(defaults);
  for (const grant of [...body.grants, ...body.effectiveGrants]) {
    expect(Object.keys(grant).sort()).toEqual(['environment', 'responsibility']);
    expect(Object.keys(grant.environment).sort()).toEqual(['id', 'name']);
  }
  expectGrantOrder(onSeeded(body.grants, seeded));

  // AND reading and listing return exactly what was created, and the list is in name order ignoring case
  const read = await request.get(rolePath(body.id));
  expect(read.status()).toBe(200);
  expect(read.headers()['etag']).toBe('"1"');
  expect(await read.json()).toEqual(body);
  const listed = await roles.list();
  expect(listed).toContainEqual(body);
  const lowered = listed.map((role) => role.name.toLowerCase());
  expect(lowered).toEqual([...lowered].sort());

  // AND an update with the current tag keeps identity, creation time and grants, and advances the version
  const renamed = roles.name('life-renamed');
  const updated = await request.put(rolePath(body.id), {
    headers: { 'If-Match': '"1"' },
    data: { name: renamed, description: 'second' },
  });
  expect(updated.status()).toBe(200);
  expect(updated.headers()['etag']).toBe('"2"');
  const after = (await updated.json()) as Role;
  expect(after).toMatchObject({ id: body.id, name: renamed, description: 'second', createdAt: body.createdAt });
  expect(Date.parse(after.updatedAt)).toBeGreaterThanOrEqual(Date.parse(body.updatedAt));
  expect(after.grants).toEqual(body.grants);
  expect(await (await request.get(rolePath(body.id))).json()).toEqual(after);

  // AND delete removes it
  const deleted = await request.delete(rolePath(body.id));
  expect(deleted.status()).toBe(204);
  expect((await deleted.body()).length).toBe(0);
  await expectProblem(await request.get(rolePath(body.id)), 404, rolePath(body.id));
});

test('adding and removing a grant moves the ETag, and a repeat changes nothing', async ({ request, roles }) => {
  // GIVEN a new role at ETag "1" holding the default views on the seeded environments
  const seeded = await seededEnvironments(request);
  const { body: role } = await roles.create(roles.name('grants'));
  const dev = seeded.Dev.id;
  const view = (grants: Role['grants']) => keysOf(onSeeded(grants, seeded));
  const defaults = view(role.grants);
  expect(defaults).toHaveLength(16);

  // WHEN the client adds Manage-Flag on Dev, repeats it, removes it, repeats the removal, and removes a default view
  const add = await request.put(grantPath(role.id, 'Manage-Flag', dev));
  const addAgain = await request.put(grantPath(role.id, 'Manage-Flag', dev));
  const remove = await request.delete(grantPath(role.id, 'Manage-Flag', dev));
  const removeAgain = await request.delete(grantPath(role.id, 'Manage-Flag', dev));
  const removeView = await request.delete(grantPath(role.id, 'View-Workflow', seeded.Production.id));

  // THEN the add is 200 at ETag "2" with Manage-Flag on Dev as a 17th grant and Edit-Flag on Dev among 18 effective
  // grants
  expect(add.status()).toBe(200);
  expect(add.headers()['etag']).toBe('"2"');
  const added = (await add.json()) as Role;
  expect(Object.keys(added).sort()).toEqual(ROLE_KEYS);
  expect(view(added.grants)).toEqual([...defaults, 'Manage-Flag@Dev'].sort());
  expect(view(added.effectiveGrants)).toEqual([...defaults, 'Manage-Flag@Dev', 'Edit-Flag@Dev'].sort());
  expect(Date.parse(added.updatedAt)).toBeGreaterThanOrEqual(Date.parse(role.updatedAt));

  // AND the repeat is 200 with the same body, ETag and updatedAt, and the grant appears once
  expect(addAgain.status()).toBe(200);
  expect(addAgain.headers()['etag']).toBe('"2"');
  expect(await addAgain.json()).toEqual(added);

  // AND the removal is 200 at ETag "3" back to the 16 default views, and its repeat leaves ETag and updatedAt alone
  expect(remove.status()).toBe(200);
  expect(remove.headers()['etag']).toBe('"3"');
  const removed = (await remove.json()) as Role;
  expect(view(removed.grants)).toEqual(defaults);
  expect(view(removed.effectiveGrants)).toEqual(defaults);
  expect(removeAgain.status()).toBe(200);
  expect(removeAgain.headers()['etag']).toBe('"3"');
  expect(await removeAgain.json()).toEqual(removed);

  // AND a default view can be removed, moving the ETag to "4", and a read agrees
  expect(removeView.status()).toBe(200);
  expect(removeView.headers()['etag']).toBe('"4"');
  const trimmed = (await removeView.json()) as Role;
  expect(view(trimmed.grants)).toEqual(defaults.filter((entry) => entry !== 'View-Workflow@Production'));
  const read = await request.get(rolePath(role.id));
  expect(read.headers()['etag']).toBe('"4"');
  expect(await read.json()).toEqual(trimmed);
});

test('implied grants are effective, stay in one environment, and survive removal of the grant that implied them', async ({
  request,
  roles,
}) => {
  // GIVEN a new role
  const seeded = await seededEnvironments(request);
  const { body: role } = await roles.create(roles.name('implied'));
  const dev = seeded.Dev.id;
  const effective = (value: Role) => keysOf(onSeeded(value.effectiveGrants, seeded));
  const explicit = (value: Role) => keysOf(onSeeded(value.grants, seeded));

  // WHEN the client adds Manage-Flag on Dev, then the implied Edit-Flag on Dev, then removes Manage-Flag on Dev
  const manage = (await (await request.put(grantPath(role.id, 'Manage-Flag', dev))).json()) as Role;
  const edit = await request.put(grantPath(role.id, 'Edit-Flag', dev));
  const removed = await request.delete(grantPath(role.id, 'Manage-Flag', dev));

  // THEN Manage-Flag on Dev made Edit-Flag and View-Flag on Dev effective, and nothing on Test, Stage or Production
  expect(effective(manage)).toEqual(expect.arrayContaining(['Edit-Flag@Dev', 'Manage-Flag@Dev', 'View-Flag@Dev']));
  expect(effective(manage).filter((entry) => /^(Edit|Manage)-Flag@(Test|Stage|Production)$/.test(entry))).toEqual([]);
  expect(explicit(manage)).not.toContain('Edit-Flag@Dev');

  // AND adding the implied Edit-Flag records it explicitly, moves the ETag to "3" and leaves the effective set equal
  expect(edit.status()).toBe(200);
  expect(edit.headers()['etag']).toBe('"3"');
  const withEdit = (await edit.json()) as Role;
  expect(explicit(withEdit)).toContain('Edit-Flag@Dev');
  expect(effective(withEdit)).toEqual(effective(manage));
  expect(withEdit.effectiveGrants.filter((grant) => grant.responsibility === 'Edit-Flag' && grant.environment.id === dev))
    .toHaveLength(1);

  // AND removing Manage-Flag keeps the explicit Edit-Flag, moves the ETag to "4", and drops the manage grant
  expect(removed.status()).toBe(200);
  expect(removed.headers()['etag']).toBe('"4"');
  const after = (await removed.json()) as Role;
  expect(explicit(after)).toContain('Edit-Flag@Dev');
  expect(explicit(after)).not.toContain('Manage-Flag@Dev');
  expect(effective(after)).toEqual(expect.arrayContaining(['Edit-Flag@Dev', 'View-Flag@Dev']));
  expect(effective(after)).not.toContain('Manage-Flag@Dev');
});

test('grant requests for unknown or malformed parts are refused and change nothing', async ({ request, roles }) => {
  // GIVEN a role at ETag "1", a seeded environment, and identifiers that match nothing
  const seeded = await seededEnvironments(request);
  const { body: role } = await roles.create(roles.name('refused'));
  const dev = seeded.Dev.id;
  const unknownRole = randomUUID();
  const unknownEnvironment = randomUUID();
  const cases: { method: 'put' | 'delete'; path: string; status: number }[] = [
    { method: 'put', path: grantPath(role.id, 'Delete-Flag', dev), status: 404 },
    { method: 'delete', path: grantPath(role.id, 'Delete-Flag', dev), status: 404 },
    { method: 'put', path: grantPath(role.id, 'manage-flag', dev), status: 404 },
    { method: 'put', path: grantPath(role.id, 'MANAGE-FLAG', dev), status: 404 },
    { method: 'put', path: grantPath(role.id, 'Edit-Flag', unknownEnvironment), status: 404 },
    { method: 'delete', path: grantPath(role.id, 'Edit-Flag', unknownEnvironment), status: 404 },
    { method: 'put', path: grantPath(unknownRole, 'Edit-Flag', dev), status: 404 },
    { method: 'delete', path: grantPath(unknownRole, 'Edit-Flag', dev), status: 404 },
    { method: 'put', path: grantPath('not-a-uuid', 'Edit-Flag', dev), status: 400 },
    { method: 'delete', path: grantPath('not-a-uuid', 'Edit-Flag', dev), status: 400 },
    { method: 'put', path: grantPath(role.id, 'Edit-Flag', 'not-a-uuid'), status: 400 },
  ];

  for (const { method, path, status } of cases) {
    // WHEN the client sends the grant request
    const response = await request[method](path);

    // THEN it is the documented 404 or 400 problem
    await expectProblem(response, status, path);
  }

  // AND the role keeps its body and ETag "1", and the unknown environment holds no grant
  const read = await request.get(rolePath(role.id));
  expect(read.headers()['etag']).toBe('"1"');
  expect(await read.json()).toEqual(role);
});

test('role names are validated per field and nothing is stored', async ({ roles }) => {
  // GIVEN payloads that each break one name or description rule, and the roles as they stand
  const before = (await roles.list()).map((role) => role.name);
  const long = 'a'.repeat(36);
  const cases: { data: unknown; field: string }[] = [
    { data: { name: 'ab', ...validRole }, field: 'name' },
    { data: { name: long, ...validRole }, field: 'name' },
    { data: { ...validRole }, field: 'name' },
    { data: { name: null, ...validRole }, field: 'name' },
    { data: { name: '', ...validRole }, field: 'name' },
    { data: { name: '   ', ...validRole }, field: 'name' },
    { data: { name: 'Team_Lead', ...validRole }, field: 'name' },
    { data: { name: 'Team Lead', ...validRole }, field: 'name' },
    { data: { name: 'Team.Lead', ...validRole }, field: 'name' },
    { data: { name: 'Équipe', ...validRole }, field: 'name' },
    { data: { name: roles.name('nodesc') }, field: 'description' },
    { data: { name: roles.name('nulldesc'), description: null }, field: 'description' },
    { data: { name: roles.name('emptydesc'), description: '' }, field: 'description' },
    { data: { name: roles.name('blankdesc'), description: '   ' }, field: 'description' },
    { data: { name: roles.name('longdesc'), description: 'd'.repeat(256) }, field: 'description' },
    { data: { name: roles.name('grants'), ...validRole, grants: [] }, field: 'grants' },
    { data: { name: roles.name('effective'), ...validRole, effectiveGrants: [] }, field: 'effectiveGrants' },
    { data: { name: roles.name('color'), ...validRole, color: 'blue' }, field: 'color' },
  ];

  for (const { data, field } of cases) {
    // WHEN the client creates the role
    const response = await roles.post(data);

    // THEN it is a 400 problem with an errors entry for that field
    const body = await expectProblem(response, 400, ROLES);
    expect(body.errors, JSON.stringify(data)).toContainEqual(fieldErrorOn(field));
  }

  // AND the role list is unchanged
  expect((await roles.list()).map((role) => role.name)).toEqual(before);
});

test('names and descriptions at their limits are stored exactly as submitted', async ({ request, roles }) => {
  // GIVEN a 3-character name, a 35-character name of letters, digits and hyphens, a mixed-case name, and a 255-character
  // description
  const short = `x${randomUUID().slice(0, 2)}`;
  const longest = roles.name('').padEnd(35, 'Z');
  const mixed = roles.name('QA-LEAD-2');
  const description = 'd'.repeat(255);

  // WHEN the client creates the roles
  const created = [
    await roles.create(short),
    await roles.create(longest, description),
    await roles.create(mixed),
  ];

  // THEN each is 201 and a read returns the name (and description) exactly as submitted
  expect(longest).toHaveLength(35);
  expect(created.map(({ body }) => body.name)).toEqual([short, longest, mixed]);
  expect(created[1].body.description).toBe(description);
  for (const { body } of created) {
    const read = await request.get(rolePath(body.id));
    expect(read.status()).toBe(200);
    expect(await read.json()).toMatchObject({ name: body.name, description: body.description });
  }
});

test('names are unique ignoring case, and a role may change the case of its own name', async ({ roles }) => {
  // GIVEN roles A and B, and the seeded names Admin and Developer
  const { body: a } = await roles.create(roles.name('Dupe-A'));
  const { body: b } = await roles.create(roles.name('Dupe-B'));
  const beforeB = await roles.read(b.id);
  const upper = a.name.toUpperCase();

  // WHEN the client creates A's name in upper case, creates `admin` and `DEVELOPER`, renames B to A's name in lower
  // case, and then changes only the case of A's own name with its current tag
  const duplicate = await roles.post({ name: upper, ...validRole });
  const admin = await roles.post({ name: 'admin', ...validRole });
  const developer = await roles.post({ name: 'DEVELOPER', ...validRole });
  const rename = await roles.request.put(rolePath(b.id), {
    data: { name: a.name.toLowerCase(), description: 'changed' },
  });
  const ownCase = await roles.request.put(rolePath(a.id), {
    headers: { 'If-Match': '"1"' },
    data: { name: upper, description: a.description },
  });

  // THEN the three creates and the rename are 409 problems, B keeps its body and ETag "1", and the list holds one role
  // for each name ignoring case
  await expectProblem(duplicate, 409, ROLES);
  await expectProblem(admin, 409, ROLES);
  await expectProblem(developer, 409, ROLES);
  await expectProblem(rename, 409, rolePath(b.id));
  const afterB = await roles.read(b.id);
  expect(afterB).toEqual(beforeB);
  const names = (await roles.list()).map((role) => role.name.toLowerCase());
  for (const lowered of [a.name.toLowerCase(), 'admin', 'developer']) {
    expect(names.filter((name) => name === lowered), lowered).toHaveLength(1);
  }

  // AND the case-only change is 200 with the new case and ETag "2"
  expect(ownCase.status()).toBe(200);
  expect(ownCase.headers()['etag']).toBe('"2"');
  expect((await ownCase.json()).name).toBe(upper);
});

test('concurrent creates of one name in different case produce one 201 and one 409', async ({ roles }) => {
  // GIVEN an unused name
  const name = roles.name('canary');

  // WHEN two requests create it, one in upper case, at the same time
  const responses = await Promise.all([
    roles.post({ name, ...validRole }),
    roles.post({ name: name.toUpperCase(), ...validRole }),
  ]);

  // THEN one is 201, the other a 409 problem, and one role has the name
  expect(responses.map((response) => response.status()).sort()).toEqual([201, 409]);
  await expectProblem(responses.find((response) => response.status() === 409)!, 409, ROLES);
  const matches = (await roles.list()).filter((role) => role.name.toLowerCase() === name.toLowerCase());
  expect(matches).toHaveLength(1);
});

test('a stale If-Match cannot change or delete a role, and the current one is honoured', async ({ request, roles }) => {
  // GIVEN a role advanced to ETag "2" by an update with If-Match "1"
  const seeded = await seededEnvironments(request);
  const dev = seeded.Dev.id;
  const { body: role } = await roles.create(roles.name('etag'));
  const fresh = await request.put(rolePath(role.id), {
    headers: { 'If-Match': '"1"' },
    data: { name: role.name, description: 'current' },
  });
  expect(fresh.status()).toBe(200);
  expect(fresh.headers()['etag']).toBe('"2"');
  const current = (await fresh.json()) as Role;
  const stale = { 'If-Match': '"1"' };

  // WHEN the client updates, deletes, adds a grant and removes a grant with the old tag
  const update = await request.put(rolePath(role.id), { headers: stale, data: { name: role.name, description: 'stale' } });
  const remove = await request.delete(rolePath(role.id), { headers: stale });
  const add = await request.put(grantPath(role.id, 'Manage-Flag', dev), { headers: stale });
  const revoke = await request.delete(grantPath(role.id, 'View-Flag', dev), { headers: stale });

  // THEN each is a 412 problem and the role is unchanged at ETag "2"
  await expectProblem(update, 412, rolePath(role.id));
  await expectProblem(remove, 412, rolePath(role.id));
  await expectProblem(add, 412, grantPath(role.id, 'Manage-Flag', dev));
  await expectProblem(revoke, 412, grantPath(role.id, 'View-Flag', dev));
  const read = await request.get(rolePath(role.id));
  expect(read.headers()['etag']).toBe('"2"');
  expect(await read.json()).toEqual(current);

  // AND the current tag is honoured on a grant add, a grant removal and the delete
  const added = await request.put(grantPath(role.id, 'Manage-Flag', dev), { headers: { 'If-Match': '"2"' } });
  expect(added.status()).toBe(200);
  expect(added.headers()['etag']).toBe('"3"');
  const removed = await request.delete(grantPath(role.id, 'Manage-Flag', dev), { headers: { 'If-Match': '"3"' } });
  expect(removed.status()).toBe(200);
  expect(removed.headers()['etag']).toBe('"4"');
  const deleted = await request.delete(rolePath(role.id), { headers: { 'If-Match': '"4"' } });
  expect(deleted.status()).toBe(204);
});

test('Admin cannot be renamed, deleted or stripped of a grant, but accepts a grant it holds', async ({
  request,
  roles,
  ledger,
}) => {
  // GIVEN the seeded Admin with its current body and ETag, an environment created after initialization (on which Admin
  // holds nothing), and the seeded Dev
  const seeded = await seededEnvironments(request);
  const sandbox = await ledger.createEnvironment('admin-sbx');
  const admin = (await roles.list()).find((role) => role.name === 'Admin')!;
  expect(admin).toBeDefined();
  const before = await roles.read(admin.id);
  const next = `"${Number(before.etag.replaceAll('"', '')) + 1}"`;

  // WHEN the client deletes Admin, renames it to Administrator and to ADMIN, removes a held grant and a grant it does
  // not hold, deletes it with a tag that does not match, and adds a grant it already holds
  const remove = await request.delete(rolePath(admin.id));
  const rename = await request.put(rolePath(admin.id), { data: { name: 'Administrator', description: admin.description } });
  const recase = await request.put(rolePath(admin.id), { data: { name: 'ADMIN', description: admin.description } });
  const revoke = await request.delete(grantPath(admin.id, 'Manage-Flag', seeded.Dev.id));
  const revokeUnheld = await request.delete(grantPath(admin.id, 'Manage-Flag', sandbox.id));
  const staleDelete = await request.delete(rolePath(admin.id), { headers: { 'If-Match': next } });
  const add = await request.put(grantPath(admin.id, 'Manage-Flag', seeded.Dev.id));

  // THEN delete, both renames and both removals are 409 problems whose detail names the rule
  const removeBody = await expectProblem(remove, 409, rolePath(admin.id));
  expect(removeBody.detail).toMatch(/Admin cannot be deleted/i);
  for (const response of [rename, recase]) {
    const body = await expectProblem(response, 409, rolePath(admin.id));
    expect(body.detail).toMatch(/name of Admin cannot be changed/i);
  }
  for (const [response, path] of [
    [revoke, grantPath(admin.id, 'Manage-Flag', seeded.Dev.id)],
    [revokeUnheld, grantPath(admin.id, 'Manage-Flag', sandbox.id)],
  ] as const) {
    const body = await expectProblem(response, 409, path);
    expect(body.detail).toMatch(/Admin cannot lose grants/i);
  }

  // AND the stale delete is a 412, not a 409, and adding a held grant is a 200 no-op
  await expectProblem(staleDelete, 412, rolePath(admin.id));
  expect(add.status()).toBe(200);
  expect(add.headers()['etag']).toBe(before.etag);
  expect(await add.json()).toEqual(before.role);

  // AND Admin is unchanged
  expect(await roles.read(admin.id)).toEqual(before);
});

test('a role keeps its grants when an environment is renamed, and shows the new name', async ({
  request,
  roles,
  ledger,
}) => {
  // GIVEN an environment, then a role created after it (so it holds the four default views there) at ETag "1"
  const environment = await ledger.createEnvironment('rename-from');
  const { body: role } = await roles.create(roles.name('renamed-env'));
  expect(onEnvironment(role.grants, environment.id).map((grant) => grant.responsibility).sort()).toEqual([...VIEWS].sort());
  const renamed = ledger.name('rename-to');

  // WHEN the environment is renamed and the role is read
  const rename = await request.put(`${ENVIRONMENTS}/${environment.id}`, {
    data: { name: renamed, description: 'e2e environment' },
  });
  const read = await roles.read(role.id);

  // THEN the grants are the same, the same environment id now shows the new name, no grant shows the old name, and the
  // role's ETag and updatedAt did not move
  expect(rename.status()).toBe(200);
  expect(read.etag).toBe('"1"');
  expect(read.role.updatedAt).toBe(role.updatedAt);
  expect(read.role.grants).toHaveLength(role.grants.length);
  const onRenamed = onEnvironment(read.role.grants, environment.id);
  expect(onRenamed.map((grant) => grant.responsibility).sort()).toEqual([...VIEWS].sort());
  for (const grant of [...read.role.grants, ...read.role.effectiveGrants]) {
    expect(grant.environment.name).not.toBe(environment.name);
  }
  expect(onRenamed.every((grant) => grant.environment.name === renamed)).toBe(true);
});

test('unknown, malformed and oversized role requests are 4xx problems and store nothing', async ({ request, roles }) => {
  // GIVEN an identifier that matches no role, and the roles as they stand
  const unknown = rolePath(randomUUID());
  const before = (await roles.list()).map((role) => role.name);
  const name = roles.name('oversize');

  // WHEN the client reads, updates and deletes it; sends broken JSON, a text body and a non-UUID path; and posts a body
  // larger than 256 KB
  const read = await request.get(unknown);
  const update = await request.put(unknown, { data: { name: roles.name('missing'), ...validRole } });
  const remove = await request.delete(unknown);
  const broken = await request.post(ROLES, {
    headers: { 'Content-Type': 'application/json' },
    // A Buffer is sent verbatim; Playwright would re-encode an unparsable string.
    data: Buffer.from('{"name":'),
  });
  const text = await request.post(ROLES, { headers: { 'Content-Type': 'text/plain' }, data: 'name=QA' });
  const badId = await request.get(rolePath('not-a-uuid'));
  const payload = { name, description: 'd'.repeat(300 * 1024) };
  expect(Buffer.byteLength(JSON.stringify(payload))).toBeGreaterThan(256 * 1024);
  const oversized = await roles.post(payload);

  // THEN the three unknown-role requests are 404 problems, the three unreadable ones are 400 problems, the path error
  // names the role identifier, and the oversized body is a 4xx (never 5xx) problem whose body status matches
  for (const response of [read, update, remove]) {
    await expectProblem(response, 404, unknown);
  }
  await expectProblem(broken, 400, ROLES);
  await expectProblem(text, 400, ROLES);
  const pathBody = await expectProblem(badId, 400, rolePath('not-a-uuid'));
  expect(pathBody.errors).toContainEqual(fieldError('roleId', 'INVALID_UUID'));
  expect(oversized.status()).toBeGreaterThanOrEqual(400);
  expect(oversized.status()).toBeLessThan(500);
  expect(oversized.headers()['content-type']).toContain('application/problem+json');
  expect((await oversized.json()).status).toBe(oversized.status());

  // AND nothing was stored
  expect((await roles.list()).map((role) => role.name)).toEqual(before);
});

test('stored roles do not restrict other APIs for a client that sends the admin token', async ({ request, roles, ledger }) => {
  // GIVEN a client that sends the admin token (the request fixture sends it), a role that holds no
  // Manage-Flag anywhere, and an unused environment
  const { body: role } = await roles.create(roles.name('anonymous'));
  expect(role.effectiveGrants.some((grant) => grant.responsibility === 'Manage-Flag')).toBe(false);
  const environment = await ledger.createEnvironment('anonymous');

  // WHEN the client lists roles, creates one, and deletes the unused environment
  const list = await request.get(ROLES);
  const create = await roles.post({ name: roles.name('anonymous-2'), ...validRole });
  const remove = await request.delete(`${ENVIRONMENTS}/${environment.id}`);

  // THEN the list is 200, the create is 201 and the delete is 204, none a 401 or 403
  expect(list.status()).toBe(200);
  expect(create.status()).toBe(201);
  expect(remove.status()).toBe(204);
});
