package ua.obs.userprofile;

import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.classes;
import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.methods;
import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.noClasses;

import com.tngtech.archunit.core.domain.JavaClass;
import com.tngtech.archunit.core.importer.ImportOption;
import com.tngtech.archunit.junit.AnalyzeClasses;
import com.tngtech.archunit.junit.ArchTest;
import com.tngtech.archunit.lang.ArchCondition;
import com.tngtech.archunit.lang.ArchRule;
import com.tngtech.archunit.lang.ConditionEvents;
import com.tngtech.archunit.lang.SimpleConditionEvent;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** Layering of the service and the shape of its controllers, checked on the compiled classes. */
@AnalyzeClasses(packages = "ua.obs.userprofile", importOptions = ImportOption.DoNotIncludeTests.class)
class ArchitectureTest {
    private static final String DOMAIN = "ua.obs.userprofile.domain..";
    private static final String APPLICATION = "ua.obs.userprofile.application..";
    private static final String INFRASTRUCTURE = "ua.obs.userprofile.infrastructure..";
    private static final String INTERFACES = "ua.obs.userprofile.interfaces..";
    private static final String HTTP = "ua.obs.userprofile.interfaces.http..";

    @ArchTest static final ArchRule domainIsPlainJava = classes().that().resideInAPackage(DOMAIN)
            .should().onlyDependOnClassesThat().resideInAnyPackage(DOMAIN, "java..")
            .because("the domain model knows no framework, wire format, JSON or SQL");

    @ArchTest static final ArchRule applicationKnowsNoAdapter = noClasses().that().resideInAPackage(APPLICATION)
            .should().dependOnClassesThat().resideInAnyPackage(INFRASTRUCTURE, INTERFACES, "ua.obs.userprofile.api..",
                    "ua.obs.auth..", "ua.obs.antifraud..", "io.grpc..", "com.google.protobuf..", "tools.jackson..",
                    "org.springframework.jdbc..", "org.springframework.web..", "jakarta.servlet..")
            .because("use cases reach other systems only through ports");

    @ArchTest static final ArchRule infrastructureDoesNotCallAdapters = noClasses().that().resideInAPackage(INFRASTRUCTURE)
            .should().dependOnClassesThat().resideInAPackage(INTERFACES);

    @ArchTest static final ArchRule adaptersUseCasesNotInfrastructure = noClasses().that().resideInAPackage(INTERFACES)
            .should().dependOnClassesThat().resideInAPackage(INFRASTRUCTURE)
            .because("inbound adapters call use cases; storage and clients stay behind ports");

    @ArchTest static final ArchRule auditStaysBelowTheApplication = noClasses().that().resideInAPackage("ua.obs.userprofile.audit..")
            .should().dependOnClassesThat().resideInAnyPackage(APPLICATION, INFRASTRUCTURE, INTERFACES);

    @ArchTest static final ArchRule repositoriesArePortsOfTheDomain = classes().that().haveSimpleNameEndingWith("Repository")
            .and().areInterfaces().should().resideInAPackage(DOMAIN);

    @ArchTest static final ArchRule controllersLiveInTheHttpAdapter = classes().that().areAnnotatedWith(RestController.class)
            .should().resideInAPackage("ua.obs.userprofile.interfaces.http");

    @ArchTest static final ArchRule controllerMethodsAreEndpointsOnly = methods().that().areDeclaredInClassesThat()
            .areAnnotatedWith(RestController.class).should().bePublic().andShould().beMetaAnnotatedWith(RequestMapping.class)
            .because("a controller only exposes API endpoints; parsing and views belong to mappers");

    @ArchTest static final ArchRule controllersDeclareNoTypes = noClasses().should(beDeclaredInsideAController())
            .because("requests, responses and enums of the API live in their own packages");

    @ArchTest static final ArchRule httpAdapterHasNoEnums = noClasses().that().resideInAPackage(HTTP).should().beEnums();

    @ArchTest static final ArchRule controllersSeeNoStorage = noClasses().that().areAnnotatedWith(RestController.class)
            .should().dependOnClassesThat().resideInAPackage(INFRASTRUCTURE)
            .orShould().dependOnClassesThat().haveSimpleNameEndingWith("Repository");

    private static ArchCondition<JavaClass> beDeclaredInsideAController() {
        return new ArchCondition<>("be declared inside a controller") {
            @Override public void check(JavaClass item, ConditionEvents events) {
                boolean inside = item.getEnclosingClass().map(owner -> owner.isAnnotatedWith(RestController.class)).orElse(false);
                events.add(new SimpleConditionEvent(item, inside, item.getName() + (inside ? " is" : " is not") + " declared inside a controller"));
            }
        };
    }
}
