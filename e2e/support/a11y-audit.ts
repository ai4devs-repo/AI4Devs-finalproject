import { expect, type Page } from '@playwright/test';

import { expectNoHorizontalScroll, expectTapTargets } from './responsive';

/**
 * Revisión manual asistida de accesibilidad (HU-UI-11). Sin axe: solo la API de `@playwright/test`.
 * Cada comprobación devuelve una lista de defectos en texto; vacía = cumple.
 */

const MIN_TEXT_CONTRAST = 4.5;
const MIN_LARGE_TEXT_CONTRAST = 3;
const MIN_CONTROL_BORDER_CONTRAST = 3;
const MAX_TABS = 160;

/** Estructura: un h1, sin saltos, marca sin encabezado, un main, ids únicos y referencias ARIA válidas. */
export async function auditStructure(page: Page): Promise<string[]> {
  return page.evaluate(() => {
    const problems: string[] = [];
    const visible = (el: Element): boolean => (el as HTMLElement).checkVisibility({ checkVisibilityCSS: true });
    const headings = Array.from(document.querySelectorAll('h1,h2,h3,h4,h5,h6,[role="heading"]')).filter(visible);
    const levelOf = (el: Element): number =>
      el.tagName.startsWith('H') ? Number(el.tagName[1]) : Number(el.getAttribute('aria-level') ?? 2);
    const h1 = headings.filter((h) => levelOf(h) === 1);
    if (h1.length !== 1) problems.push(`hay ${h1.length} h1 (se espera 1)`);
    let previous = 0;
    for (const heading of headings) {
      const level = levelOf(heading);
      if (level > previous + 1) problems.push(`salto de encabezado h${previous} -> h${level}: "${heading.textContent?.trim()}"`);
      previous = level;
    }
    const brand = document.querySelector('[data-testid="app-title"]');
    if (brand) {
      if (brand.closest('h1,h2,h3,h4,h5,h6,[role="heading"]')) problems.push('app-title es un encabezado');
      if (!brand.textContent?.trim()) problems.push('app-title sin texto');
    } else {
      problems.push('falta app-title');
    }
    const mains = Array.from(document.querySelectorAll('main')).filter(visible);
    if (mains.length !== 1) problems.push(`hay ${mains.length} main (se espera 1)`);

    const seen = new Set<string>();
    for (const el of Array.from(document.querySelectorAll('[id]'))) {
      if (seen.has(el.id)) problems.push(`id duplicado: ${el.id}`);
      seen.add(el.id);
    }
    for (const attr of ['aria-labelledby', 'aria-describedby', 'aria-controls']) {
      for (const el of Array.from(document.querySelectorAll(`[${attr}]`))) {
        for (const id of (el.getAttribute(attr) ?? '').split(/\s+/).filter(Boolean)) {
          if (!document.getElementById(id)) problems.push(`${attr}="${id}" no existe (${el.tagName.toLowerCase()})`);
        }
      }
    }
    return problems;
  });
}

/** Nombres accesibles: campos con etiqueta y botones/enlaces con nombre. */
export async function auditNames(page: Page): Promise<string[]> {
  return page.evaluate(() => {
    const problems: string[] = [];
    const visible = (el: Element): boolean => (el as HTMLElement).checkVisibility({ checkVisibilityCSS: true });
    const describe = (el: Element): string => el.getAttribute('data-testid') ?? el.tagName.toLowerCase();
    const textOf = (id: string): string => document.getElementById(id)?.textContent?.trim() ?? '';
    const nameOf = (el: Element): string => {
      const labelledby = el.getAttribute('aria-labelledby');
      if (labelledby) return labelledby.split(/\s+/).map(textOf).join(' ').trim();
      const aria = el.getAttribute('aria-label')?.trim();
      if (aria) return aria;
      const labels = (el as HTMLInputElement).labels;
      if (labels && labels.length > 0) return Array.from(labels).map((l) => l.textContent?.trim() ?? '').join(' ').trim();
      return '';
    };
    const fields = Array.from(document.querySelectorAll('input:not([type=hidden]),select,textarea')).filter(visible);
    for (const field of fields) {
      if (!nameOf(field)) problems.push(`campo sin etiqueta: ${describe(field)}`);
    }
    const actions = Array.from(document.querySelectorAll('button,a[href],[role="button"],[role="link"]')).filter(visible);
    for (const action of actions) {
      const name = nameOf(action) || action.textContent?.trim() || action.getAttribute('title')?.trim() || '';
      if (!name) problems.push(`botón o enlace sin nombre: ${describe(action)}`);
    }
    return problems;
  });
}

