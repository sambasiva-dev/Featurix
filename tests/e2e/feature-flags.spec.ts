import { randomUUID } from 'node:crypto';
import type { APIRequestContext } from '@playwright/test';
import {
  ISO_UTC,
  PROBLEM_TYPE_BASE,
  UUID,
  WORKSPACES,
  expect,
  expectProblem,
  fieldError,
} from './support/featurix';
import {
  FEATURES,
  DEV_ENVIRONMENT_ID,
  FLAG_KEYS,
  flagBody,
  flagPath,
  listFlags,
  readGlobal,
  test,
  type FeatureFlag,
} from './support/feature-flags';

// Feature Flag API over a deployed instance (specs/feature-flags/spec.md; the workspace delete refusal is in
// feature-flags-in-use.spec.ts). Each journey creates its own workflow, environments and workspaces through the
// FlagLedger, so every journey's workspaces are fresh and its list assertions can be exact. Flags cannot be deleted, so
// the rows a journey creates remain and are reported as residue (see support/feature-flags.ts).

/** A stored flag must still read back exactly as it was created, under the same ETag. */
async function expectStored(request: APIRequestContext, path: string, before: FeatureFlag, etag: string) {
  const response = await request.get(path);
  expect(response.status()).toBe(200);
  expect(response.headers()['etag']).toBe(etag);
  expect(await response.json()).toEqual(before);
}

test('a feature flag is created, read back and refused deletion, with the documented body', async ({
  request,
  flags,
}) => {
  // SPEC feature-flags: S1, S3, S58, S59, S69, S87
  // GIVEN the Payments team workspace on a workflow
  const workflow = await flags.defaultWorkflow();
  const payments = await flags.workspace('Payments team', workflow.id);

  // WHEN the client creates payments-api with no status, and status-on with status true
  const created = await flags.postFlag(flagBody({ name: 'payments-api', workspaceId: payments.id }));
  const on = await flags.postFlag(flagBody({ name: 'status-on', workspaceId: payments.id, status: true }));

  // THEN the first is 201 with ETag "1", a Location ending in its identifier, and exactly the documented body
  expect(created.status()).toBe(201);
  expect(created.headers()['etag']).toBe('"1"');
  const body = (await created.json()) as FeatureFlag;
  const path = `${FEATURES}/${body.id}`;
  expect(flagPath(created)).toBe(path);
  expect(body.id).toMatch(UUID);
  expect(Object.keys(body).sort()).toEqual(FLAG_KEYS);
  expect(body).toMatchObject({
    name: 'PAYMENTS-API',
    workspaceId: payments.id,
    sharedWorkspaces: [],
    type: 'BOOLEAN',
    value: { enabled: true },
    status: false,
  });
  expect(body.createdAt).toMatch(ISO_UTC);
  expect(body.updatedAt).toBe(body.createdAt);

  // AND the second is 201 with status true
  expect(on.status()).toBe(201);
  expect(((await on.json()) as FeatureFlag).status).toBe(true);

  // WHEN the client reads the flag
  const read = await request.get(path);

  // THEN the response is 200 with the same body and ETag "1"
  expect(read.status()).toBe(200);
  expect(read.headers()['etag']).toBe('"1"');
  expect(await read.json()).toEqual(body);

  // WHEN the client sends a DELETE for it
  const deleted = await request.delete(path);

  // THEN the response is 405 and the flag reads back unchanged
  expect(deleted.status()).toBe(405);
  await expectStored(request, path, body, '"1"');
});

test('invalid names, descriptions and statuses are refused per field, and nothing is stored', async ({
  request,
  flags,
}) => {
  // SPEC feature-flags: S5, S6, S7, S8, S10, S11, S12, S61
  // GIVEN the Payments team workspace on a workflow
  const workflow = await flags.defaultWorkflow();
  const payments = await flags.workspace('Payments team', workflow.id);

  // WHEN the client creates one flag per invalid field value
  const cases: Array<{ label: string; fields: Record<string, unknown>; field: string }> = [
    { label: 'two-character name', fields: { name: 'ab' }, field: 'name' },
    { label: 'sixty-five-character name', fields: { name: 'a'.repeat(65) }, field: 'name' },
    { label: 'underscore', fields: { name: 'payments_api' }, field: 'name' },
    { label: 'dot', fields: { name: 'payments.api' }, field: 'name' },
    { label: 'space', fields: { name: 'payments api' }, field: 'name' },
    { label: 'accented letter', fields: { name: 'paymént-api' }, field: 'name' },
    { label: 'leading hyphen', fields: { name: '-payments' }, field: 'name' },
    { label: 'trailing hyphen', fields: { name: 'payments-' }, field: 'name' },
    { label: 'missing description', fields: { name: 'no-desc', description: undefined }, field: 'description' },
    { label: 'empty description', fields: { name: 'empty-desc', description: '' }, field: 'description' },
    { label: 'whitespace description', fields: { name: 'blank-desc', description: '   ' }, field: 'description' },
    {
      label: 'description of 256 characters',
      fields: { name: 'long-desc', description: 'x'.repeat(256) },
      field: 'description',
    },
    { label: 'U+0000 in description', fields: { name: 'nul-desc', description: 'Main\u0000route' }, field: 'description' },
    { label: 'non-boolean status', fields: { name: 'status-text', status: 'yes' }, field: 'status' },
  ];
  for (const { label, fields, field } of cases) {
    const response = await flags.postFlag(flagBody({ workspaceId: payments.id, ...fields }));

    // THEN each is a 400 problem whose only errors entry is for that field
    const body = await expectProblem(response, 400, FEATURES);
    expect(
      body.errors.map((error: { field: string }) => error.field),
      label,
    ).toEqual([field]);
  }

  // AND the workspace lists no flag
  expect(await listFlags(request, payments.name)).toEqual([]);
});

