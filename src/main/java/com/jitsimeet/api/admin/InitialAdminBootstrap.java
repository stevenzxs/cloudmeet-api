package com.jitsimeet.api.admin;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.ApplicationRunner;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.env.Environment;

/** Startup bootstrap is enabled for PostgreSQL deployments only. */
@Configuration
@ConditionalOnProperty(name="app.admin-bootstrap.enabled", havingValue="true")
public class InitialAdminBootstrap {
 @Bean ApplicationRunner initializeInitialAdmin(AdminUserService service,
    @Value("${app.admin-bootstrap.account:}") String account,
    @Value("${app.admin-bootstrap.password:}") String password,
    @Value("${app.admin-bootstrap.english-name:Administrator}") String englishName,
    @Value("${app.admin-bootstrap.chinese-name:管理员}") String chineseName,
    Environment environment) {
  boolean production=environment.acceptsProfiles(org.springframework.core.env.Profiles.of("prod","production"));
  return args -> service.initializeBootstrap(account,password,englishName,chineseName,production);
 }
}
