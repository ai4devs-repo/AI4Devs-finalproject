import { test as base, expect } from '@playwright/test';
import * as fs from 'node:fs';
import * as path from 'node:path';

type Step = { name: string; file: string };
type Entry = { title: string; status: string; steps: Step[] };

export type EvidenceFn = (step: string) => Promise<void>;

const ROOT = path.resolve(__dirname, '..', '..', 'docs', 'testing', 'playwright');
const STATE_DIR = path.resolve(__dirname, '..', 'test-results', '.evidence');

const slug = (s: string): string =>
  s
    .normalize('NFD')
    .replace(/[̀-ͯ]/g, '')
    .toLowerCase()
    .replace(/[^a-z0-9]+/g, '-')
    .replace(/^-|-$/g, '')
    .slice(0, 60);

function renderResultado(funcionalidad: string, dir: string): void {
  const stateFile = path.join(STATE_DIR, `${funcionalidad}.json`);
  const entries: Entry[] = JSON.parse(fs.readFileSync(stateFile, 'utf8'));
  const lines = [
    `# Resultado E2E: ${funcionalidad}`,
    '',
    '| Prueba | Resultado | Evidencias |',
    '|---|---|---|',
    ...entries.map(
      (e) =>
        `| ${e.title} | ${e.status} | ${e.steps.map((s) => `[${s.name}](${s.file})`).join('<br>')} |`,
    ),
    '',
  ];
  fs.writeFileSync(path.join(dir, 'RESULTADO.md'), lines.join('\n'));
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
      status: testInfo.status === 'passed' ? 'OK' : 'FALLO',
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