test('a flag must name a known owning workspace by identifier', async ({ request, flags }) => {
  // SPEC feature-flags: S2, S13, S14, S15
  // GIVEN the Payments team workspace on a workflow
  const workflow = await flags.defaultWorkflow();
  const payments = await flags.workspace('Payments team', workflow.id);

  // WHEN the client creates flags with no workspaceId, a malformed one, an unknown one, and a workspaceName property
  const cases: Array<{ label: string; fields: Record<string, unknown>; expected: unknown }> = [
    {
      label: 'no workspaceId',
      fields: { name: 'no-owner', workspaceId: undefined },
      expected: expect.objectContaining({ field: 'workspaceId' }),
    },
    {
      label: 'malformed workspaceId',
      fields: { name: 'bad-owner', workspaceId: 'not-a-uuid' },
      expected: expect.objectContaining({ field: 'workspaceId' }),
    },
    {
      label: 'unknown workspaceId',
      fields: { name: 'ghost-owner', workspaceId: randomUUID() },
      expected: fieldError('workspaceId', 'UNKNOWN_WORKSPACE'),
    },
    {
      label: 'workspaceName instead of workspaceId',
      fields: { name: 'name-owner', workspaceName: payments.name },
      expected: expect.objectContaining({ field: 'workspaceName' }),
    },
  ];
  for (const { label, fields, expected } of cases) {
    const response = await flags.postFlag(flagBody({ workspaceId: payments.id, ...fields }));

    // THEN each is a 400 problem whose only errors entry is the expected one
    const body = await expectProblem(response, 400, FEATURES);
    expect(body.errors, label).toEqual([expected]);
  }

  // AND nothing is stored
  expect(await listFlags(request, payments.name)).toEqual([]);
});

test('boundary names and a 255-character description are accepted and stored exactly', async ({
  request,
  flags,
}) => {
  // SPEC feature-flags: S4, S9
  // GIVEN the Payments team workspace on a workflow
  const workflow = await flags.defaultWorkflow();
  const payments = await flags.workspace('Payments team', workflow.id);

  // WHEN the client creates a-b, a 64-character name of letters and digits, Dev--api, and a 255-character description
  const sixtyFour = 'Abc1'.repeat(16);
  expect(sixtyFour).toHaveLength(64);
  const description = 'x'.repeat(255);
  const cases: Array<{ name: string; description?: string }> = [
    { name: 'a-b' },
    { name: sixtyFour },
    { name: 'Dev--api' },
    { name: 'long-desc', description },
  ];
  const stored: string[] = [];
  for (const { name, description: text } of cases) {
    const response = await flags.postFlag(
      flagBody({ name, workspaceId: payments.id, ...(text === undefined ? {} : { description: text }) }),
    );

    // THEN each is 201 and returns its name in uppercase, and the description exactly as submitted
    expect(response.status(), name).toBe(201);
    const body = (await response.json()) as FeatureFlag;
    expect(body.name).toBe(name.toUpperCase());
    expect(body.description).toBe(text ?? 'Payments API toggle');
    stored.push(body.name);
  }

  // AND the workspace lists every flag under its stored name
  const listed = await listFlags(request, payments.name);
  expect(listed.map((flag) => flag.name)).toEqual([...stored].sort());
  expect(listed.find((flag) => flag.name === 'LONG-DESC')?.description).toBe(description);
});

test('an unknown feature flag is 404 on read and on update', async ({ request, flags }) => {
  // SPEC feature-flags: S70, S75
  // GIVEN the Payments team workspace on a workflow, and an identifier that matches no flag
  const workflow = await flags.defaultWorkflow();
  const payments = await flags.workspace('Payments team', workflow.id);
  const unknown = `${FEATURES}/${randomUUID()}`;

  // WHEN the client reads that identifier, and sends a valid update for it
  const read = await request.get(unknown);
  const updated = await request.put(unknown, {
    data: flagBody({ name: 'ghost-flag', workspaceId: payments.id }),
  });

  // THEN each is a 404 problem whose instance is that path
  await expectProblem(read, 404, unknown);
  await expectProblem(updated, 404, unknown);
});

test('the workspace filter returns owned and shared flags in name order, matched ignoring case', async ({
  request,
  flags,
}) => {
  // SPEC feature-flags: S62, S63, S66, S67, S68
  // GIVEN Payments team owns PAY-API, Search team owns SHARED-TOGGLE shared with Payments team, and Search team
  // owns SEARCH-ONLY
  const workflow = await flags.defaultWorkflow();
  const payments = await flags.workspace('Payments team', workflow.id);
  const search = await flags.workspace('Search team', workflow.id);
  for (const data of [
    flagBody({ name: 'PAY-API', workspaceId: payments.id }),
    flagBody({ name: 'SHARED-TOGGLE', workspaceId: search.id, sharedWorkspaces: [payments.id] }),
    flagBody({ name: 'SEARCH-ONLY', workspaceId: search.id }),
  ]) {
    expect((await flags.postFlag(data)).status()).toBe(201);
  }

  // WHEN the client filters by the Payments team name, and by the same name in upper case
  const byName = await listFlags(request, payments.name);
  const upper = await listFlags(request, payments.name.toUpperCase());

  // THEN both return PAY-API then SHARED-TOGGLE, SEARCH-ONLY is absent, and the shared flag names Payments team
  expect(byName.map((flag) => flag.name)).toEqual(['PAY-API', 'SHARED-TOGGLE']);
  expect(upper).toEqual(byName);
  expect(byName[1].sharedWorkspaces).toEqual([payments.id]);

  // WHEN the client filters by a name no workspace has, by an identifier, and by an empty name
  const unknownName = await request.get(FEATURES, { params: { workspaceName: 'No such team' } });
  const byIdentifier = await request.get(FEATURES, { params: { workspaceName: payments.id } });
  const empty = await request.get(FEATURES, { params: { workspaceName: '' } });

  // THEN the first two are 404 UNKNOWN_WORKSPACE on workspaceName, and the empty filter is a 400 on workspaceName
  const unknownBody = await expectProblem(unknownName, 404, FEATURES);
  expect(unknownBody.errors).toEqual([fieldError('workspaceName', 'UNKNOWN_WORKSPACE')]);
  const identifierBody = await expectProblem(byIdentifier, 404, FEATURES);
  expect(identifierBody.errors).toEqual([fieldError('workspaceName', 'UNKNOWN_WORKSPACE')]);
  // The spec gives no code for an empty filter (open item S9), so only the field and status are asserted.
  const emptyBody = await expectProblem(empty, 400, FEATURES);
  expect(emptyBody.errors.map((error: { field: string }) => error.field)).toEqual(['workspaceName']);
});

