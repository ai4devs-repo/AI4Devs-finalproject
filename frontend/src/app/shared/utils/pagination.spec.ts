import { PageResponse } from '../models/page-response';
import { fallbackPageIndex } from './pagination';

function page(content: number[], totalPages: number): PageResponse<number> {
  return { content, page: 0, size: 20, totalElements: content.length, totalPages };
}

describe('fallbackPageIndex', () => {
  it('retrocede a la última página válida cuando la respuesta llega vacía', () => {
    expect(fallbackPageIndex(page([], 2), 2)).toBe(1);
  });

  it('vuelve a la primera página si ya no queda ningún elemento', () => {
    expect(fallbackPageIndex(page([], 0), 1)).toBe(0);
  });

  it('no cambia nada si hay contenido', () => {
    expect(fallbackPageIndex(page([1], 3), 2)).toBeNull();
  });

  it('no cambia nada en la primera página vacía', () => {
    expect(fallbackPageIndex(page([], 0), 0)).toBeNull();
  });
});
