import { expect, type Locator, type Page } from '@playwright/test';

export interface Viewport {
  name: string;
  width: number;
  height: number;
}

/** Anchos de verificación del rediseño (HU-UI-01 a HU-UI-13). */
export const VIEWPORTS: Viewport[] = [
  { name: '360', width: 360, height: 800 },
  { name: '768', width: 768, height: 1024 },
  { name: '1024', width: 1024, height: 768 },
  { name: '1440', width: 1440, height: 900 },
];

/** EC-2: el documento no es más ancho que el viewport. */
export async function expectNoHorizontalScroll(page: Page): Promise<void> {
  const widths = await page.evaluate(() => ({
    scroll: document.documentElement.scrollWidth,
    client: document.documentElement.clientWidth,
  }));
  expect(widths.scroll, 'scrollWidth del documento').toBeLessThanOrEqual(widths.client);
}

/** Ningún elemento del locator excede el ancho del viewport. */
export async function expectFitsViewport(page: Page, locator: Locator): Promise<void> {
  const viewport = page.viewportSize();
  expect(viewport).not.toBeNull();
  const box = await locator.boundingBox();
  expect(box).not.toBeNull();
  expect(box!.x + box!.width, 'borde derecho').toBeLessThanOrEqual(viewport!.width + 0.5);
  expect(box!.x, 'borde izquierdo').toBeGreaterThanOrEqual(-0.5);
}

/** EC-3: cada control visible del ámbito mide al menos 44×44 px (los inputs, 44 de alto). */
export async function expectTapTargets(page: Page, scope: Locator = page.locator('body')): Promise<void> {
  const selector = 'button, a.btn, nav a, input:not([type=hidden]), select, textarea';
  const controls = scope.locator(selector);
  const count = await controls.count();
  for (let i = 0; i < count; i++) {
    const control = controls.nth(i);
    if (!(await control.isVisible())) continue;
    const box = await control.boundingBox();
    if (!box) continue;
    const tag = await control.evaluate((el) => el.tagName.toLowerCase());
    const id = (await control.getAttribute('data-testid')) ?? `${tag}#${i}`;
    expect(box.height, `alto de ${id}`).toBeGreaterThanOrEqual(43.5);
    if (tag !== 'input' && tag !== 'select' && tag !== 'textarea') {
      expect(box.width, `ancho de ${id}`).toBeGreaterThanOrEqual(43.5);
    }
  }
}

/** EC-3: tras un Tab, el elemento activo muestra contorno. */
export async function expectFocusVisible(page: Page): Promise<void> {
  await page.keyboard.press('Tab');
  const outline = await page.evaluate(() => {
    const style = getComputedStyle(document.activeElement as Element);
    return { style: style.outlineStyle, width: parseFloat(style.outlineWidth) };
  });
  expect(outline.style).not.toBe('none');
  expect(outline.width).toBeGreaterThan(0);
}

/** Número de pistas de `grid-template-columns` calculadas. */
export async function gridColumns(locator: Locator): Promise<number> {
  const template = await locator.evaluate((el) => getComputedStyle(el).gridTemplateColumns);
  return template.split(' ').filter((track) => track !== '').length;
}