test('a flag may be owned by Global, the default filter lists Global, and Global refuses deletion', async ({
  request,
  flags,
}) => {
  // SPEC feature-flags: S16, S64 (partial: see e2e-test.md, section 3). Workspace spec: Global is reported before the
  // in-use refusal.
  // GIVEN Global, and Payments team owning PAY-API, which the default filter must not list
  const global = await readGlobal(request);
  const workflow = await flags.defaultWorkflow();
  const payments = await flags.workspace('Payments team', workflow.id);
  expect((await flags.postFlag(flagBody({ name: 'PAY-API', workspaceId: payments.id }))).status()).toBe(201);

  // WHEN the client creates core-toggle owned by Global
  const globalFlag = flags.name('core-toggle');
  const created = await flags.postFlag(flagBody({ name: globalFlag, workspaceId: global.body.id }));

  // THEN the response is 201 and the flag's workspaceId is Global's identifier
  expect(created.status()).toBe(201);
  expect(await created.json()).toMatchObject({ name: globalFlag.toUpperCase(), workspaceId: global.body.id });

  // AND the default list holds only flags Global owns, and includes this one but not PAY-API
  const defaults = await listFlags(request);
  expect(defaults.every((flag) => flag.workspaceId === global.body.id)).toBe(true);
  expect(defaults.map((flag) => flag.name)).toContain(globalFlag.toUpperCase());
  expect(defaults.map((flag) => flag.name)).not.toContain('PAY-API');

  // WHEN the client deletes Global while it owns that flag
  const deleted = await request.delete(`${WORKSPACES}/${global.body.id}`);

  // THEN the refusal is the Global rule, not the in-use rule, and Global is unchanged
  const body = await expectProblem(deleted, 409, `${WORKSPACES}/${global.body.id}`);
  expect(body.detail).toBe('The Global workspace cannot be deleted.');
  expect(await readGlobal(request)).toEqual(global);
});

test('an update replaces the fields, honours If-Match, and keeps status when status is omitted', async ({
  request,
  flags,
}) => {
  // SPEC feature-flags: S60, S71, S72, S73, S74
  // GIVEN payments-api owned by Payments team at ETag "1"
  const workflow = await flags.defaultWorkflow();
  const payments = await flags.workspace('Payments team', workflow.id);
  const created = await flags.postFlag(flagBody({ name: 'payments-api', workspaceId: payments.id }));
  expect(created.status()).toBe(201);
  const original = (await created.json()) as FeatureFlag;
  const path = `${FEATURES}/${original.id}`;

  // WHEN the client updates with If-Match "1", new fields, status true and a ROLE-BASED value
  const updated = await request.put(path, {
    headers: { 'If-Match': '"1"' },
    data: flagBody({
      name: 'payments-api',
      description: 'Payments API, role gated',
      workspaceId: payments.id,
      type: 'ROLE-BASED',
      value: { roles: ['ADMIN'] },
      status: true,
    }),
  });

  // THEN the response is 200 with ETag "2", the new fields, the original createdAt, and an updatedAt not earlier
  expect(updated.status()).toBe(200);
  expect(updated.headers()['etag']).toBe('"2"');
  const after = (await updated.json()) as FeatureFlag;
  expect(Object.keys(after).sort()).toEqual(FLAG_KEYS);
  expect(after).toMatchObject({
    id: original.id,
    description: 'Payments API, role gated',
    type: 'ROLE-BASED',
    value: { roles: ['ADMIN'] },
    status: true,
    createdAt: original.createdAt,
  });
  expect(Date.parse(after.updatedAt)).toBeGreaterThanOrEqual(Date.parse(original.updatedAt));

  // WHEN the client updates with the stale tag "1"
  const stale = await request.put(path, {
    headers: { 'If-Match': '"1"' },
    data: flagBody({
      name: 'payments-api',
      description: 'Stale',
      workspaceId: payments.id,
      type: 'ROLE-BASED',
      value: { roles: ['ADMIN'] },
    }),
  });

  // THEN the response is a 412 problem and the flag still reads back as it was at ETag "2"
  await expectProblem(stale, 412, path);
  await expectStored(request, path, after, '"2"');

  // WHEN the client updates without If-Match, and omits status
  const omitted = await request.put(path, {
    data: {
      name: 'payments-api',
      description: 'Payments API, no status',
      workspaceId: payments.id,
      environmentId: DEV_ENVIRONMENT_ID,
      type: 'ROLE-BASED',
      value: { roles: ['ADMIN'] },
    },
  });

  // THEN the response is 200 with ETag "3", and status is still true
  expect(omitted.status()).toBe(200);
  expect(omitted.headers()['etag']).toBe('"3"');
  expect(((await omitted.json()) as FeatureFlag).status).toBe(true);
});

