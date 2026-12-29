package co.prestalab.notifications.mapper;

import co.prestalab.loans.api.LoanNotificationView;
import co.prestalab.notifications.dto.NotificationItemResponse;
import co.prestalab.notifications.dto.NotificationResponse;
import co.prestalab.notifications.entity.Notification;
import co.prestalab.shared.mapper.SharedMapperConfig;
import org.mapstruct.Mapper;
import org.mapstruct.Mapping;

/**
 * Alerta mas los datos de su préstamo ({@code loans.api}) a {@link NotificationResponse}. Sin acceso a repositorios.
 * Si el préstamo no se encuentra, {@code loan} es {@code null} y los datos del préstamo quedan vacíos.
 */
@Mapper(config = SharedMapperConfig.class)
public interface NotificationMapper {

    @Mapping(target = "id", source = "notification.id")
    @Mapping(target = "type", source = "notification.type")
    @Mapping(target = "loanId", source = "notification.loanId")
    @Mapping(target = "requester", source = "loan.requester")
    @Mapping(target = "items", source = "loan.items")
    @Mapping(target = "startDate", source = "loan.startDate")
    @Mapping(target = "endDate", source = "loan.endDate")
    @Mapping(target = "reason", source = "loan.reason")
    @Mapping(target = "readAt", source = "notification.readAt")
    @Mapping(target = "createdAt", source = "notification.createdAt")
    NotificationResponse toResponse(Notification notification, LoanNotificationView loan);

    NotificationItemResponse toItem(LoanNotificationView.Item item);
}
