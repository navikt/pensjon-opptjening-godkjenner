import com.github.benmanes.gradle.versions.updates.DependencyUpdatesTask
import org.jetbrains.kotlin.gradle.dsl.JvmTarget
import org.jetbrains.kotlin.gradle.tasks.KotlinCompile
import org.springframework.boot.gradle.plugin.SpringBootPlugin

val logbackEncoderVersion = "9.0"
val wiremockVersion = "4.0.0-beta.44"
val testcontainersVersion = "1.21.4"
val flywayCoreVersion = "13.14.0"
val navTokenSupportVersion = "7.1.5"
val hibernateValidatorVersion = "9.2.0.Final"
val springdocVersion = "3.3.0"

plugins {
    val kotlinVersion = "2.5.0"
    id("org.jetbrains.kotlin.jvm") version kotlinVersion
    id("org.jetbrains.kotlin.plugin.spring") version kotlinVersion
    id("org.springframework.boot") version "4.2.0"
    id("io.github.ben-manes.versions") version "0.67.0"
}

group = "no.nav.pensjon.opptjening"

java {
    toolchain {
        languageVersion.set(JavaLanguageVersion.of(25))
    }
}

repositories {
    mavenCentral()
    maven("https://maven.pkg.github.com/navikt/maven-release") {
        credentials {
            username = System.getenv("GITHUB_ACTOR")
            password = System.getenv("GITHUB_TOKEN")
        }
    }
}

dependencies {
    // Native Gradle BOM-import (erstatter io.spring.dependency-management-pluginet). Constraints fra
    // spring-boot-dependencies gjelder transitivt til testImplementation (arver fra implementation).
    implementation(platform(SpringBootPlugin.BOM_COORDINATES))
    // Uten Kotlin BOM velger Spring Boot en eldre kotlin-reflect enn Kotlin-pluginen.
    // Fjern linjen når Boot styrer samme Kotlin-versjon som pluginen og dependencyInsight bekrefter det uten linjen.
    implementation(platform(kotlin("bom")))

    implementation("org.springframework.boot:spring-boot-starter-webmvc")
    implementation("org.springframework.boot:spring-boot-starter-jdbc")
    // Spring Boot 4 moved Flyway auto-configuration out of flyway-core into this module.
    implementation("org.springframework.boot:spring-boot-starter-flyway")
    implementation("org.flywaydb:flyway-core:$flywayCoreVersion")
    implementation("org.flywaydb:flyway-database-postgresql:$flywayCoreVersion")
    implementation("org.springframework.boot:spring-boot-starter-actuator")
    implementation("org.springframework.boot:spring-boot-starter-validation")
    implementation("no.nav.security:token-validation-spring:$navTokenSupportVersion")
    implementation("no.nav.security:token-client-spring:$navTokenSupportVersion")
    implementation("org.hibernate.validator:hibernate-validator:$hibernateValidatorVersion")

    implementation("io.micrometer:micrometer-registry-prometheus")
    implementation("net.logstash.logback:logstash-logback-encoder:$logbackEncoderVersion")

    implementation("org.springdoc:springdoc-openapi-starter-webmvc-ui:$springdocVersion")

    // Jackson 3 (Spring Boot 4 uses tools.jackson.*)
    implementation("tools.jackson.module:jackson-module-kotlin:3.3.1")

    testImplementation(kotlin("test"))
    testImplementation("org.springframework.boot:spring-boot-starter-test")

    testImplementation("no.nav.security:token-validation-spring-test:$navTokenSupportVersion")
    testImplementation("io.kotest:kotest-runner-junit5:6.2.7")
    testImplementation("org.mockito.kotlin:mockito-kotlin:6.4.0")
    testImplementation("org.wiremock:wiremock:$wiremockVersion") // shaded egen Jetty; immun mot Boot 4 BOM
    testImplementation("org.springframework.boot:spring-boot-testcontainers")
    testImplementation("org.testcontainers:postgresql:$testcontainersVersion")
    runtimeOnly("org.postgresql:postgresql:42.7.15")
}

// Lokal kjøring med Testcontainers-Postgres. Starteren ligger i test-scope.
tasks.register<JavaExec>("runLocal") {
    group = "application"
    description = "Starter Godkjenner lokalt med Testcontainers-Postgres"
    classpath = sourceSets["test"].runtimeClasspath
    mainClass.set("no.nav.pensjonopptjening.godkjenning.LocalRunKt")
}

