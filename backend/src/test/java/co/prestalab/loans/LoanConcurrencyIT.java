package co.prestalab.loans;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

import co.prestalab.catalog.api.EquipmentUsageService;
import com.jayway.jsonpath.JsonPath;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MvcResult;

/**
 * PLAB-60 con hilos reales contra MySQL 8: la fila del estudiante serializa sus envios (el limite de 3 nunca se supera)
 * y una solicitud no retiene unidades, asi que dos estudiantes pueden pedir la ultima unidad y quedar ambos en
 * SOLICITADO (la competencia se resuelve al aprobar, RN-04.5); lo que si no ocurre nunca es superar el total retenido.
 */
class LoanConcurrencyIT extends AbstractLoanIT {

    @Autowired
    private EquipmentUsageService usage;

    /** Lanza todas las tareas a la vez (compuerta comun) y devuelve el resultado HTTP de cada una. */
    private <T> List<T> race(List<Callable<T>> tasks) throws Exception {
        ExecutorService pool = Executors.newFixedThreadPool(tasks.size());
        try {
            CountDownLatch ready = new CountDownLatch(tasks.size());
            CountDownLatch go = new CountDownLatch(1);
            List<Future<T>> futures = new ArrayList<>();
            for (Callable<T> task : tasks) {
                futures.add(pool.submit(() -> {
                    ready.countDown();
                    go.await();
                    return task.call();
                }));
            }
            assertThat(ready.await(30, TimeUnit.SECONDS)).isTrue();
            go.countDown();
            List<T> results = new ArrayList<>();
            for (Future<T> future : futures) {
                results.add(future.get(60, TimeUnit.SECONDS));
            }
            return results;
        } finally {
            pool.shutdownNow();
        }
    }

    private Callable<MvcResult> request(Account account, java.time.LocalDate start, java.time.LocalDate end,
            long equipmentId, int quantity) {
        return () -> mvc.perform(as(post("/api/loans").contentType(MediaType.APPLICATION_JSON)
                .content(body(start, end, equipmentId, quantity)), account)).andReturn();
    }

    private static List<Integer> statuses(List<MvcResult> results) {
        return results.stream().map(result -> result.getResponse().getStatus()).sorted().toList();
    }

    private static long count(List<MvcResult> results, int status) {
        return results.stream().filter(result -> result.getResponse().getStatus() == status).count();
    }

