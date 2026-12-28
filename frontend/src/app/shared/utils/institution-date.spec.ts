import {
  addDays,
  diffInDays,
  formatIsoDate,
  isIsoDate,
  todayInInstitution,
} from './institution-date';

describe('institution-date', () => {
  it('usa la fecha de Bogotá y no la UTC', () => {
    // 02:30 UTC del 16 es 21:30 del 15 en Bogotá (UTC-5)
    expect(todayInInstitution(new Date('2026-11-16T02:30:00Z'))).toBe('2026-11-15');
    expect(todayInInstitution(new Date('2026-11-16T05:00:00Z'))).toBe('2026-11-16');
  });

  it('calcula diferencias y sumas de días', () => {
    expect(diffInDays('2026-11-10', '2026-11-16')).toBe(6);
    expect(diffInDays('2026-11-12', '2026-11-10')).toBe(-2);
    expect(diffInDays('', '2026-11-10')).toBeNull();
    expect(addDays('2026-11-28', 3)).toBe('2026-12-01');
    expect(addDays('x', 3)).toBe('x');
  });
});

describe('formatIsoDate e isIsoDate', () => {
  it('formatea dd/MM/yyyy y respeta lo no válido', () => {
    expect(formatIsoDate('2026-11-03')).toBe('03/11/2026');
    expect(formatIsoDate('x')).toBe('x');
  });
  it('reconoce fechas ISO', () => {
    expect(isIsoDate('2026-11-03')).toBe(true);
    expect(isIsoDate('03/11/2026')).toBe(false);
    expect(isIsoDate(null)).toBe(false);
  });
});