tasks.withType<KotlinCompile> {
    compilerOptions {
        freeCompilerArgs.add("-Xjsr305=strict")
        jvmTarget = JvmTarget.JVM_25
    }
}

tasks.withType<Test> {
    useJUnitPlatform()
    testLogging {
        events(
            org.gradle.api.tasks.testing.logging.TestLogEvent.FAILED,
            org.gradle.api.tasks.testing.logging.TestLogEvent.SKIPPED,
        )
    }

    var oppgaveStartMs = 0L
    var førsteTestStartMs = 0L
    var sisteTestSluttMs = 0L
    val suiteTider = mutableListOf<Pair<String, Long>>()
    val testTider = mutableListOf<Pair<String, Long>>()
    val kontekstLinjer = mutableListOf<String>()

    doFirst {
        oppgaveStartMs = System.currentTimeMillis()
        førsteTestStartMs = 0L
        sisteTestSluttMs = 0L
        suiteTider.clear()
        testTider.clear()
        kontekstLinjer.clear()
    }

    addTestOutputListener { _, event ->
        event.message.lineSequence()
            .map(String::trim)
            .filter { it.startsWith("[TID]") }
            .forEach { kontekstLinjer.add(it) }
    }

    addTestListener(
        object : TestListener {
            override fun beforeSuite(suite: TestDescriptor) = Unit
            override fun beforeTest(testDescriptor: TestDescriptor) = Unit

            override fun afterTest(desc: TestDescriptor, result: TestResult) {
                if (førsteTestStartMs == 0L || result.startTime < førsteTestStartMs) {
                    førsteTestStartMs = result.startTime
                }
                if (result.endTime > sisteTestSluttMs) {
                    sisteTestSluttMs = result.endTime
                }
                val klasse = desc.className?.substringAfterLast('.') ?: "ukjent"
                testTider.add("$klasse.${desc.displayName}" to (result.endTime - result.startTime))
            }

            override fun afterSuite(desc: TestDescriptor, result: TestResult) {
                if (desc.className != null && desc.parent?.className == null) {
                    val klasse = desc.className!!.substringAfterLast('.')
                    suiteTider.add(klasse to (result.endTime - result.startTime))
                }
            }
        },
    )

    doLast {
        val oppgaveSluttMs = System.currentTimeMillis()
        val totalMs = oppgaveSluttMs - oppgaveStartMs
        val jvmOppstartMs = if (førsteTestStartMs > oppgaveStartMs) førsteTestStartMs - oppgaveStartMs else 0L
        val jvmNedstengningMs = if (sisteTestSluttMs in 1..<oppgaveSluttMs) oppgaveSluttMs - sisteTestSluttMs else 0L
        val sumSuiterMs = suiteTider.sumOf { it.second }

        logger.lifecycle("")
        logger.lifecycle("=== Tidsmåling for :test (${testTider.size} tester i ${suiteTider.size} testklasser) ===")
        logger.lifecycle("Total :test-oppgave : $totalMs ms")
        logger.lifecycle("  Før første test   : $jvmOppstartMs ms  (test-JVM + første kontekst/container)")
        logger.lifecycle("  Sum testklasser   : $sumSuiterMs ms")
        logger.lifecycle("  Etter siste test  : $jvmNedstengningMs ms  (nedstengning av kontekst/tråder/container)")
        if (kontekstLinjer.isNotEmpty()) {
            val antallSpringKontekster = kontekstLinjer.count { it.startsWith("[TID] Spring-kontekst") }
            logger.lifecycle("--- Infrastruktur og Spring-kontekster ($antallSpringKontekster Spring-kontekst(er)) ---")
            kontekstLinjer.forEach { logger.lifecycle("  $it") }
        }
        logger.lifecycle("--- Topp 10 tregeste testklasser ---")
        suiteTider.sortedByDescending { it.second }.take(10).forEach { (navn, ms) ->
            logger.lifecycle("  %6d ms  %s".format(ms, navn))
        }
        logger.lifecycle("--- Topp 10 tregeste enkelttester ---")
        testTider.sortedByDescending { it.second }.take(10).forEach { (navn, ms) ->
            logger.lifecycle("  %6d ms  %s".format(ms, navn))
        }
    }
}

tasks.withType<DependencyUpdatesTask>().configureEach {
    rejectVersionIf {
        isNonStableVersion(candidate.version)
    }
}

fun isNonStableVersion(version: String): Boolean {
    return listOf("BETA", "RC", "-M", "-rc-", "Alpha").any { version.uppercase().contains(it) }
}
