package co.prestalab.architecture;

import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.classes;
import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.fields;
import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.methods;
import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.noClasses;
import static com.tngtech.archunit.library.dependencies.SlicesRuleDefinition.slices;

import com.tngtech.archunit.core.domain.JavaClasses;
import com.tngtech.archunit.core.domain.JavaClass;
import com.tngtech.archunit.core.importer.ClassFileImporter;
import com.tngtech.archunit.core.importer.ImportOption;
import com.tngtech.archunit.lang.ArchCondition;
import com.tngtech.archunit.lang.ConditionEvents;
import com.tngtech.archunit.lang.SimpleConditionEvent;
import java.util.List;
import java.util.Set;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

/**
 * Reglas de arquitectura del ADR 0001 (seccion 1.5). Solo analiza codigo de produccion. Los modulos se declaran en
 * una lista y las reglas usan allowEmptyShould(true) para no fallar sobre paquetes todavia vacios.
 */
class ArchitectureTest {

    private static final String BASE = "co.prestalab";
    private static final List<String> MODULES =
            List.of("shared", "auth", "catalog", "loans", "notifications", "reports");
    private static final Set<String> CONTROLLER_PREAUTH_WHITELIST =
            Set.of("AuthController", "InternalJobController", "InternalJobsController");

    private static JavaClasses classes;

    @BeforeAll
    static void importProductionClasses() {
        classes = new ClassFileImporter()
                .withImportOption(ImportOption.Predefined.DO_NOT_INCLUDE_TESTS)
                .importPackages(BASE);
    }

    private static String pkg(String module, String layer) {
        return BASE + "." + module + ".." + layer + "..";
    }

    // Regla 1
    @Test
    void modulesHaveNoCycles() {
        slices().matching(BASE + ".(*)..").should().beFreeOfCycles().allowEmptyShould(true).check(classes);
    }

    // Regla 2 + grafo 1.3 (shared no depende de ningun modulo)
    @Test
    void modulesOnlyDependOnTheApiOfOtherModules() {
        for (String module : MODULES) {
            for (String other : MODULES) {
                if (module.equals(other) || "shared".equals(other)) {
                    continue;
                }
                for (String layer : List.of("repository", "entity", "service", "dto", "domain", "controller",
                        "mapper")) {
                    noClasses().that().resideInAPackage(BASE + "." + module + "..")
                            .should().dependOnClassesThat().resideInAPackage(pkg(other, layer))
                            .because("solo se admite depender de " + other + ".api y de shared (ADR 1.3)")
                            .allowEmptyShould(true).check(classes);
                }
            }
        }
    }

    @Test
    void sharedDoesNotDependOnAnyFunctionalModule() {
        for (String module : MODULES) {
            if ("shared".equals(module)) {
                continue;
            }
            noClasses().that().resideInAPackage(BASE + ".shared..")
                    .should().dependOnClassesThat().resideInAPackage(BASE + "." + module + "..")
                    .allowEmptyShould(true).check(classes);
        }
    }

    @Test
    void loansDoesNotDependOnNotificationsAndCatalogDoesNotDependOnLoans() {
        noClasses().that().resideInAPackage(BASE + ".loans..")
                .should().dependOnClassesThat().resideInAPackage(BASE + ".notifications..")
                .allowEmptyShould(true).check(classes);
        noClasses().that().resideInAPackage(BASE + ".catalog..")
                .should().dependOnClassesThat().resideInAPackage(BASE + ".loans..")
                .allowEmptyShould(true).check(classes);
    }

    // Regla 3
    @Test
    void controllersDoNotUseRepositoriesOrEntities() {
        noClasses().that().resideInAPackage(BASE + "..controller..")
                .should().dependOnClassesThat().resideInAnyPackage(BASE + "..repository..", BASE + "..entity..")
                .allowEmptyShould(true).check(classes);
    }

    @Test
    void controllersOnlyReturnResponseTypes() {
        methods().that().arePublic().and().areDeclaredInClassesThat().resideInAPackage(BASE + "..controller..")
                .and().areDeclaredInClassesThat().haveSimpleNameEndingWith("Controller")
                .should(returnAllowedType())
                .allowEmptyShould(true).check(classes);
    }

    // Regla 4
    @Test
    void repositoriesAreOnlyUsedByServicesOfTheirModule() {
        for (String module : MODULES) {
            noClasses().that().resideOutsideOfPackages(pkg(module, "service"), pkg(module, "repository"))
                    .and().resideOutsideOfPackages(BASE + "..config..")
                    .should().dependOnClassesThat().resideInAPackage(pkg(module, "repository"))
                    .allowEmptyShould(true).check(classes);
        }
    }

