package com.jitsimeet.api.admin;

import org.junit.jupiter.api.Test;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashSet;
import static org.junit.jupiter.api.Assertions.*;

class AdminMigrationVersionTest {
 @Test void migrationVersionsAreUniqueAndTaskFourOnlyAddsVersionThree() throws Exception {
  var folder=Path.of("src/main/resources/db/migration"); var versions=new HashSet<String>();
  try(var files=Files.list(folder)) {
   for(var file:files.filter(p->p.getFileName().toString().endsWith(".sql")).toList()) {
    var name=file.getFileName().toString(); var version=name.substring(1,name.indexOf("__"));
    assertTrue(versions.add(version),"Duplicate Flyway version "+version);
   }
  }
  assertTrue(Files.exists(folder.resolve("V3__admin_bootstrap_metadata.sql")));
 }
}
