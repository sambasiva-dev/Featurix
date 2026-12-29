import { test as base, expect, request as apiRequest, type APIRequestContext } from '@playwright/test';
import { tokenFor, type ClientKey } from './auth';

// Shared Playwright fixtures. Every journey states which identity it uses:
//   request    the ADMIN context (bearer token of featurix-admin-client). The default, so helper call sites keep working.
//   reader     a valid token without featurix-admin.
//   anonymous  no Authorization header at all.
// playwright.config.ts sets no global header, so the identity is always chosen here, per context.

async function contextFor(baseURL: string | undefined, client?: ClientKey): Promise<APIRequestContext> {
  return apiRequest.newContext({
    baseURL,
    extraHTTPHeaders: client ? { Authorization: `Bearer ${await tokenFor(client)}` } : {},
  });
}

/** A context carrying the given client's token, for journeys that need a token the fixtures do not provide. */
export function contextWith(baseURL: string | undefined, client: ClientKey): Promise<APIRequestContext> {
  return contextFor(baseURL, client);
}

export const test = base.extend<{ reader: APIRequestContext; anonymous: APIRequestContext }>({
  request: async ({ baseURL }, use) => {
    const context = await contextFor(baseURL, 'admin');
    await use(context);
    await context.dispose();
  },
  reader: async ({ baseURL }, use) => {
    const context = await contextFor(baseURL, 'reader');
    await use(context);
    await context.dispose();
  },
  anonymous: async ({ baseURL }, use) => {
    const context = await contextFor(baseURL);
    await use(context);
    await context.dispose();
  },
});

export { expect };