    // Regla 5
    @Test
    void domainDoesNotDependOnSpringOrJpa() {
        noClasses().that().resideInAPackage(BASE + "..domain..")
                .should().dependOnClassesThat().resideInAnyPackage("org.springframework..", "jakarta.persistence..")
                .allowEmptyShould(true).check(classes);
    }

    // Regla 6
    @Test
    void publicControllerMethodsAreAuthorizedUnlessWhitelisted() {
        methods().that().arePublic().and().areDeclaredInClassesThat().resideInAPackage(BASE + "..controller..")
                .and().areDeclaredInClassesThat().haveSimpleNameEndingWith("Controller")
                .and().areDeclaredInClassesThat(notWhitelisted())
                .should().beAnnotatedWith("org.springframework.security.access.prepost.PreAuthorize")
                .orShould().beDeclaredInClassesThat().areAnnotatedWith(
                        "org.springframework.security.access.prepost.PreAuthorize")
                .allowEmptyShould(true).check(classes);
    }

    // Regla 7
    @Test
    void noRepositoryDeleteCalls() {
        noClasses().should().callMethodWhere(
                        com.tngtech.archunit.base.DescribedPredicate.describe("delete* de un repositorio",
                                call -> call.getName().startsWith("delete")
                                        && call.getTargetOwner().isAssignableTo(
                                                org.springframework.data.repository.Repository.class)))
                .because("borrado logico siempre (deleted_at)").allowEmptyShould(true).check(classes);
    }

    @Test
    void noDateTimeNowWithoutClock() {
        noClasses().should().callMethod(java.time.LocalDate.class, "now")
                .orShould().callMethod(java.time.LocalDateTime.class, "now")
                .orShould().callMethod(java.time.LocalTime.class, "now")
                .orShould().callMethod(java.time.OffsetDateTime.class, "now")
                .orShould().callMethod(java.time.Instant.class, "now")
                .because("el tiempo se obtiene del Clock inyectable").allowEmptyShould(true).check(classes);
    }

    @Test
    void noFieldInjection() {
        fields().should().notBeAnnotatedWith("org.springframework.beans.factory.annotation.Autowired")
                .andShould().notBeAnnotatedWith("jakarta.annotation.Resource")
                .andShould().notBeAnnotatedWith("jakarta.inject.Inject")
                .because("inyeccion por constructor").allowEmptyShould(true).check(classes);
    }

    @Test
    void noSqlDeleteStatementsInProductionCode() {
        // Prohibido DELETE FROM / TRUNCATE / DROP en consultas (borrado logico).
        com.tngtech.archunit.lang.ArchRule rule = classes().should(notContainPhysicalDeleteSql())
                .allowEmptyShould(true);
        rule.check(classes);
    }

    // Regla 8
    @Test
    void dtosAreRecordsNamedRequestOrResponse() {
        classes().that().resideInAPackage(BASE + "..dto..").and().areTopLevelClasses()
                .and().doNotHaveSimpleName("package-info")
                .and().doNotHaveFullyQualifiedName(BASE + ".shared.dto.PageResponse")
                .should().beRecords()
                .andShould().haveSimpleNameEndingWith("Request").orShould().haveSimpleNameEndingWith("Response")
                .allowEmptyShould(true).check(classes);
    }

    @Test
    void pageResponseIsARecordInSharedDto() {
        classes().that().haveFullyQualifiedName(BASE + ".shared.dto.PageResponse")
                .should().beRecords().allowEmptyShould(true).check(classes);
    }

    // Convenciones de nombres (hook check-conventions.sh)
    @Test
    void layerClassesFollowNamingConventions() {
        classes().that().resideInAPackage(BASE + "..controller..").and().areTopLevelClasses()
                .and().doNotHaveSimpleName("package-info")
                .should().haveSimpleNameEndingWith("Controller").allowEmptyShould(true).check(classes);
        classes().that().resideInAPackage(BASE + "..service..").and().areTopLevelClasses()
                .and().doNotHaveSimpleName("package-info")
                .should().haveSimpleNameEndingWith("Service").orShould().haveSimpleNameEndingWith("ServiceImpl")
                .allowEmptyShould(true).check(classes);
        classes().that().resideInAPackage(BASE + "..repository..").and().areTopLevelClasses()
                .and().doNotHaveSimpleName("package-info")
                .should().haveSimpleNameEndingWith("Repository").allowEmptyShould(true).check(classes);
    }

