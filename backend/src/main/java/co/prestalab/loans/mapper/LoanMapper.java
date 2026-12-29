package co.prestalab.loans.mapper;

import co.prestalab.loans.dto.LoanItemResponse;
import co.prestalab.loans.dto.LoanResponse;
import co.prestalab.loans.dto.LoanReturnLineResponse;
import co.prestalab.loans.dto.LoanStatusHistoryResponse;
import co.prestalab.loans.dto.LoanSummaryItemResponse;
import co.prestalab.loans.dto.LoanSummaryResponse;
import co.prestalab.loans.entity.Loan;
import co.prestalab.loans.entity.LoanItem;
import co.prestalab.loans.entity.LoanItemReturn;
import co.prestalab.loans.entity.LoanStatusHistory;
import co.prestalab.shared.mapper.SharedMapperConfig;
import java.util.List;
import org.mapstruct.Mapper;
import org.mapstruct.Mapping;

/**
 * Entidades de prestamo a {@code *Response}. Los datos que viven en otros modulos (nombre del titular, codigo y nombre
 * del equipo, nombre de quien cambio el estado) los resuelve el servicio por sus {@code api} y llegan como argumentos:
 * el mapper no accede a repositorios. El texto visible del cierre sale de {@code ClosureReason#visibleNote}.
 */
@Mapper(config = SharedMapperConfig.class)
public interface LoanMapper {

    @Mapping(target = "id", source = "loan.id")
    @Mapping(target = "status", source = "loan.status")
    @Mapping(target = "startDate", source = "loan.startDate")
    @Mapping(target = "endDate", source = "loan.endDate")
    @Mapping(target = "effectiveEndDate", source = "loan.effectiveEndDate")
    @Mapping(target = "requester", source = "requester")
    @Mapping(target = "items", source = "items")
    @Mapping(target = "pickupDeadline", source = "loan.pickupDeadline")
    @Mapping(target = "approvedAt", source = "loan.approvedAt")
    @Mapping(target = "deliveredAt", source = "loan.deliveredAt")
    @Mapping(target = "returnedAt", source = "loan.returnedAt")
    @Mapping(target = "closedAt", source = "loan.closedAt")
    @Mapping(target = "closureReason", source = "loan.closureReason")
    @Mapping(target = "closureNote", expression = "java(visibleNote(loan))")
    @Mapping(target = "statusHistory", source = "statusHistory")
    @Mapping(target = "createdAt", source = "loan.createdAt")
    LoanResponse toResponse(Loan loan, String requester, List<LoanItemResponse> items,
            List<LoanStatusHistoryResponse> statusHistory);

    @Mapping(target = "id", source = "loan.id")
    @Mapping(target = "status", source = "loan.status")
    @Mapping(target = "startDate", source = "loan.startDate")
    @Mapping(target = "endDate", source = "loan.endDate")
    @Mapping(target = "requester", source = "requester")
    @Mapping(target = "items", source = "items")
    @Mapping(target = "pickupDeadline", source = "loan.pickupDeadline")
    @Mapping(target = "closureNote", expression = "java(visibleNote(loan))")
    @Mapping(target = "createdAt", source = "loan.createdAt")
    LoanSummaryResponse toSummary(Loan loan, String requester, List<LoanSummaryItemResponse> items);

    @Mapping(target = "equipmentId", source = "item.equipmentId")
    @Mapping(target = "name", source = "name")
    @Mapping(target = "inventoryCode", source = "inventoryCode")
    @Mapping(target = "quantity", source = "item.quantity")
    @Mapping(target = "returns", source = "returns")
    LoanItemResponse toItem(LoanItem item, String name, String inventoryCode, List<LoanReturnLineResponse> returns);

    LoanReturnLineResponse toReturnLine(LoanItemReturn line);

    @Mapping(target = "equipmentId", source = "item.equipmentId")
    @Mapping(target = "name", source = "name")
    @Mapping(target = "quantity", source = "item.quantity")
    LoanSummaryItemResponse toSummaryItem(LoanItem item, String name);

    @Mapping(target = "fromStatus", source = "entry.fromStatus")
    @Mapping(target = "toStatus", source = "entry.toStatus")
    @Mapping(target = "changedAt", source = "entry.changedAt")
    @Mapping(target = "changedBy", source = "changedBy")
    LoanStatusHistoryResponse toHistory(LoanStatusHistory entry, String changedBy);

    /** Texto fijo o nota del cierre; null mientras el prestamo no se rechace ni se cancele. */
    default String visibleNote(Loan loan) {
        return loan.getClosureReason() == null ? null : loan.getClosureReason().visibleNote(loan.getClosureNote());
    }
}