test('value shapes are checked per type, and a rejected value stores nothing', async ({ request, flags }) => {
  // SPEC feature-flags: S38, S39, S40, S41, S42, S43, S44, S45, S46, S47, S48, S49
  // GIVEN the Payments team workspace on a workflow
  const workflow = await flags.defaultWorkflow();
  const payments = await flags.workspace('Payments team', workflow.id);

  // WHEN the client creates flags with valid values of each type
  const accepted: Array<{ name: string; type: string; value: unknown; stored?: unknown }> = [
    { name: 'bool-ok', type: 'BOOLEAN', value: { enabled: false } },
    { name: 'roles-dedupe', type: 'ROLE-BASED', value: { roles: ['ADMIN', 'BETA_TESTER', 'ADMIN'] }, stored: { roles: ['ADMIN', 'BETA_TESTER'] } },
    { name: 'claims-pair', type: 'JWT-CLAIM', value: { claims: [{ name: 'tier', value: 'gold' }] } },
    { name: 'header-ok', type: 'HTTP-HEADER', value: { name: 'X-Region', value: 'eu' } },
    { name: 'body-ok', type: 'REQUEST-BODY', value: { expression: "$.plan == 'pro'" } },
    { name: 'body-syntax', type: 'REQUEST-BODY', value: { expression: '(((' } },
  ];
  for (const { name, type, value, stored } of accepted) {
    const response = await flags.postFlag(flagBody({ name, type, value, workspaceId: payments.id }));

    // THEN each is 201 and returns the normalised value
    expect(response.status(), name).toBe(201);
    expect(((await response.json()) as FeatureFlag).value, name).toEqual(stored ?? value);
  }

  // WHEN the client creates flags with each invalid value or type
  const rejected: Array<{ name: string; type: string; value: unknown; field: string }> = [
    { name: 'bool-text', type: 'BOOLEAN', value: { enabled: 'yes' }, field: 'value' },
    { name: 'bool-extra', type: 'BOOLEAN', value: { enabled: true, percent: 10 }, field: 'value' },
    { name: 'roles-empty', type: 'ROLE-BASED', value: { roles: [] }, field: 'value' },
    { name: 'users-blank', type: 'USER-BASED', value: { users: ['alice', ' '] }, field: 'value' },
    { name: 'claims-partial', type: 'JWT-CLAIM', value: { claims: [{ name: 'tier' }] }, field: 'value' },
    { name: 'header-partial', type: 'HTTP-HEADER', value: { name: 'X-Region' }, field: 'value' },
    { name: 'body-empty', type: 'REQUEST-BODY', value: { expression: '' }, field: 'value' },
    { name: 'body-attribute', type: 'REQUEST-BODY', value: { attribute: 'plan' }, field: 'value' },
    { name: 'type-percent', type: 'PERCENTAGE', value: { enabled: true }, field: 'type' },
    { name: 'type-lower', type: 'boolean', value: { enabled: true }, field: 'type' },
    { name: 'value-missing', type: 'BOOLEAN', value: undefined, field: 'value' },
  ];
  for (const { name, type, value, field } of rejected) {
    const response = await flags.postFlag(flagBody({ name, type, value, workspaceId: payments.id }));

    // THEN each is a 400 problem whose only errors entry is for that field
    const body = await expectProblem(response, 400, FEATURES);
    expect(
      body.errors.map((error: { field: string }) => error.field),
      name,
    ).toEqual([field]);
  }

  // AND the workspace lists only the accepted flags, under their stored names
  const listed = await listFlags(request, payments.name);
  expect(listed.map((flag) => flag.name)).toEqual(accepted.map((flag) => flag.name.toUpperCase()).sort());
});

test('a SCHEDULED value is a five-field UTC cron expression, and a timezone property is refused', async ({
  request,
  flags,
}) => {
  // SPEC feature-flags: S50, S51, S52, S53, S54, S55, S56, S57, S57a
  // GIVEN the Payments team workspace on a workflow
  const workflow = await flags.defaultWorkflow();
  const payments = await flags.workspace('Payments team', workflow.id);

  // WHEN the client creates SCHEDULED flags with valid cron expressions
  const accepted = [
    { name: 'cron-weekday', cron: '0 9 * * 1-5' },
    { name: 'cron-start-step', cron: '5/15 * * * *' },
    { name: 'cron-range-step', cron: '0 9-17/2 * * *' },
  ];
  for (const { name, cron } of accepted) {
    const response = await flags.postFlag(
      flagBody({ name, type: 'SCHEDULED', value: { cron }, workspaceId: payments.id }),
    );

    // THEN each is 201 and returns the value unchanged
    expect(response.status(), name).toBe(201);
    expect(((await response.json()) as FeatureFlag).value).toEqual({ cron });
  }

  // WHEN the client creates SCHEDULED flags with invalid cron expressions
  const rejected = [
    { name: 'cron-six-fields', cron: '0 0 9 * * 1' },
    { name: 'cron-minute', cron: '60 * * * *' },
    { name: 'cron-month-name', cron: '0 9 * * MON' },
    { name: 'cron-reversed', cron: '0 9-5 * * *' },
    { name: 'cron-zero-step', cron: '*/0 * * * *' },
  ];
  for (const { name, cron } of rejected) {
    const response = await flags.postFlag(
      flagBody({ name, type: 'SCHEDULED', value: { cron }, workspaceId: payments.id }),
    );

    // THEN each is a 400 problem with an errors entry for value
    const body = await expectProblem(response, 400, FEATURES);
    expect(body.errors, name).toEqual([expect.objectContaining({ field: 'value' })]);
  }

  // WHEN the client adds a top-level timezone property to a valid SCHEDULED flag
  const timezone = await flags.postFlag(
    flagBody({
      name: 'cron-timezone',
      type: 'SCHEDULED',
      value: { cron: '0 9 * * 1-5' },
      timezone: 'Europe/Berlin',
      workspaceId: payments.id,
    }),
  );

  // THEN the response is a 400 for timezone, and nothing is stored
  const body = await expectProblem(timezone, 400, FEATURES);
  expect(body.errors.map((error: { field: string }) => error.field)).toEqual(['timezone']);
  expect((await listFlags(request, payments.name)).map((flag) => flag.name)).toEqual(
    accepted.map((flag) => flag.name.toUpperCase()).sort(),
  );
});

