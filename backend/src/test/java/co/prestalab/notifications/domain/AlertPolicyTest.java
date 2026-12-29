package co.prestalab.notifications.domain;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;

class AlertPolicyTest {

    @Test
    void notPickedUpAlertsTheHolderAndTheStaff() {
        assertThat(AlertPolicy.forClosureReason("NO_RECOGIDO")).contains(
                new AlertPolicy.Alert(NotificationType.NO_RECOGIDO, AlertPolicy.Audience.HOLDER_AND_STAFF));
    }

    @Test
    void unresolvedAlertsOnlyTheHolder() {
        assertThat(AlertPolicy.forClosureReason("SIN_RESOLVER_A_TIEMPO")).contains(
                new AlertPolicy.Alert(NotificationType.SIN_RESOLVER_A_TIEMPO, AlertPolicy.Audience.HOLDER));
    }

    @Test
    void anyOtherReasonOrNoReasonAlertsNobody() {
        assertThat(AlertPolicy.forClosureReason("RECHAZO_MANUAL")).isEmpty();
        assertThat(AlertPolicy.forClosureReason("EQUIPO_DADO_DE_BAJA")).isEmpty();
        assertThat(AlertPolicy.forClosureReason("CANCELACION_USUARIO")).isEmpty();
        assertThat(AlertPolicy.forClosureReason(null)).isEmpty();
    }
}
