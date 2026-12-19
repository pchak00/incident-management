package com.incidentplatform.support;

import com.incidentplatform.Entity.AuthenticationAccount;
import com.incidentplatform.Entity.Engineer;
import com.incidentplatform.Entity.EngineerRole;
import com.incidentplatform.Repository.AuthenticationAccountRepository;
import com.incidentplatform.Repository.EngineerRepository;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.security.crypto.password.PasswordEncoder;

import java.util.UUID;

@TestConfiguration(proxyBeanMethods = false)
public class TestAccounts {
    @Bean
    public Fixtures accountFixtures(EngineerRepository engineers, AuthenticationAccountRepository accounts,
                                   PasswordEncoder passwords) {
        return new Fixtures(engineers, accounts, passwords);
    }

    public record Fixtures(EngineerRepository engineers, AuthenticationAccountRepository accounts,
                           PasswordEncoder passwords) {
        public Login create(String name, EngineerRole... roles) {
            var engineer = new Engineer(name, "SRE", name + "@auth-fixture.example.org");
            for (var role : roles) {
                engineer.addRole(role);
            }
            engineer = engineers.saveAndFlush(engineer);
            String password = UUID.randomUUID().toString();
            accounts.saveAndFlush(new AuthenticationAccount(engineer, passwords.encode(password)));
            return new Login(engineer.getId(), engineer.getEmail(), password);
        }
    }

    public record Login(long id, String email, String password) {
        @Override
        public String toString() {
            return "Test account";
        }
    }
}
