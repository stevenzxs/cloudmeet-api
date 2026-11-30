package com.jitsimeet.api.config;

import org.junit.jupiter.api.Test;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.*;

class StorageBackendContractTest {
    private static final Path ROOT = Path.of("").toAbsolutePath();

    @Test
    void activeBuildAndApplicationSourcesDoNotContainSQLiteBackend() throws Exception {
        String pom = Files.readString(ROOT.resolve("pom.xml")).toLowerCase();
        assertFalse(pom.contains("sql" + "ite-jdbc"));
        assertFalse(pom.contains("sql" + "ite-import"));
        assertFalse(pom.contains("sql" + "ite-tests"));

        try (Stream<Path> files = Stream.concat(
                Files.walk(ROOT.resolve("src/main")),
                Files.walk(ROOT.resolve("src/test")))) {
            var offenders = files.filter(Files::isRegularFile)
                    .filter(StorageBackendContractTest::isTextFile)
                    .filter(path -> !path.endsWith("StorageBackendContractTest.java"))
                    .filter(StorageBackendContractTest::containsSQLiteBackend)
                    .map(ROOT::relativize)
                    .toList();
            assertTrue(offenders.isEmpty(), "SQLite backend references must not return: " + offenders);
        }
    }

    private static boolean isTextFile(Path path) {
        String name = path.getFileName().toString().toLowerCase();
        return name.endsWith(".java") || name.endsWith(".yml") || name.endsWith(".yaml")
                || name.endsWith(".properties") || name.endsWith(".sql") || name.endsWith(".xml")
                || name.endsWith(".ps1") || name.endsWith(".sh");
    }

    private static boolean containsSQLiteBackend(Path path) {
        try {
            String text = Files.readString(path).toLowerCase();
            return text.contains("sql" + "ite") || text.contains("jdbc:sql" + "ite") || text.contains("sql" + "ite_master")
                    || text.contains("begin" + " immediate") || text.contains("pra" + "gma");
        } catch (Exception error) {
            throw new IllegalStateException("Cannot inspect application source " + path, error);
        }
    }
}
