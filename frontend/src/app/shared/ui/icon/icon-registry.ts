// Trazos propios en rejilla de 24x24 (trazo 2, extremos redondeados). Los círculos se
// escriben como arcos `d` para tener un único tipo de nodo SVG.
const CIRCLE = 'M12 3a9 9 0 1 0 0 18a9 9 0 1 0 0-18Z';

export const ICONS = {
  clock: [CIRCLE, 'M12 7.5V12l3 2'],
  check: ['M5 12.5l4.5 4.5L19 7.5'],
  package: ['M12 3l8 4.5v9L12 21l-8-4.5v-9L12 3Z', 'M4 7.5l8 4.5l8-4.5', 'M12 12v9'],
  undo: ['M9 14L4 9l5-5', 'M4 9h10.5a5.5 5.5 0 0 1 0 11H11'],
  'alert-triangle': ['M12 3.5l9.5 16.5h-19L12 3.5Z', 'M12 10v4', 'M12 17.2v.1'],
  'x-circle': [CIRCLE, 'M9 9l6 6', 'M15 9l-6 6'],
  ban: [CIRCLE, 'M5.6 5.6l12.8 12.8'],
  box: ['M4 4h16v4H4V4Z', 'M5 8v12h14V8', 'M10 12h4'],
  'calendar-x': [
    'M4 6h16v14H4V6Z',
    'M4 10h16',
    'M8 3v4',
    'M16 3v4',
    'M10 13.5l4 4',
    'M14 13.5l-4 4',
  ],
  wrench: ['M14.5 6.5a4 4 0 0 0 4.8 5l-8.3 8.3a2 2 0 0 1-3-3l8.3-8.3a4 4 0 0 0-1.8-2Z'],
  menu: ['M4 6h16', 'M4 12h16', 'M4 18h16'],
  close: ['M6 6l12 12', 'M18 6L6 18'],
  'chevron-left': ['M15 5l-7 7l7 7'],
  'chevron-right': ['M9 5l7 7l-7 7'],
  search: ['M10.5 4a6.5 6.5 0 1 0 0 13a6.5 6.5 0 1 0 0-13Z', 'M15.5 15.5L20 20'],
  filter: ['M4 5h16l-6 7.5V19l-4-2v-4.5L4 5Z'],
  info: [CIRCLE, 'M12 11v5', 'M12 7.9v.1'],
  'alert-circle': [CIRCLE, 'M12 7.5v5', 'M12 16v.1'],
  'check-circle': [CIRCLE, 'M8 12.5l3 3l5-6'],
  plus: ['M12 5v14', 'M5 12h14'],
  pencil: ['M4 20l1-4L16 5a2.1 2.1 0 0 1 3 3L8 19l-4 1Z', 'M14 7l3 3'],
  logout: ['M9 4H5v16h4', 'M16 8l4 4l-4 4', 'M20 12H9'],
  calendar: ['M4 6h16v14H4V6Z', 'M4 10h16', 'M8 3v4', 'M16 3v4'],
  bell: ['M6 16V11a6 6 0 0 1 12 0v5l1.5 2h-15L6 16Z', 'M10 21h4'],
  user: ['M12 4a4 4 0 1 0 0 8a4 4 0 1 0 0-8Z', 'M4.5 20a7.5 7.5 0 0 1 15 0'],
} as const satisfies Record<string, readonly string[]>;

export type IconName = keyof typeof ICONS;