test('a type change is accepted only when the value matches the new type', async ({ request, flags }) => {
  // SPEC feature-flags: S80, S81
  // GIVEN the Payments team workspace, a BOOLEAN flag mode-switch at ETag "1", and a BOOLEAN flag mode-locked at ETag "1"
  const workflow = await flags.defaultWorkflow();
  const payments = await flags.workspace('Payments team', workflow.id);
  const switchable = await flags.postFlag(flagBody({ name: 'mode-switch', workspaceId: payments.id }));
  expect(switchable.status()).toBe(201);
  const switchPath = `${FEATURES}/${((await switchable.json()) as FeatureFlag).id}`;
  const locked = await flags.postFlag(flagBody({ name: 'mode-locked', workspaceId: payments.id }));
  expect(locked.status()).toBe(201);
  const lockedFlag = (await locked.json()) as FeatureFlag;
  const lockedPath = `${FEATURES}/${lockedFlag.id}`;

  // WHEN the client changes mode-switch to HTTP-HEADER with a matching value, using If-Match "1"
  const changed = await request.put(switchPath, {
    headers: { 'If-Match': '"1"' },
    data: flagBody({
      name: 'mode-switch',
      type: 'HTTP-HEADER',
      value: { name: 'X-Region', value: 'eu' },
      workspaceId: payments.id,
    }),
  });

  // THEN the response is 200 with the new type and value, and ETag "2"
  expect(changed.status()).toBe(200);
  expect(changed.headers()['etag']).toBe('"2"');
  expect(await changed.json()).toMatchObject({ type: 'HTTP-HEADER', value: { name: 'X-Region', value: 'eu' } });

  // WHEN the client changes mode-locked to SCHEDULED while keeping the BOOLEAN value
  const mismatched = await request.put(lockedPath, {
    headers: { 'If-Match': '"1"' },
    data: flagBody({ name: 'mode-locked', type: 'SCHEDULED', value: { enabled: true }, workspaceId: payments.id }),
  });

  // THEN the response is a 400 for value, and mode-locked is still BOOLEAN at ETag "1"
  const body = await expectProblem(mismatched, 400, lockedPath);
  expect(body.errors).toEqual([expect.objectContaining({ field: 'value' })]);
  await expectStored(request, lockedPath, lockedFlag, '"1"');
});

test('a flag is shared in the submitted order, and the sharing rules are refused', async ({ request, flags }) => {
  // SPEC feature-flags: S17, S18, S19, S20, S21, S22, S35, S36, S77
  // GIVEN Payments team, Search team and Billing team on one workflow, and Global's identifier
  const workflow = await flags.defaultWorkflow();
  const payments = await flags.workspace('Payments team', workflow.id);
  const search = await flags.workspace('Search team', workflow.id);
  const billing = await flags.workspace('Billing team', workflow.id);
  const global = await readGlobal(request);

  // WHEN the client creates MULTI-SHARE owned by Payments team, shared with Search team then Billing team
  const multi = await flags.postFlag(
    flagBody({ name: 'MULTI-SHARE', workspaceId: payments.id, sharedWorkspaces: [search.id, billing.id] }),
  );

  // THEN the response is 201 and sharedWorkspaces holds the two identifiers in that order
  expect(multi.status()).toBe(201);
  expect(((await multi.json()) as FeatureFlag).sharedWorkspaces).toEqual([search.id, billing.id]);

  // WHEN the client creates flags that name the owner, repeat a workspace, name Global, name an unknown workspace, or
  // name a malformed identifier
  const refused: Array<{ name: string; sharedWorkspaces: string[]; field: string; code?: string }> = [
    { name: 'own-share', sharedWorkspaces: [payments.id], field: 'sharedWorkspaces[0]', code: 'SHARED_WITH_OWNER' },
    { name: 'dup-share', sharedWorkspaces: [search.id, search.id], field: 'sharedWorkspaces[1]', code: 'DUPLICATE' },
    { name: 'global-share', sharedWorkspaces: [global.body.id], field: 'sharedWorkspaces[0]', code: 'GLOBAL_NOT_SHAREABLE' },
    { name: 'unknown-share', sharedWorkspaces: [search.id, randomUUID()], field: 'sharedWorkspaces[1]', code: 'UNKNOWN_WORKSPACE' },
    { name: 'malformed-share', sharedWorkspaces: ['not-a-uuid'], field: 'sharedWorkspaces[0]' },
  ];
  for (const { name, sharedWorkspaces, field, code } of refused) {
    const response = await flags.postFlag(flagBody({ name, workspaceId: payments.id, sharedWorkspaces }));

    // THEN each is a 400 problem whose only errors entry names the entry at fault
    const body = await expectProblem(response, 400, FEATURES);
    expect(body.errors, name).toEqual([code ? fieldError(field, code) : expect.objectContaining({ field })]);
  }

  // WHEN the client creates RATE-LIMIT shared with Search team, then updates it with the same share unchanged
  const rate = await flags.postFlag(flagBody({ name: 'RATE-LIMIT', workspaceId: payments.id, sharedWorkspaces: [search.id] }));
  expect(rate.status()).toBe(201);
  const rateFlag = (await rate.json()) as FeatureFlag;
  const ratePath = `${FEATURES}/${rateFlag.id}`;
  const same = await request.put(ratePath, {
    headers: { 'If-Match': '"1"' },
    data: flagBody({ name: 'RATE-LIMIT', workspaceId: payments.id, sharedWorkspaces: [search.id] }),
  });

  // THEN the kept share is not a repeat: the response is 200 with ETag "2"
  expect(same.status()).toBe(200);
  expect(same.headers()['etag']).toBe('"2"');
  const sameFlag = (await same.json()) as FeatureFlag;

  // WHEN the client updates RATE-LIMIT with Search team listed twice
  const repeated = await request.put(ratePath, {
    headers: { 'If-Match': '"2"' },
    data: flagBody({ name: 'RATE-LIMIT', workspaceId: payments.id, sharedWorkspaces: [search.id, search.id] }),
  });

  // THEN the response is a 400 for the second entry, and RATE-LIMIT keeps its share and ETag "2"
  const repeatedBody = await expectProblem(repeated, 400, ratePath);
  expect(repeatedBody.errors).toEqual([fieldError('sharedWorkspaces[1]', 'DUPLICATE')]);
  await expectStored(request, ratePath, sameFlag, '"2"');

  // WHEN the client creates PAY-API shared with Search team, then moves its owner to Search team, keeping that share
  const pay = await flags.postFlag(flagBody({ name: 'PAY-API', workspaceId: payments.id, sharedWorkspaces: [search.id] }));
  expect(pay.status()).toBe(201);
  const payFlag = (await pay.json()) as FeatureFlag;
  const payPath = `${FEATURES}/${payFlag.id}`;
  const moved = await request.put(payPath, {
    headers: { 'If-Match': '"1"' },
    data: flagBody({ name: 'PAY-API', workspaceId: search.id, sharedWorkspaces: [search.id] }),
  });

  // THEN the response is a 400 for the kept share to the new owner, and PAY-API keeps its owner and ETag "1"
  const movedBody = await expectProblem(moved, 400, payPath);
  expect(movedBody.errors).toEqual([fieldError('sharedWorkspaces[0]', 'SHARED_WITH_OWNER')]);
  await expectStored(request, payPath, payFlag, '"1"');

  // AND the refusals stored nothing: Search team sees exactly the three flags shared into it, and Billing team sees one
  expect((await listFlags(request, search.name)).map((flag) => flag.name)).toEqual(['MULTI-SHARE', 'PAY-API', 'RATE-LIMIT']);
  expect((await listFlags(request, billing.name)).map((flag) => flag.name)).toEqual(['MULTI-SHARE']);
});

