/** Zona horaria única de la institución (ADR 0001, D-14). */
export const INSTITUTION_TIME_ZONE = 'America/Bogota';

const MS_PER_DAY = 86_400_000;
const ISO_DATE = /^(\d{4})-(\d{2})-(\d{2})$/;

/** Fecha de hoy (yyyy-MM-dd) en la zona de la institución, sin depender de la zona del navegador. */
export function todayInInstitution(now: Date = new Date()): string {
  return new Intl.DateTimeFormat('en-CA', {
    timeZone: INSTITUTION_TIME_ZONE,
    year: 'numeric',
    month: '2-digit',
    day: '2-digit',
  }).format(now);
}

function toUtcMs(isoDate: string): number | null {
  const match = ISO_DATE.exec(isoDate);
  if (!match) {
    return null;
  }
  return Date.UTC(Number(match[1]), Number(match[2]) - 1, Number(match[3]));
}

/** Días entre dos fechas ISO (to - from). `null` si alguna no es válida. */
export function diffInDays(from: string, to: string): number | null {
  const start = toUtcMs(from);
  const end = toUtcMs(to);
  if (start === null || end === null) {
    return null;
  }
  return Math.round((end - start) / MS_PER_DAY);
}

/** Suma días a una fecha ISO. */
export function addDays(isoDate: string, days: number): string {
  const base = toUtcMs(isoDate);
  if (base === null) {
    return isoDate;
  }
  return new Date(base + days * MS_PER_DAY).toISOString().slice(0, 10);
}

/** Fecha ISO (yyyy-MM-dd) como dd/MM/yyyy para mostrar; devuelve el texto original si no es válida. */
export function formatIsoDate(isoDate: string): string {
  const match = ISO_DATE.exec(isoDate);
  return match ? `${match[3]}/${match[2]}/${match[1]}` : isoDate;
}

/** Indica si el texto es una fecha ISO con forma yyyy-MM-dd. */
export function isIsoDate(value: string | null | undefined): value is string {
  return value !== null && value !== undefined && toUtcMs(value) !== null;
}
