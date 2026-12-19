package com.incidentplatform.security;

import com.incidentplatform.Repository.AuthenticationAccountRepository;
import jakarta.servlet.DispatcherType;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.security.authentication.dao.DaoAuthenticationProvider;
import org.springframework.security.config.Customizer;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.core.userdetails.UsernameNotFoundException;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.csrf.CsrfException;
import org.springframework.security.web.csrf.CsrfFilter;
import org.springframework.security.web.servlet.util.matcher.PathPatternRequestMatcher;
import org.springframework.security.web.util.matcher.OrRequestMatcher;
import tools.jackson.databind.json.JsonMapper;

import java.util.List;
import java.util.Locale;

@Configuration(proxyBeanMethods = false)
class SecurityConfiguration {
    @Bean
    DaoAuthenticationProvider accountAuthenticationProvider(AuthenticationAccountRepository accounts, PasswordEncoder passwords) {
        var provider = new DaoAuthenticationProvider(email -> {
            String normalized = email.trim().toLowerCase(Locale.ROOT);
            var account = accounts.findByEmailIdentity(normalized)
                    .orElseThrow(() -> new UsernameNotFoundException("Invalid credentials."));
            return new AccountPrincipal(account.getEngineerId(), account.credentialRevision(), normalized, account.passwordHash());
        });
        provider.setPasswordEncoder(passwords);
        return provider;
    }

    @Bean
    SecurityFilterChain securityFilterChain(HttpSecurity http, DaoAuthenticationProvider provider,
                                            AuthenticationAccountRepository accounts, JsonMapper json,
                                            @Value("${incident.security.allowed-hosts:localhost,127.0.0.1}") List<String> hosts)
            throws Exception {
        var problems = new SecurityProblems(json);
        var paths = PathPatternRequestMatcher.withDefaults();
        var logoutPath = paths.matcher(HttpMethod.POST, "/api/auth/logout");
        var dashboard = new OrRequestMatcher(paths.matcher(HttpMethod.GET, "/"),
                paths.matcher(HttpMethod.GET, "/index.html"), paths.matcher(HttpMethod.GET, "/void/**"));
        return http
                .headers(headers -> headers.contentSecurityPolicy(policy -> policy.policyDirectives(
                        "default-src 'self'; object-src 'none'; base-uri 'none'; frame-ancestors 'none'; form-action 'self'")))
                .authenticationProvider(provider)
                .httpBasic(basic -> basic.disable())
                .rememberMe(remember -> remember.disable())
                .requestCache(cache -> cache.disable())
                .csrf(Customizer.withDefaults())
                .sessionManagement(session -> session.sessionFixation(fixation -> fixation.changeSessionId()))
                .exceptionHandling(exceptions -> exceptions
                        .authenticationEntryPoint((request, response, ex) -> problems.write(request, response,
                                HttpStatus.UNAUTHORIZED, "unauthenticated", "An authenticated engineer is required."))
                        .accessDeniedHandler((request, response, ex) -> problems.write(request, response,
                                HttpStatus.FORBIDDEN, ex instanceof CsrfException ? "csrf" : "forbidden",
                                ex instanceof CsrfException ? "A valid CSRF token is required." : "Access is denied.")))
                .formLogin(login -> login.loginPage("/api/auth/login").loginProcessingUrl("/api/auth/login")
                        .usernameParameter("email")
                        .successHandler((request, response, authentication) -> response.setStatus(204))
                        .failureHandler((request, response, ex) -> problems.write(request, response,
                                HttpStatus.UNAUTHORIZED, "invalid-credentials", "Invalid email or password.")))
                .logout(logout -> logout
                        .logoutRequestMatcher(request -> {
                            var actor = SecurityContextHolder.getContext().getAuthentication();
                            return logoutPath.matches(request) && actor != null
                                    && actor.getPrincipal() instanceof AccountPrincipal;
                        })
                        .deleteCookies("JSESSIONID")
                        .logoutSuccessHandler((request, response, authentication) -> response.setStatus(204)))
                .addFilterBefore(new ApiOriginFilter(hosts, problems), CsrfFilter.class)
                .addFilterBefore(new CurrentSessionFilter(accounts, problems, dashboard), CsrfFilter.class)
                .authorizeHttpRequests(auth -> auth
                        .dispatcherTypeMatchers(DispatcherType.ERROR).permitAll()
                        .requestMatchers(dashboard).permitAll()
                        .requestMatchers(HttpMethod.GET, "/api/auth/csrf", "/actuator/health").permitAll()
                        .requestMatchers(HttpMethod.GET, "/api/monitoring/status").hasAnyRole("ADMIN", "RESPONDER")
                        .requestMatchers(HttpMethod.POST, "/api/auth/login").permitAll()
                        .requestMatchers("/api/auth/me", "/api/auth/change-password", "/api/auth/logout").authenticated()
                        .requestMatchers(HttpMethod.GET, "/api/services", "/api/services/**", "/api/engineers",
                                "/api/engineers/**", "/api/incidents", "/api/incidents/**").hasAnyRole("ADMIN", "RESPONDER")
                        .requestMatchers("/api/services", "/api/services/**", "/api/engineers", "/api/engineers/**",
                                "/api/incidents/*/assign").hasRole("ADMIN")
                        .requestMatchers("/api/incidents/**").hasAnyRole("ADMIN", "RESPONDER")
                        .anyRequest().denyAll())
                .build();
    }
}