test('a create is refused when its workspace already sees the name, and allowed in a workspace that does not', async ({
  request,
  flags,
}) => {
  // SPEC feature-flags: S25, S26, S29, S30
  // GIVEN Payments team owns PAYMENTS-API, shared with Search team, and Billing team has no flag
  const workflow = await flags.defaultWorkflow();
  const payments = await flags.workspace('Payments team', workflow.id);
  const search = await flags.workspace('Search team', workflow.id);
  const billing = await flags.workspace('Billing team', workflow.id);
  const owned = await flags.postFlag(
    flagBody({ name: 'PAYMENTS-API', workspaceId: payments.id, sharedWorkspaces: [search.id] }),
  );
  expect(owned.status()).toBe(201);

  // WHEN Payments team creates payments-api itself
  const same = await flags.postFlag(flagBody({ name: 'payments-api', workspaceId: payments.id }));

  // THEN the response is a 409 problem naming the clash, and Payments team still sees one PAYMENTS-API
  const clash = await expectProblem(same, 409, FEATURES);
  expect(clash).toMatchObject({ type: `${PROBLEM_TYPE_BASE}feature-flag-name-clash`, title: 'Feature flag name clash' });
  expect(clash.detail).toMatch(/PAYMENTS-API/);
  expect((await listFlags(request, payments.name)).map((flag) => flag.name)).toEqual(['PAYMENTS-API']);

  // WHEN Search team creates payments-api, which it already sees as shared
  const seen = await flags.postFlag(flagBody({ name: 'payments-api', workspaceId: search.id }));

  // THEN the response is a 409 problem, and Search team still sees only the shared PAYMENTS-API
  await expectProblem(seen, 409, FEATURES);
  expect((await listFlags(request, search.name)).map((flag) => flag.name)).toEqual(['PAYMENTS-API']);

  // WHEN Billing team creates payments-api, which no shared flag reaches
  const other = await flags.postFlag(flagBody({ name: 'payments-api', workspaceId: billing.id }));

  // THEN the response is 201 and the name is stored in uppercase
  expect(other.status()).toBe(201);
  expect(((await other.json()) as FeatureFlag).name).toBe('PAYMENTS-API');
});

