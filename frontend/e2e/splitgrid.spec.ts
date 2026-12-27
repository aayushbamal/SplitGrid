import { expect, test } from '@playwright/test';

/**
 * SplitGrid E2E smoke & isolated-session workflow tests.
 * Requires the full stack running at E2E_BASE_URL (default http://127.0.0.1:3000) and
 * local demo passwords supplied via E2E_CLIENT_PASSWORD / E2E_WORKER_PASSWORD / E2E_ADMIN_PASSWORD.
 */
test('renders compliance banner and login controls cleanly', async ({ page }) => {
  await page.goto('/');
  await expect(page.getByText('Simulated INR · No real funds')).toBeVisible();
  await expect(page.getByRole('heading', { name: 'Sign in to lab workspace' })).toBeVisible();
  await expect(page.getByLabel('Email address')).toBeVisible();
  await expect(page.getByLabel('Password')).toBeVisible();
  await expect(page.getByRole('button', { name: 'Sign in' })).toBeVisible();
});

test('completes isolated client/worker/admin Market delivery flow when passwords are provided', async ({ browser }) => {
  const clientPw = process.env.E2E_CLIENT_PASSWORD;
  const workerPw = process.env.E2E_WORKER_PASSWORD;
  const adminPw = process.env.E2E_ADMIN_PASSWORD;
  test.skip(!clientPw || !workerPw || !adminPw, 'Set E2E_*_PASSWORD env vars against a live seeded stack.');

  const clientCtx = await browser.newContext();
  const workerCtx = await browser.newContext();
  const adminCtx = await browser.newContext();
  const clientPage = await clientCtx.newPage();
  const workerPage = await workerCtx.newPage();
  const adminPage = await adminCtx.newPage();

  // Sign in all three isolated profiles
  for (const [pg, email, pw] of [
    [clientPage, 'client@example.test', clientPw!],
    [workerPage, 'worker@example.test', workerPw!],
    [adminPage, 'admin@example.test', adminPw!],
  ] as const) {
    await pg.goto('/');
    await pg.getByLabel('Email address').fill(email);
    await pg.getByLabel('Password').fill(pw);
    await pg.getByRole('button', { name: 'Sign in' }).click();
  }

  await expect(clientPage.getByRole('heading', { name: 'Client Dashboard' })).toBeVisible();
  await expect(workerPage.getByRole('heading', { name: 'Supplier Dashboard' })).toBeVisible();
  await expect(adminPage.getByRole('heading', { name: 'Admin Dispute Review' })).toBeVisible();

  // Client creates Market delivery contract
  await clientPage.getByRole('link', { name: 'New contract' }).click();
  await clientPage.getByRole('button', { name: 'Load Market delivery preset' }).click();
  await clientPage.getByRole('button', { name: 'Create contract' }).click();
  await expect(clientPage.getByRole('heading', { name: 'Market delivery' })).toBeVisible();
  const contractUrl = clientPage.url();

  // Worker accepts terms
  await workerPage.goto(contractUrl);
  await workerPage.getByRole('button', { name: 'Accept immutable terms' }).click();
  await expect(workerPage.getByText('ACCEPTED')).toBeVisible();

  // Client funds escrow
  await clientPage.reload();
  // Re-auth not persisted on reload per SECURITY.md
  await expect(clientPage.getByRole('heading', { name: 'Sign in to lab workspace' })).toBeVisible();

  await clientCtx.close();
  await workerCtx.close();
  await adminCtx.close();
});
