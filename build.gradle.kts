plugins {
    java
    jacoco
    id("org.springframework.boot") version "4.1.1"
    id("io.spring.dependency-management") version "1.1.7"
    id("com.diffplug.spotless") version "8.10.2"
}

group = "com"
repositories { mavenCentral() }

java {
    toolchain { languageVersion = JavaLanguageVersion.of(25) }
}

dependencies {
    implementation("org.springframework.boot:spring-boot-starter-webmvc")
    implementation("org.springframework.boot:spring-boot-starter-actuator")
    implementation("org.springframework.boot:spring-boot-starter-security")
    implementation("org.springframework.boot:spring-boot-starter-validation")
    implementation("org.springframework.boot:spring-boot-starter-data-jpa")
    implementation("org.springframework.boot:spring-boot-starter-data-redis")
    implementation("org.springframework.boot:spring-boot-starter-kafka")
    implementation("org.springframework.boot:spring-boot-starter-aspectj")
    implementation("com.github.ben-manes.caffeine:caffeine:3.1.8")
    implementation("io.github.resilience4j:resilience4j-circuitbreaker:2.4.0")
    implementation("io.github.resilience4j:resilience4j-micrometer:2.4.0")
    implementation("org.springframework.boot:spring-boot-starter-flyway")
    implementation("org.springframework.security:spring-security-oauth2-jose")
    implementation("org.springframework.security:spring-security-oauth2-resource-server")
    implementation("org.springdoc:springdoc-openapi-starter-webmvc-ui:3.1.1")
    implementation("io.sentry:sentry-spring-boot-4-starter:8.52.0")
    implementation("net.javacrumbs.shedlock:shedlock-spring:7.11.0")
    implementation("net.javacrumbs.shedlock:shedlock-provider-jdbc-template:7.11.0")
    implementation("com.querydsl:querydsl-jpa:5.1.0:jakarta")
    implementation(platform("software.amazon.awssdk:bom:2.57.3"))
    implementation("software.amazon.awssdk:s3")
    runtimeOnly("io.micrometer:micrometer-registry-prometheus")
    runtimeOnly("org.flywaydb:flyway-mysql")
    runtimeOnly("com.mysql:mysql-connector-j")
    compileOnly("org.projectlombok:lombok")
    annotationProcessor("org.projectlombok:lombok")
    annotationProcessor("com.querydsl:querydsl-apt:5.1.0:jakarta")
    annotationProcessor("jakarta.annotation:jakarta.annotation-api")
    annotationProcessor("jakarta.persistence:jakarta.persistence-api")

    testImplementation("org.springframework.boot:spring-boot-starter-webmvc-test")
    testImplementation("org.springframework.boot:spring-boot-starter-data-jpa-test")
    testImplementation("org.springframework.boot:spring-boot-testcontainers")
    testImplementation("org.testcontainers:testcontainers-junit-jupiter")
    testImplementation("org.testcontainers:testcontainers-mysql")
    testImplementation("org.testcontainers:testcontainers-kafka")
    testRuntimeOnly("com.h2database:h2")
    testImplementation("com.tngtech.archunit:archunit:1.5.0")
    testRuntimeOnly("org.junit.platform:junit-platform-launcher")
}

tasks.withType<JavaCompile>().configureEach {
    options.encoding = "UTF-8"
    options.compilerArgs.add("-parameters")
}

tasks.bootRun {
    jvmArgs("-Duser.timezone=Asia/Seoul")
}

tasks.test {
    useJUnitPlatform {
        excludeTags("integration")
    }
    finalizedBy(tasks.jacocoTestReport)
}

val integrationTest = tasks.register<Test>("integrationTest") {
    description = "Runs integration tests against the in-memory H2 database."
    maxHeapSize = "1536m"
    systemProperty("user.timezone", "UTC")
    group = "verification"
    useJUnitPlatform {
        includeTags("integration")
        excludeTags("mysql-migration")
    }
    testClassesDirs = sourceSets.test.get().output.classesDirs
    classpath = sourceSets.test.get().runtimeClasspath
    shouldRunAfter(tasks.test)
}

val mysqlMigrationTest = tasks.register<Test>("mysqlMigrationTest") {
    description = "Runs MySQL migration and constraint tests using Testcontainers."
    group = "verification"
    maxHeapSize = "1536m"
    useJUnitPlatform {
        includeTags("mysql-migration")
    }
    testClassesDirs = sourceSets.test.get().output.classesDirs
    classpath = sourceSets.test.get().runtimeClasspath
    shouldRunAfter(integrationTest)
}

jacoco { toolVersion = "0.8.15" }

val logicClasses = files(layout.buildDirectory.dir("classes/java/main"))
    .asFileTree
    .matching {
        include("com/book/core/**/application/usecase/**/*.class")
        include("com/book/core/**/domain/**/*.class")
        exclude("com/book/core/**/domain/Q*.class")
    }

tasks.jacocoTestReport {
    dependsOn(tasks.test)
    classDirectories.setFrom(logicClasses)
    reports {
        xml.required.set(true)
        html.required.set(true)
    }
}

tasks.jacocoTestCoverageVerification {
    dependsOn(tasks.test)
    classDirectories.setFrom(logicClasses)
    violationRules {
        rule {
            limit {
                counter = "LINE"
                value = "COVEREDRATIO"
                minimum = "0.80".toBigDecimal()
            }
        }
    }
}

tasks.check {
    dependsOn(tasks.jacocoTestReport)
    dependsOn(tasks.jacocoTestCoverageVerification)
    dependsOn(integrationTest)
    dependsOn("verifyJavaLineLength")
}
tasks.jar { enabled = false }

val javaSourceFiles = fileTree("src") {
    include("main/java/**/*.java", "test/java/**/*.java")
}

tasks.register("verifyJavaLineLength") {
    group = "verification"
    description = "Checks that Java source lines do not exceed 140 characters."
    inputs.files(javaSourceFiles)

    doLast {
        val violations = javaSourceFiles.files.flatMap { sourceFile ->
            sourceFile.readLines().mapIndexedNotNull { index, line ->
                val length = line.codePointCount(0, line.length)
                if (length > 140) {
                    "${sourceFile.relativeTo(projectDir)}:${index + 1}: $length characters"
                } else {
                    null
                }
            }
        }

        if (violations.isNotEmpty()) {
            throw GradleException(
                "Java source lines must not exceed 140 characters:\n${violations.joinToString("\n")}",
            )
        }
    }
}

spotless {
    ratchetFrom("origin/main")
    java {
        eclipse("4.41").configFile(".config/spotless/google-derived-java-style.xml")
        removeUnusedImports()
        forbidWildcardImports()
        trimTrailingWhitespace()
        endWithNewline()
        toggleOffOn()
    }
}