test('an update is refused when the target workspace already sees the name, and changes nothing', async ({
  request,
  flags,
}) => {
  // SPEC feature-flags: S27, S31, S32, S33, S34
  // GIVEN Payments team, Search team and Billing team, and the clashing flags described at each step
  const workflow = await flags.defaultWorkflow();
  const payments = await flags.workspace('Payments team', workflow.id);
  const search = await flags.workspace('Search team', workflow.id);
  const billing = await flags.workspace('Billing team', workflow.id);

  // Share clash (S27): Payments team's CHECKOUT-API is shared into Search team, which owns CHECKOUT-API.
  const checkoutOwner = await flags.postFlag(flagBody({ name: 'CHECKOUT-API', workspaceId: payments.id }));
  expect(checkoutOwner.status()).toBe(201);
  expect((await flags.postFlag(flagBody({ name: 'CHECKOUT-API', workspaceId: search.id }))).status()).toBe(201);
  const checkout = (await checkoutOwner.json()) as FeatureFlag;
  const checkoutPath = `${FEATURES}/${checkout.id}`;

  // WHEN Payments team shares CHECKOUT-API with Search team
  const shareClash = await request.put(checkoutPath, {
    headers: { 'If-Match': '"1"' },
    data: flagBody({ name: 'CHECKOUT-API', workspaceId: payments.id, sharedWorkspaces: [search.id] }),
  });

  // THEN the response is a 409 problem, and CHECKOUT-API keeps its sharing and ETag "1"
  await expectProblem(shareClash, 409, checkoutPath);
  await expectStored(request, checkoutPath, checkout, '"1"');

  // Owner clash (S31): Payments team's CORE-SWITCH is shared into Search team; Billing team owns its own CORE-SWITCH.
  expect(
    (await flags.postFlag(flagBody({ name: 'CORE-SWITCH', workspaceId: payments.id, sharedWorkspaces: [search.id] }))).status(),
  ).toBe(201);
  const coreSwitch = await flags.postFlag(flagBody({ name: 'CORE-SWITCH', workspaceId: billing.id }));
  expect(coreSwitch.status()).toBe(201);
  const coreSwitchFlag = (await coreSwitch.json()) as FeatureFlag;
  const coreSwitchPath = `${FEATURES}/${coreSwitchFlag.id}`;

  // WHEN Billing team's CORE-SWITCH is moved to Search team
  const moved = await request.put(coreSwitchPath, {
    headers: { 'If-Match': '"1"' },
    data: flagBody({ name: 'CORE-SWITCH', workspaceId: search.id }),
  });

  // THEN the response is a 409 problem, and the flag keeps its owner and ETag "1"
  await expectProblem(moved, 409, coreSwitchPath);
  await expectStored(request, coreSwitchPath, coreSwitchFlag, '"1"');

  // Rename clash (S32): Payments team shares CHARGE-API with Billing team; Search team's ORDERS is shared with Billing
  // team, and is renamed to CHARGE-API while keeping that share.
  expect(
    (await flags.postFlag(flagBody({ name: 'CHARGE-API', workspaceId: payments.id, sharedWorkspaces: [billing.id] }))).status(),
  ).toBe(201);
  const orders = await flags.postFlag(flagBody({ name: 'ORDERS', workspaceId: search.id, sharedWorkspaces: [billing.id] }));
  expect(orders.status()).toBe(201);
  const ordersFlag = (await orders.json()) as FeatureFlag;
  const ordersPath = `${FEATURES}/${ordersFlag.id}`;

  // WHEN ORDERS is renamed to charge-api with the kept share to Billing team
  const renamed = await request.put(ordersPath, {
    headers: { 'If-Match': '"1"' },
    data: flagBody({ name: 'charge-api', workspaceId: search.id, sharedWorkspaces: [billing.id] }),
  });

  // THEN the response is a 409 problem, and ORDERS keeps its name and ETag "1"
  await expectProblem(renamed, 409, ordersPath);
  await expectStored(request, ordersPath, ordersFlag, '"1"');

  // Target already shares the name (S34): Payments team shares QUOTA-SVC with Search team; Billing team owns QUOTA-SVC
  // and shares it with Search team.
  expect(
    (await flags.postFlag(flagBody({ name: 'QUOTA-SVC', workspaceId: payments.id, sharedWorkspaces: [search.id] }))).status(),
  ).toBe(201);
  const quota = await flags.postFlag(flagBody({ name: 'QUOTA-SVC', workspaceId: billing.id }));
  expect(quota.status()).toBe(201);
  const quotaFlag = (await quota.json()) as FeatureFlag;
  const quotaPath = `${FEATURES}/${quotaFlag.id}`;

  // WHEN Billing team shares its QUOTA-SVC with Search team
  const quotaShare = await request.put(quotaPath, {
    headers: { 'If-Match': '"1"' },
    data: flagBody({ name: 'QUOTA-SVC', workspaceId: billing.id, sharedWorkspaces: [search.id] }),
  });

  // THEN the response is a 409 problem, and the flag keeps its sharing and ETag "1"
  await expectProblem(quotaShare, 409, quotaPath);
  await expectStored(request, quotaPath, quotaFlag, '"1"');

  // Target owns the name (S33): Payments team owns RATE-LIMIT; Billing team owns its own and shares it with Payments.
  expect((await flags.postFlag(flagBody({ name: 'RATE-LIMIT', workspaceId: payments.id }))).status()).toBe(201);
  const billingRate = await flags.postFlag(flagBody({ name: 'RATE-LIMIT', workspaceId: billing.id }));
  expect(billingRate.status()).toBe(201);
  const billingRateFlag = (await billingRate.json()) as FeatureFlag;
  const billingRatePath = `${FEATURES}/${billingRateFlag.id}`;
  const ownerShare = await request.put(billingRatePath, {
    headers: { 'If-Match': '"1"' },
    data: flagBody({ name: 'RATE-LIMIT', workspaceId: billing.id, sharedWorkspaces: [payments.id] }),
  });

  // THEN the response is a 409 problem, and the flag keeps its sharing and ETag "1"
  await expectProblem(ownerShare, 409, billingRatePath);
  await expectStored(request, billingRatePath, billingRateFlag, '"1"');
});

test('a create racing the delete of its owning workspace ends in one of the two allowed outcomes', async ({
  request,
  flags,
}) => {
  // SPEC feature-flags: S86
  // GIVEN the Payments team workspace on a workflow
  const workflow = await flags.defaultWorkflow();
  const payments = await flags.workspace('Payments team', workflow.id);
  const path = `${WORKSPACES}/${payments.id}`;

  // WHEN the client creates a flag owned by Payments team and deletes Payments team at the same time
  const [created, deleted] = await Promise.all([
    flags.postFlag(flagBody({ name: 'owned-flag', workspaceId: payments.id })),
    request.delete(path),
  ]);

  // THEN either the create is 201 and the delete is refused as in use, or the delete is 204 and the create is a 400
  // for an unknown workspace; a 500 or any other pair fails the test
  if (created.status() === 201) {
    expect(deleted.status()).toBe(409);
    const refusal = await expectProblem(deleted, 409, path);
    expect(refusal.detail).toContain('OWNED-FLAG');
    expect((await request.get(path)).status()).toBe(200);
  } else {
    expect(deleted.status()).toBe(204);
    const refused = await expectProblem(created, 400, FEATURES);
    expect(refused.errors).toEqual([fieldError('workspaceId', 'UNKNOWN_WORKSPACE')]);
    expect((await request.get(path)).status()).toBe(404);
  }
});

