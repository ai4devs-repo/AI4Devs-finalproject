import { test as base, expect } from '@playwright/test';
import * as fs from 'node:fs';
import * as path from 'node:path';

type Step = { name: string; file: string };
type Entry = { title: string; status: string; steps: Step[] };

export type EvidenceFn = (step: string) => Promise<void>;

const ROOT = path.resolve(__dirname, '..', '..', 'docs', 'testing', 'playwright');
// Fuera de `test-results/` (Playwright lo vacía en cada ejecución): así una ejecución parcial (`--grep @smoke`,
// un solo archivo) actualiza sus filas sin perder las de las demás pruebas de la funcionalidad.
const STATE_DIR = path.resolve(__dirname, '..', 'node_modules', '.cache', 'prestalab-evidence');

const slug = (s: string): string =>
  s
    .normalize('NFD')
    .replace(/[̀-ͯ]/g, '')
    .toLowerCase()
    .replace(/[^a-z0-9]+/g, '-')
    .replace(/^-|-$/g, '')
    .slice(0, 60);

const BEGIN = '<!-- evidencia:inicio (generado por e2e/support/evidence.ts; no editar dentro del bloque) -->';
const END = '<!-- evidencia:fin -->';

/** "CA2b - Correo..." -> "CA2b"; las pruebas que no son un criterio (p. ej. "Sesión - ...") quedan como "Complementaria". */
const criterionOf = (title: string): string => /^(CA\d+[a-z]?)\b/i.exec(title)?.[1].toUpperCase() ?? 'Complementaria';

const cell = (text: string): string => text.replace(/\|/g, '\\|');

/** Matriz criterio -> prueba -> resultado -> evidencia, generada a partir de lo ejecutado. */
function matrix(funcionalidad: string, entries: Entry[]): string {
  const rows = entries.map((e) => {
    const evidencias = e.steps.map((s) => `[${cell(s.name)}](${s.file})`).join('<br>');
    return `| ${criterionOf(e.title)} | ${cell(e.title)} | ${e.status} | ${evidencias} |`;
  });
  const ok = entries.filter((e) => e.status === 'OK').length;
  return [
    BEGIN,
    `## Matriz de resultados: ${funcionalidad}`,
    '',
    `Resumen: ${ok} de ${entries.length} pruebas OK.`,
    '',
    '| Criterio | Prueba | Resultado | Evidencias |',
    '|---|---|---|---|',
    ...rows,
    END,
    '',
  ].join('\n');
}

/**
 * Escribe la matriz entre marcadores. Todo lo que haya fuera del bloque (notas, hallazgos, enlaces a capturas
 * del MCP) se conserva al reejecutar; un RESULTADO.md generado por la versión anterior se reemplaza completo.
 */
function renderResultado(funcionalidad: string, dir: string): void {
  const stateFile = path.join(STATE_DIR, `${funcionalidad}.json`);
  // Se descartan las pruebas cuyas capturas ya no existen (renombradas o eliminadas).
  const entries: Entry[] = (JSON.parse(fs.readFileSync(stateFile, 'utf8')) as Entry[]).filter((e) =>
    e.steps.every((s) => fs.existsSync(path.join(dir, s.file))),
  );
  const file = path.join(dir, 'RESULTADO.md');
  const block = matrix(funcionalidad, entries);
  const header = `# Resultado E2E: ${funcionalidad}\n\n`;
  const previous = fs.existsSync(file) ? fs.readFileSync(file, 'utf8') : '';
  let content: string;
  const from = previous.indexOf(BEGIN);
  const to = previous.indexOf(END);
  if (from >= 0 && to > from) {
    content = previous.slice(0, from) + block + previous.slice(to + END.length).replace(/^\n/, '');
  } else if (previous === '' || previous.startsWith('# Resultado E2E:')) {
    content = header + block;
  } else {
    content = `${previous.trimEnd()}\n\n${block}`;
  }
  fs.writeFileSync(file, content);
}

export const test = base.extend<{ funcionalidad: string; evidence: EvidenceFn }>({
  funcionalidad: ['sin-funcionalidad', { option: true }],
  evidence: async ({ page, funcionalidad }, use, testInfo) => {
    const dir = path.join(ROOT, funcionalidad);
    fs.mkdirSync(dir, { recursive: true });
    fs.mkdirSync(STATE_DIR, { recursive: true });
    const steps: Step[] = [];
    const prefix = slug(testInfo.title);
    const capture = async (name: string): Promise<void> => {
      const file = `${prefix}-${String(steps.length + 1).padStart(2, '0')}-${slug(name)}.png`;
      await page.screenshot({ path: path.join(dir, file), fullPage: true });
      steps.push({ name, file });
    };
    await use(capture);
    await capture('resultado-final');
    const stateFile = path.join(STATE_DIR, `${funcionalidad}.json`);
    const entries: Entry[] = fs.existsSync(stateFile)
      ? JSON.parse(fs.readFileSync(stateFile, 'utf8'))
      : [];
    const entry: Entry = {
      title: testInfo.title,
      status: testInfo.status === 'passed' ? 'OK' : testInfo.status === 'skipped' ? 'OMITIDA' : 'FALLO',
      steps,
    };
    const i = entries.findIndex((e) => e.title === entry.title);
    if (i >= 0) entries[i] = entry;
    else entries.push(entry);
    fs.writeFileSync(stateFile, JSON.stringify(entries, null, 2));
    renderResultado(funcionalidad, dir);
  },
});

export { expect };
