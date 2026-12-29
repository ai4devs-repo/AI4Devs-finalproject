import { Mock, vi } from 'vitest';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { of, throwError } from 'rxjs';

import { ApiError } from '../../core/errors/api-error';
import { UnreadCountService } from '../../core/notifications/unread-count.service';
import { NotificationResponse } from './models/notification.models';
import { NotificationApiService } from './notification-api.service';
import { NotificationsComponent } from './notifications.component';

const alert = (id: number, over: Partial<NotificationResponse> = {}): NotificationResponse => ({
  id,
  type: 'NO_RECOGIDO',
  loanId: 40 + id,
  requester: 'Ana Pérez',
  items: [{ name: 'Trípode', quantity: 2 }],
  startDate: '2026-11-10',
  endDate: '2026-11-12',
  reason: 'No recogido',
  readAt: null,
  createdAt: '2026-11-10T15:00:00-05:00',
  ...over,
});

const pageOf = (content: NotificationResponse[]) => ({
  content,
  page: 0,
  size: 20,
  totalElements: content.length,
  totalPages: content.length ? 1 : 0,
});

describe('NotificationsComponent', () => {
  let fixture: ComponentFixture<NotificationsComponent>;
  let list: Mock;
  let markAsRead: Mock;
  let refresh: Mock;

  const el = <T extends HTMLElement>(id: string): T | null =>
    fixture.nativeElement.querySelector(`[data-testid="${id}"]`);
  const setup = (): void => {
    TestBed.configureTestingModule({
      providers: [
        { provide: NotificationApiService, useValue: { list, markAsRead } },
        { provide: UnreadCountService, useValue: { refresh } },
      ],
    });
    fixture = TestBed.createComponent(NotificationsComponent);
    fixture.detectChanges();
  };

  beforeEach(() => {
    list = vi
      .fn()
      .mockReturnValue(of(pageOf([alert(1), alert(2, { readAt: '2026-11-10T16:00:00-05:00' })])));
    markAsRead = vi.fn().mockReturnValue(of(undefined));
    refresh = vi.fn();
  });

  it('lista las alertas y solo ofrece marcar las no leídas', () => {
    setup();
    expect(list).toHaveBeenCalledWith(false, 0, 20);
    expect(el('notifications-list')).not.toBeNull();
    expect(el('notification-item-1')?.textContent).toContain('Préstamo no recogido');
    expect(el('notification-read-1')).not.toBeNull();
    expect(el('notification-read-2')).toBeNull();
  });

  it('muestra el estado vacío', () => {
    list.mockReturnValue(of(pageOf([])));
    setup();
    expect(el('notifications-empty')).not.toBeNull();
    expect(el('notifications-list')).toBeNull();
  });

  it('muestra el error y reintenta', () => {
    list.mockReturnValueOnce(throwError(() => new ApiError('Falló', 500, 'INTERNAL')));
    setup();
    expect(el('notifications-error')?.textContent).toContain('Falló');
    el<HTMLButtonElement>('notifications-retry')?.click();
    fixture.detectChanges();
    expect(el('notifications-list')).not.toBeNull();
  });

  it('marca como leída, actualiza la fila y el contador', () => {
    setup();
    el<HTMLButtonElement>('notification-read-1')?.click();
    fixture.detectChanges();
    expect(markAsRead).toHaveBeenCalledWith(1);
    expect(refresh).toHaveBeenCalled();
    expect(el('notification-read-1')).toBeNull();
    expect(el('notification-item-1')?.getAttribute('data-read')).toBe('true');
  });

  it('informa el fallo al marcar como leída', () => {
    markAsRead.mockReturnValue(
      throwError(() => new ApiError('No existe', 404, 'NOTIFICATION_NOT_FOUND')),
    );
    setup();
    el<HTMLButtonElement>('notification-read-1')?.click();
    fixture.detectChanges();
    expect(el('notifications-read-error')?.textContent).toContain('No existe');
    expect(el('notification-read-1')).not.toBeNull();
  });

  it('el filtro de no leídas vuelve a consultar desde la página 0', () => {
    setup();
    el<HTMLInputElement>('notifications-unread-only')?.click();
    fixture.detectChanges();
    expect(list).toHaveBeenLastCalledWith(true, 0, 20);
  });

  it('al marcar la última alerta de la última página retrocede a la página anterior', () => {
    const paged = (content: NotificationResponse[], page: number) => ({
      content,
      page,
      size: 20,
      totalElements: 21,
      totalPages: 2,
    });
    list.mockReturnValue(of(paged([alert(1)], 0)));
    setup();
    el<HTMLInputElement>('notifications-unread-only')?.click();
    fixture.detectChanges();
    list.mockReset();
    list.mockReturnValueOnce(of(paged([alert(21)], 1)));
    fixture.componentInstance.goTo(1);
    fixture.detectChanges();
    list.mockReturnValueOnce(of({ ...paged([], 1), totalElements: 20, totalPages: 1 }));
    list.mockReturnValueOnce(of(paged([alert(1), alert(2)], 0)));
    el<HTMLButtonElement>('notification-read-21')?.click();
    fixture.detectChanges();
    expect(list).toHaveBeenLastCalledWith(true, 0, 20);
    expect(el('notifications-empty')).toBeNull();
    expect(el('notifications-list')).not.toBeNull();
    expect(el('notification-item-1')).not.toBeNull();
  });
});