test('precedence: a body fault before an unknown owner, a sharing rule before a clash, and a malformed If-Match first', async ({
  request,
  flags,
}) => {
  // SPEC feature-flags: S78, S79, S82, S83, S84, S85
  // GIVEN Payments team owns DUP-CHECK at ETag "1", and Global's identifier
  const global = await readGlobal(request);
  const workflow = await flags.defaultWorkflow();
  const payments = await flags.workspace('Payments team', workflow.id);
  const owned = await flags.postFlag(flagBody({ name: 'DUP-CHECK', workspaceId: payments.id }));
  expect(owned.status()).toBe(201);
  const ownedFlag = (await owned.json()) as FeatureFlag;
  const ownedPath = `${FEATURES}/${ownedFlag.id}`;
  const unknownOwner = randomUUID();

  // WHEN the client creates a 2-character name owned by an unknown workspace
  const invalidOnUnknown = await flags.postFlag(flagBody({ name: 'ab', workspaceId: unknownOwner }));

  // THEN the body fault is reported, not the unknown owner
  const invalidBody = await expectProblem(invalidOnUnknown, 400, FEATURES);
  expect(invalidBody.errors.map((error: { field: string }) => error.field)).toEqual(['name']);

  // WHEN the client creates a flag owned by an unknown workspace that also shares with Global
  const unknownAndGlobal = await flags.postFlag(
    flagBody({ name: 'ghost-global', workspaceId: unknownOwner, sharedWorkspaces: [global.body.id] }),
  );

  // THEN the unknown owner is reported before the sharing rule
  const ownerBody = await expectProblem(unknownAndGlobal, 400, FEATURES);
  expect(ownerBody.errors.map((error: { field: string }) => error.field)).toEqual(['workspaceId']);

  // WHEN the client creates DUP-CHECK again, sharing it with its own owner
  const ownerShares = await flags.postFlag(
    flagBody({ name: 'DUP-CHECK', workspaceId: payments.id, sharedWorkspaces: [payments.id] }),
  );

  // THEN the sharing rule is reported before the clash
  const sharingBody = await expectProblem(ownerShares, 400, FEATURES);
  expect(sharingBody.errors).toEqual([fieldError('sharedWorkspaces[0]', 'SHARED_WITH_OWNER')]);

  // WHEN the client creates dup-check with a valid body, where Payments team already owns the name
  const clash = await flags.postFlag(flagBody({ name: 'dup-check', workspaceId: payments.id }));

  // THEN the clash is reported last, as a 409
  await expectProblem(clash, 409, FEATURES);

  // WHEN the client updates an unknown flag with If-Match "abc", and updates DUP-CHECK with If-Match "abc"
  const unknownFlag = `${FEATURES}/${randomUUID()}`;
  const unknownUpdate = await request.put(unknownFlag, {
    headers: { 'If-Match': 'abc' },
    data: flagBody({ name: 'DUP-CHECK', workspaceId: payments.id }),
  });
  const malformedOnExisting = await request.put(ownedPath, {
    headers: { 'If-Match': 'abc' },
    data: flagBody({ name: 'DUP-CHECK', workspaceId: payments.id, description: 'Malformed tag' }),
  });

  // THEN each is a 412, the unknown one is not reported as a 404, and the existing flag keeps ETag "1"
  await expectProblem(unknownUpdate, 412, unknownFlag);
  await expectProblem(malformedOnExisting, 412, ownedPath);
  await expectStored(request, ownedPath, ownedFlag, '"1"');
});

test('concurrent creates of one name in one workspace produce one 201 and one 409', async ({ request, flags }) => {
  // SPEC feature-flags: S28
  // GIVEN the Payments team workspace on a workflow
  const workflow = await flags.defaultWorkflow();
  const payments = await flags.workspace('Payments team', workflow.id);

  // WHEN the client sends two creates at the same time, named canary-flag and CANARY-FLAG
  const [first, second] = await Promise.all([
    flags.postFlag(flagBody({ name: 'canary-flag', workspaceId: payments.id })),
    flags.postFlag(flagBody({ name: 'CANARY-FLAG', workspaceId: payments.id })),
  ]);

  // THEN the statuses are exactly 201 and 409, the 409 is a problem, and one flag with that name exists
  expect([first.status(), second.status()].sort()).toEqual([201, 409]);
  const loser = first.status() === 409 ? first : second;
  await expectProblem(loser, 409, FEATURES);
  expect((await listFlags(request, payments.name)).map((flag) => flag.name)).toEqual(['CANARY-FLAG']);
});

test('malformed, unreadable, unknown-field and oversized requests are 4xx problems that store nothing', async ({
  request,
  flags,
}) => {
  // SPEC feature-flags: S88, S89, S90, S91, S92 (S92 partial: see e2e-test.md, section 3)
  // GIVEN the Payments team workspace on a workflow
  const workflow = await flags.defaultWorkflow();
  const payments = await flags.workspace('Payments team', workflow.id);

  // WHEN the client sends broken JSON, a text/plain body, a valid body with an extra color property, and a GET on a
  // path that is not a UUID
  const broken = await request.post(FEATURES, { headers: { 'Content-Type': 'application/json' }, data: '{"name":' });
  const plain = await request.post(FEATURES, {
    headers: { 'Content-Type': 'text/plain' },
    data: 'name=payments-api',
  });
  const extra = await flags.postFlag(flagBody({ name: 'extra-color', workspaceId: payments.id, color: 'blue' }));
  const badPath = `${FEATURES}/not-a-uuid`;
  const badId = await request.get(badPath);

  // THEN each is a 400 problem with its instance set to the request path
  await expectProblem(broken, 400, FEATURES);
  await expectProblem(plain, 400, FEATURES);
  const extraBody = await expectProblem(extra, 400, FEATURES);
  expect(extraBody.errors.map((error: { field: string }) => error.field)).toEqual(['color']);
  await expectProblem(badId, 400, badPath);

  // WHEN the client posts a valid body padded with whitespace to more than 256 KB, so size is its only fault
  const valid = JSON.stringify(
    flagBody({ name: 'oversized-flag', workspaceId: payments.id }),
  );
  const oversizedBody = `{${' '.repeat(300_000)}${valid.slice(1)}`;
  expect(new TextEncoder().encode(oversizedBody).length).toBeGreaterThan(256 * 1024);
  const oversized = await request.post(FEATURES, {
    headers: { 'Content-Type': 'application/json' },
    data: oversizedBody,
  });

  // THEN the status is 4xx, never 5xx, with a problem body whose status matches
  const status = oversized.status();
  expect(status).toBeGreaterThanOrEqual(400);
  expect(status).toBeLessThan(500);
  expect(oversized.headers()['content-type']).toContain('application/problem+json');
  expect((await oversized.json()).status).toBe(status);

  // AND the workspace lists no flag
  expect(await listFlags(request, payments.name)).toEqual([]);
});

test('the feature flag API serves a client that sends the admin token', async ({ request, flags }) => {
  // SPEC feature-flags: S93, S94 (the accepted risk ended; the 401 rule is asserted in api-authentication.spec.ts)
  // GIVEN the Payments team workspace on a workflow, and a client that sends the admin token (the request fixture sends it)
  const workflow = await flags.defaultWorkflow();
  const payments = await flags.workspace('Payments team', workflow.id);

  // WHEN the client lists feature flags and creates one
  const list = await request.get(FEATURES);
  const created = await flags.postFlag(flagBody({ name: 'open-access', workspaceId: payments.id }));

  // THEN the list is 200 with application/json, and the create is 201
  expect(list.status()).toBe(200);
  expect(list.headers()['content-type']).toContain('application/json');
  expect(created.status()).toBe(201);
});