/** Anuncios: regiones vivas sin anidar ni duplicar el mismo mensaje (RN-UI-11.3). */
export async function auditLiveRegions(page: Page): Promise<string[]> {
  return page.evaluate(() => {
    const problems: string[] = [];
    const live = Array.from(document.querySelectorAll('[role="alert"],[role="status"],[aria-live]:not([aria-live="off"])'));
    const texts = new Map<string, number>();
    for (const region of live) {
      const parent = region.parentElement?.closest('[role="alert"],[role="status"],[aria-live]:not([aria-live="off"])');
      if (parent) problems.push(`región viva anidada: ${region.getAttribute('data-testid') ?? region.tagName}`);
      const text = (region.textContent ?? '').replace(/\s+/g, ' ').trim();
      if (text) texts.set(text, (texts.get(text) ?? 0) + 1);
    }
    for (const [text, count] of texts) {
      if (count > 1) problems.push(`mensaje anunciado ${count} veces: "${text.slice(0, 60)}"`);
    }
    return problems;
  });
}

/** Estados no solo por color: todo `[data-status]` visible lleva texto. */
export async function auditStatusText(page: Page): Promise<string[]> {
  return page.evaluate(() => {
    const problems: string[] = [];
    for (const el of Array.from(document.querySelectorAll('[data-status]'))) {
      if (!(el as HTMLElement).checkVisibility()) continue;
      if (!el.textContent?.trim()) problems.push(`estado sin texto: ${el.getAttribute('data-testid') ?? ''}`);
    }
    return problems;
  });
}

/** Contraste WCAG calculado sobre los estilos reales: texto >= 4,5:1 (3:1 si es grande) y bordes de campo >= 3:1. */
export async function auditContrast(page: Page): Promise<string[]> {
  return page.evaluate(
    ({ minText, minLarge, minBorder }) => {
      type Rgba = [number, number, number, number];
      const parse = (value: string): Rgba | null => {
        const rgb = /^rgba?\(\s*([\d.]+)[ ,]+([\d.]+)[ ,]+([\d.]+)(?:\s*[,/]\s*([\d.]+%?))?\s*\)$/.exec(value);
        if (rgb) {
          const alpha = rgb[4] === undefined ? 1 : rgb[4].endsWith('%') ? parseFloat(rgb[4]) / 100 : parseFloat(rgb[4]);
          return [Number(rgb[1]), Number(rgb[2]), Number(rgb[3]), alpha];
        }
        const srgb = /^color\(srgb\s+([\d.]+)\s+([\d.]+)\s+([\d.]+)(?:\s*\/\s*([\d.]+))?\)$/.exec(value);
        if (srgb) return [Number(srgb[1]) * 255, Number(srgb[2]) * 255, Number(srgb[3]) * 255, srgb[4] === undefined ? 1 : Number(srgb[4])];
        return null;
      };
      const over = (top: Rgba, bottom: Rgba): Rgba => {
        const a = top[3] + bottom[3] * (1 - top[3]);
        if (a === 0) return [0, 0, 0, 0];
        const mix = (i: number): number => (top[i] * top[3] + bottom[i] * bottom[3] * (1 - top[3])) / a;
        return [mix(0), mix(1), mix(2), a];
      };
      const background = (el: Element | null): Rgba => {
        const layers: Rgba[] = [];
        for (let node = el; node; node = node.parentElement) {
          const color = parse(getComputedStyle(node).backgroundColor);
          if (color && color[3] > 0) {
            layers.push(color);
            if (color[3] === 1) break;
          }
        }
        let result: Rgba = [255, 255, 255, 1];
        for (const layer of layers.reverse()) result = over(layer, result);
        return result;
      };
      const channel = (v: number): number => {
        const s = v / 255;
        return s <= 0.03928 ? s / 12.92 : ((s + 0.055) / 1.055) ** 2.4;
      };
      const luminance = (c: Rgba): number => 0.2126 * channel(c[0]) + 0.7152 * channel(c[1]) + 0.0722 * channel(c[2]);
      const ratio = (a: Rgba, b: Rgba): number => {
        const [hi, lo] = [luminance(a), luminance(b)].sort((x, y) => y - x);
        return (hi + 0.05) / (lo + 0.05);
      };
      const label = (el: Element): string => el.getAttribute('data-testid') ?? `${el.tagName.toLowerCase()}.${el.className}`;

      const problems: string[] = [];
      const checked = new Set<Element>();
      const walker = document.createTreeWalker(document.body, NodeFilter.SHOW_TEXT);
      for (let node = walker.nextNode(); node; node = walker.nextNode()) {
        const el = node.parentElement;
        if (!el || checked.has(el) || !node.textContent?.trim()) continue;
        if (['SCRIPT', 'STYLE', 'OPTION'].includes(el.tagName)) continue;
        if (!el.checkVisibility({ checkVisibilityCSS: true, checkOpacity: true })) continue;
        if (el.closest('[disabled],[aria-disabled="true"]')) continue;
        const rect = el.getBoundingClientRect();
        if (rect.width === 0 || rect.height === 0) continue;
        checked.add(el);
        const style = getComputedStyle(el);
        const bg = background(el);
        const fgRaw = parse(style.color);
        if (!fgRaw) continue;
        const fg = over(fgRaw, bg);
        const size = parseFloat(style.fontSize);
        const large = size >= 24 || (size >= 18.66 && Number(style.fontWeight) >= 700);
        const min = large ? minLarge : minText;
        const value = ratio(fg, bg);
        if (value < min) problems.push(`contraste ${value.toFixed(2)}:1 < ${min} en ${label(el)} ("${node.textContent.trim().slice(0, 30)}")`);
      }
      for (const field of Array.from(document.querySelectorAll('input:not([type=hidden]):not([type=checkbox]):not([type=radio]),select,textarea'))) {
        if (!(field as HTMLElement).checkVisibility() || (field as HTMLInputElement).disabled) continue;
        const style = getComputedStyle(field);
        const border = parse(style.borderTopColor);
        if (!border || parseFloat(style.borderTopWidth) === 0) continue;
        const parentBg = background(field.parentElement);
        const value = ratio(over(border, parentBg), parentBg);
        if (value < minBorder) problems.push(`borde de campo ${value.toFixed(2)}:1 < ${minBorder} en ${label(field)}`);
        const fieldBg = background(field);
        const color = parse(style.color);
        if (color && ratio(over(color, fieldBg), fieldBg) < minText) problems.push(`texto del campo con poco contraste en ${label(field)}`);
      }
      return problems;
    },
    { minText: MIN_TEXT_CONTRAST, minLarge: MIN_LARGE_TEXT_CONTRAST, minBorder: MIN_CONTROL_BORDER_CONTRAST },
  );
}