    @Test
    void sixSimultaneousRequestsOfAStudentWithTwoLoansInProgressCreateExactlyOne() throws Exception {
        Account ana = student();
        long id = equipment("Camara concurrente " + unique(), 50);
        pending(ana.id(), id);
        pending(ana.id(), id);

        List<MvcResult> results = race(java.util.stream.IntStream.range(0, 6)
                .mapToObj(i -> request(ana, day(2 + i), day(2 + i), id, 1)).toList());

        assertThat(count(results, 201)).as(statuses(results).toString()).isEqualTo(1);
        assertThat(count(results, 409)).isEqualTo(5);
        for (MvcResult rejected : results.stream().filter(r -> r.getResponse().getStatus() == 409).toList()) {
            assertThat((String) JsonPath.read(rejected.getResponse().getContentAsString(), "$.code"))
                    .isEqualTo("LOAN_LIMIT_REACHED");
        }
        assertThat(inProgressCount(ana.id())).isEqualTo(3);
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM loan_status_history h JOIN loans l ON l.id = h.loan_id "
                + "WHERE l.student_id = ? AND h.from_status IS NULL", Long.class, ana.id())).isEqualTo(1);
    }

    @Test
    void eightSimultaneousRequestsOfAStudentWithoutLoansNeverExceedTheLimitOfThree() throws Exception {
        Account ana = student();
        long id = equipment("Tripode concurrente " + unique(), 50);

        List<MvcResult> results = race(java.util.stream.IntStream.range(0, 8)
                .mapToObj(i -> request(ana, day(2 + i % 3), day(3 + i % 3), id, 1)).toList());

        assertThat(count(results, 201)).as(statuses(results).toString()).isEqualTo(3);
        assertThat(count(results, 409)).isEqualTo(5);
        assertThat(inProgressCount(ana.id())).isEqualTo(3);
        assertThat(loanCount(ana.id())).isEqualTo(3);
    }

    @Test
    void severalStudentsAskingForTheLastUnitAreAllRegisteredAsSolicitadoAndNothingIsRetained() throws Exception {
        long id = equipment("Ultima unidad " + unique(), 1);
        List<Account> students = new ArrayList<>();
        for (int i = 0; i < 4; i++) {
            students.add(student());
        }

        List<MvcResult> results = race(students.stream().map(s -> request(s, day(3), day(4), id, 1)).toList());

        assertThat(statuses(results)).containsOnly(201);
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM loan_items li JOIN loans l ON l.id = li.loan_id "
                + "WHERE li.equipment_id = ? AND l.status = 'SOLICITADO'", Long.class, id)).isEqualTo(4);
        // RN-04.5: una solicitud no retiene; la unidad se asigna al aprobar (HU-05a), una sola vez.
        assertThat(usage.retainedUnits(id, day(3), day(4))).isZero();
    }

    @Test
    void onceTheLastUnitIsRetainedByAnApprovalEverySimultaneousRequestIsRejected() throws Exception {
        long id = equipment("Unidad retenida " + unique(), 1);
        approved(student().id(), id, 1, day(3), day(4));
        List<Account> students = new ArrayList<>();
        for (int i = 0; i < 4; i++) {
            students.add(student());
        }

        List<MvcResult> results = race(students.stream().map(s -> request(s, day(3), day(4), id, 1)).toList());

        assertThat(statuses(results)).containsOnly(409);
        for (MvcResult rejected : results) {
            assertThat((String) JsonPath.read(rejected.getResponse().getContentAsString(), "$.code"))
                    .isEqualTo("INSUFFICIENT_UNITS");
        }
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM loan_items WHERE equipment_id = ? AND loan_id IN "
                + "(SELECT id FROM loans WHERE status = 'SOLICITADO')", Long.class, id)).isZero();
    }

    @Test
    void requestsThatLockTheSameEquipmentInOppositeOrderNeverDeadlock() throws Exception {
        long a = equipment("Equipo A " + unique(), 50);
        long b = equipment("Equipo B " + unique(), 50);
        List<Account> students = new ArrayList<>();
        for (int i = 0; i < 6; i++) {
            students.add(student());
        }
        List<Callable<MvcResult>> tasks = new ArrayList<>();
        for (int i = 0; i < students.size(); i++) {
            long first = i % 2 == 0 ? a : b;
            long second = i % 2 == 0 ? b : a;
            String body = "{\"startDate\":\"" + day(2) + "\",\"endDate\":\"" + day(3) + "\",\"items\":["
                    + "{\"equipmentId\":" + first + ",\"quantity\":1},{\"equipmentId\":" + second + ",\"quantity\":1}]}";
            Account account = students.get(i);
            tasks.add(() -> mvc.perform(as(post("/api/loans").contentType(MediaType.APPLICATION_JSON).content(body),
                    account)).andReturn());
        }

        List<MvcResult> results = race(tasks);

        assertThat(statuses(results)).containsOnly(201);
    }

    @Test
    void readsKeepWorkingWhileRequestsAreInFlight() throws Exception {
        Account ana = student();
        long id = equipment("Lectura concurrente " + unique(), 50);
        List<Callable<Integer>> tasks = new ArrayList<>();
        for (int i = 0; i < 3; i++) {
            Account other = student();
            tasks.add(() -> mvc.perform(as(post("/api/loans").contentType(MediaType.APPLICATION_JSON)
                    .content(body(day(2), day(3), id, 1)), other)).andReturn().getResponse().getStatus());
            tasks.add(() -> mvc.perform(as(get("/api/loans/mine"), ana)).andReturn().getResponse().getStatus());
        }

        List<Integer> results = race(tasks);

        assertThat(results).containsOnly(201, 200);
    }
}
