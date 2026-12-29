import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { TestBed } from '@angular/core/testing';

import { EquipmentApiService } from './equipment-api.service';
import { EquipmentRequest } from './models/equipment.models';

describe('EquipmentApiService', () => {
  let service: EquipmentApiService;
  let httpMock: HttpTestingController;
  const body: EquipmentRequest = {
    inventoryCode: 'LAB-001',
    name: 'Portátil',
    description: null,
    categoryId: 1,
    totalUnits: 5,
    status: 'DISPONIBLE',
  };

  beforeEach(() => {
    TestBed.configureTestingModule({
      providers: [provideHttpClient(), provideHttpClientTesting()],
    });
    service = TestBed.inject(EquipmentApiService);
    httpMock = TestBed.inject(HttpTestingController);
  });

  afterEach(() => httpMock.verify());

  it('carga las categorías una sola vez', () => {
    service.listCategories().subscribe();
    service.listCategories().subscribe();
    httpMock.expectOne('/api/categories').flush([{ id: 1, name: 'Cómputo' }]);
  });

  it('vuelve a pedir las categorías tras reiniciar la caché', () => {
    service.listCategories().subscribe({ error: () => undefined });
    httpMock.expectOne('/api/categories').flush({}, { status: 500, statusText: 'Error' });
    service.resetCategoriesCache();
    service.listCategories().subscribe();
    httpMock.expectOne('/api/categories').flush([]);
  });

  it('lista el inventario paginado', () => {
    service.listInventory(2, 20).subscribe();
    const req = httpMock.expectOne((r) => r.url === '/api/equipment/inventory');
    expect(req.request.method).toBe('GET');
    expect(req.request.params.get('page')).toBe('2');
    expect(req.request.params.get('size')).toBe('20');
    req.flush({ content: [], page: 2, size: 20, totalElements: 0, totalPages: 0 });
  });

  it('crea con POST /api/equipment', () => {
    service.create(body).subscribe();
    const req = httpMock.expectOne('/api/equipment');
    expect(req.request.method).toBe('POST');
    expect(req.request.body).toEqual(body);
    req.flush({});
  });

  it('edita con PUT /api/equipment/{id} enviando la versión', () => {
    service.update(7, { ...body, version: 3 }).subscribe();
    const req = httpMock.expectOne('/api/equipment/7');
    expect(req.request.method).toBe('PUT');
    expect(req.request.body.version).toBe(3);
    req.flush({});
  });

  it('busca con disponibilidad enviando rango, categoría y paginación', () => {
    service
      .search({ q: ' cámara ', categoryId: 2, from: '2026-11-11', to: '2026-11-13' }, 1, 12)
      .subscribe();
    const req = httpMock.expectOne((r) => r.url === '/api/equipment');
    expect(req.request.method).toBe('GET');
    expect(req.request.params.get('q')).toBe('cámara');
    expect(req.request.params.get('categoryId')).toBe('2');
    expect(req.request.params.get('from')).toBe('2026-11-11');
    expect(req.request.params.get('to')).toBe('2026-11-13');
    expect(req.request.params.get('page')).toBe('1');
    expect(req.request.params.get('size')).toBe('12');
    req.flush({ content: [], page: 1, size: 12, totalElements: 0, totalPages: 0 });
  });

  it('omite q y categoryId cuando están vacíos', () => {
    service
      .search({ q: '', categoryId: null, from: '2026-11-11', to: '2026-11-11' }, 0, 12)
      .subscribe();
    const req = httpMock.expectOne((r) => r.url === '/api/equipment');
    expect(req.request.params.has('q')).toBe(false);
    expect(req.request.params.has('categoryId')).toBe(false);
    req.flush({ content: [], page: 0, size: 12, totalElements: 0, totalPages: 0 });
  });

  it('retire hace DELETE a /equipment/{id}', () => {
    let result: unknown;
    service.retire(7).subscribe((r) => (result = r));
    const req = httpMock.expectOne('/api/equipment/7');
    expect(req.request.method).toBe('DELETE');
    req.flush({ id: 7, rejectedLoanIds: [3] });
    expect(result).toEqual({ id: 7, rejectedLoanIds: [3] });
  });
});