/**
 * Recorre la página solo con Tab: devuelve defectos de foco (contorno ausente, tapado o fuera de pantalla),
 * de orden (distinto al del DOM, `tabindex` positivo) y de alcance (controles visibles a los que Tab no llega).
 */
export async function auditKeyboard(page: Page): Promise<{ problems: string[]; order: string[] }> {
  await page.evaluate(() => {
    (document.activeElement as HTMLElement | null)?.blur();
    window.scrollTo(0, 0);
    // El punto de partida de la navegación secuencial vuelve al inicio del documento.
    window.getSelection()?.collapse(document.body, 0);
    document.body.setAttribute('data-a11y-audit', '1');
  });
  const problems: string[] = [];
  const order: string[] = [];
  const positive = await page.evaluate(() =>
    Array.from(document.querySelectorAll('[tabindex]'))
      .filter((el) => Number(el.getAttribute('tabindex')) > 0)
      .map((el) => el.getAttribute('data-testid') ?? el.tagName.toLowerCase()),
  );
  for (const name of positive) problems.push(`tabindex positivo en ${name}`);

  const visited: string[] = [];
  for (let i = 0; i < MAX_TABS; i++) {
    await page.keyboard.press('Tab');
    const stop = await page.evaluate((index) => {
      const el = document.activeElement as HTMLElement | null;
      if (!el || el === document.body || el.tagName === 'HTML') return null;
      if (!el.dataset['a11yIdx']) el.dataset['a11yIdx'] = String(index);
      const style = getComputedStyle(el);
      const rect = el.getBoundingClientRect();
      const cx = Math.min(Math.max(rect.left + rect.width / 2, 0), window.innerWidth - 1);
      const cy = Math.min(Math.max(rect.top + rect.height / 2, 0), window.innerHeight - 1);
      const top = document.elementFromPoint(cx, cy);
      return {
        name: el.getAttribute('data-testid') ?? `${el.tagName.toLowerCase()}#${el.id}`,
        idx: el.dataset['a11yIdx'],
        again: el.dataset['a11yVisited'] === '1',
        outlineStyle: style.outlineStyle,
        outlineWidth: parseFloat(style.outlineWidth),
        hasShadow: style.boxShadow !== 'none',
        covered: !!top && top !== el && !el.contains(top) && !top.contains(el),
        outOfViewport: rect.right > window.innerWidth + 0.5 || rect.left < -0.5,
        mark: (el.dataset['a11yVisited'] = '1'),
      };
    }, i);
    // Tras el último control Tab pasa por el navegador (sin elemento activo) y vuelve al primero.
    if (!stop) continue;
    // Un campo de fecha ocupa varios Tab (día, mes y año): el mismo elemento seguido no cuenta como vuelta.
    if (order[order.length - 1] === stop.name) continue;
    if (stop.again) break;
    visited.push(stop.name);
    order.push(stop.name);
    if (stop.outlineStyle === 'none' || stop.outlineWidth <= 0) {
      if (!stop.hasShadow) problems.push(`sin indicador de foco: ${stop.name}`);
    }
    if (stop.covered) problems.push(`foco tapado por otro elemento: ${stop.name}`);
    if (stop.outOfViewport) problems.push(`foco fuera del ancho visible: ${stop.name}`);
  }

  const report = await page.evaluate(() => {
    const visible = (el: Element): boolean => (el as HTMLElement).checkVisibility({ checkVisibilityCSS: true });
    const selector =
      'a[href],button:not([disabled]),input:not([type=hidden]):not([disabled]),select:not([disabled]),textarea:not([disabled]),[tabindex]:not([tabindex="-1"])';
    const focusables = Array.from(document.querySelectorAll<HTMLElement>(selector)).filter(visible);
    const unreached = focusables.filter((el) => el.dataset['a11yVisited'] !== '1').map((el) => el.getAttribute('data-testid') ?? el.tagName.toLowerCase());
    const visitedEls = Array.from(document.querySelectorAll<HTMLElement>('[data-a11y-visited="1"]')).sort(
      (a, b) => Number(a.dataset['a11yIdx']) - Number(b.dataset['a11yIdx']),
    );
    let outOfOrder = '';
    let wraps = 0;
    for (let i = 1; i < visitedEls.length; i++) {
      // El orden de visita debe ser el del DOM; se admite una sola vuelta (el punto de partida del Tab).
      if (!(visitedEls[i - 1].compareDocumentPosition(visitedEls[i]) & Node.DOCUMENT_POSITION_FOLLOWING)) {
        wraps += 1;
        outOfOrder = visitedEls[i].getAttribute('data-testid') ?? visitedEls[i].tagName;
      }
    }
    if (wraps <= 1) outOfOrder = '';
    document.querySelectorAll('[data-a11y-visited],[data-a11y-idx]').forEach((el) => {
      delete (el as HTMLElement).dataset['a11yVisited'];
      delete (el as HTMLElement).dataset['a11yIdx'];
    });
    document.body.removeAttribute('data-a11y-audit');
    (document.activeElement as HTMLElement | null)?.blur();
    window.scrollTo(0, 0);
    return { unreached, outOfOrder };
  });
  for (const name of report.unreached) problems.push(`Tab no llega a ${name}`);
  if (report.outOfOrder) problems.push(`el orden de Tab no sigue el del DOM en ${report.outOfOrder}`);
  return { problems, order };
}

export interface AuditResult {
  problems: string[];
  tabOrder: string[];
}

/**
 * Pasada completa de una pantalla ya cargada: sin desplazamiento horizontal, estructura, nombres, anuncios,
 * estado con texto, contraste y teclado. Con `tapTargets` (anchos bajo 768 px) exige controles de al menos 44 px.
 */
export async function auditScreen(page: Page, options: { tapTargets: boolean }): Promise<AuditResult> {
  await expectNoHorizontalScroll(page);
  if (options.tapTargets) await expectTapTargets(page);
  const keyboard = await auditKeyboard(page);
  const problems = [
    ...(await auditStructure(page)),
    ...(await auditNames(page)),
    ...(await auditLiveRegions(page)),
    ...(await auditStatusText(page)),
    ...(await auditContrast(page)),
    ...keyboard.problems,
  ];
  return { problems, tabOrder: keyboard.order };
}

export function expectNoProblems(screen: string, width: string, result: AuditResult): void {
  expect(result.problems, `${screen} a ${width} px; orden de Tab: ${result.tabOrder.join(' > ')}`).toEqual([]);
}