    @Test
    void controllersMapUnderApiPrefix() {
        classes().that().haveSimpleNameEndingWith("Controller").and().resideInAPackage(BASE + "..controller..")
                .should().beAnnotatedWith(org.springframework.web.bind.annotation.RestController.class)
                .andShould(mapUnderApi())
                .allowEmptyShould(true).check(classes);
    }

    // Regla 9
    @Test
    void controllersAreDocumentedForOpenApi() {
        classes().that().haveSimpleNameEndingWith("Controller").and().resideInAPackage(BASE + "..controller..")
                .should().beAnnotatedWith("io.swagger.v3.oas.annotations.tags.Tag")
                .allowEmptyShould(true).check(classes);
        methods().that().arePublic().and().areDeclaredInClassesThat().resideInAPackage(BASE + "..controller..")
                .and().areDeclaredInClassesThat().haveSimpleNameEndingWith("Controller")
                .and().areAnnotatedWith(org.springframework.web.bind.annotation.RequestMapping.class)
                .or().areMetaAnnotatedWith(org.springframework.web.bind.annotation.RequestMapping.class)
                .should().beAnnotatedWith("io.swagger.v3.oas.annotations.Operation")
                .allowEmptyShould(true).check(classes);
    }

    // Inyeccion por constructor: un solo constructor y sin @Autowired en setters
    @Test
    void noSetterInjection() {
        methods().should().notBeAnnotatedWith("org.springframework.beans.factory.annotation.Autowired")
                .allowEmptyShould(true).check(classes);
    }

    private static com.tngtech.archunit.base.DescribedPredicate<JavaClass> notWhitelisted() {
        return com.tngtech.archunit.base.DescribedPredicate.describe("no incluidos en la lista blanca",
                c -> !CONTROLLER_PREAUTH_WHITELIST.contains(c.getSimpleName()));
    }

    private static ArchCondition<com.tngtech.archunit.core.domain.JavaMethod> returnAllowedType() {
        Set<String> allowedRaw = Set.of("PageResponse", "StreamingResponseBody", "ResponseEntity", "void");
        return new ArchCondition<>("devolver *Response, PageResponse, ResponseEntity<...Response> o "
                + "StreamingResponseBody") {
            @Override
            public void check(com.tngtech.archunit.core.domain.JavaMethod method, ConditionEvents events) {
                String raw = method.getRawReturnType().getSimpleName();
                boolean ok = raw.endsWith("Response") || allowedRaw.contains(raw);
                if (ok && "ResponseEntity".equals(raw)) {
                    String generic = method.getReturnType().getName();
                    ok = generic.matches(".*ResponseEntity<(.*\\.)?[A-Za-z]*(Response|StreamingResponseBody)>.*")
                            || generic.equals("org.springframework.http.ResponseEntity");
                }
                events.add(new SimpleConditionEvent(method, ok,
                        method.getFullName() + " devuelve " + method.getReturnType().getName()));
            }
        };
    }

    private static ArchCondition<JavaClass> mapUnderApi() {
        return new ArchCondition<>("tener @RequestMapping(\"/api/...\")") {
            @Override
            public void check(JavaClass item, ConditionEvents events) {
                boolean ok = item.tryGetAnnotationOfType(org.springframework.web.bind.annotation.RequestMapping.class)
                        .map(a -> a.value().length > 0 && a.value()[0].startsWith("/api/"))
                        .orElse(false);
                events.add(new SimpleConditionEvent(item, ok,
                        item.getName() + " no declara @RequestMapping(\"/api/...\")"));
            }
        };
    }

    private static ArchCondition<JavaClass> notContainPhysicalDeleteSql() {
        java.util.regex.Pattern forbidden = java.util.regex.Pattern.compile(
                "(?i)\\b(delete\\s+from|truncate\\s+table|drop\\s+(table|database|schema))\\b");
        return new ArchCondition<>("no contener DELETE FROM, TRUNCATE ni DROP en anotaciones de consulta") {
            @Override
            public void check(JavaClass item, ConditionEvents events) {
                item.getMethods().forEach(m -> m.getAnnotations().forEach(a -> a.getProperties().values()
                        .forEach(v -> {
                            if (v instanceof String s && forbidden.matcher(s).find()) {
                                events.add(SimpleConditionEvent.violated(m, m.getFullName()
                                        + " contiene SQL de borrado fisico"));
                            }
                        })));
            }
        };
    }
}
