import { test, expect } from '@playwright/test';

test.use({ storageState: { cookies: [], origins: [] } });

/** Simple creation suggests only what the open workspace can make: a data pack has no blocks or items. */
test('a data pack workspace suggests data pack ideas, a mod workspace mod ideas', async ({ page }) => {
  await page.addInitScript(() => localStorage.setItem('copperbench.workbench.mode', 'simple'));
  await page.goto('/');
  await page.waitForSelector('[data-testid="app-shell"]');
  const ideas = page.getByTestId('simple-creation-ideas');
  await expect(ideas).toContainText('做一块会发光的矿石');

  await page.click('[data-testid="scenario-switcher-trigger"]');
  await page.click('[data-testid="scenario-btn-data-pack"]');
  await expect(ideas).toContainText('添加一个用铁锭合成鞍的配方');
  await expect(ideas).toContainText('让僵尸额外掉落几颗铁粒');
  await expect(ideas).not.toContainText('矿石');
  await expect(ideas).not.toContainText('剑');
});
