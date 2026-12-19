package com.needle.backend.config;

import jakarta.servlet.DispatcherType;
import com.needle.backend.domain.user.AuthService;
import org.springframework.security.web.access.intercept.AuthorizationFilter;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.security.config.Customizer;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configurers.AuthorizeHttpRequestsConfigurer;
import org.springframework.security.config.annotation.web.configurers.ExceptionHandlingConfigurer;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.config.annotation.web.configurers.LogoutConfigurer;
import org.springframework.security.web.authentication.logout.HttpStatusReturningLogoutSuccessHandler;
import org.springframework.security.web.authentication.HttpStatusEntryPoint;
import org.springframework.security.web.context.HttpSessionSecurityContextRepository;
import org.springframework.security.web.context.SecurityContextRepository;

// 추가: CSRF 토큰 저장 설정에 사용
import org.springframework.security.config.annotation.web.configurers.CsrfConfigurer;
import org.springframework.security.web.csrf.CsrfTokenRepository;
import org.springframework.security.web.csrf.HttpSessionCsrfTokenRepository;

@Configuration
public class SecurityConfig {

    // 수정: CSRF 토큰 저장 도구를 받아 검사 설정에 연결
    @Bean
    public SecurityFilterChain securityFilterChain(
            HttpSecurity http,
            CsrfTokenRepository csrfTokenRepository,
            SecurityContextRepository securityContextRepository,
            AuthService authService
    ) throws Exception {

        http.authorizeHttpRequests(
                new Customizer<AuthorizeHttpRequestsConfigurer<HttpSecurity>
                        .AuthorizationManagerRequestMatcherRegistry>() {

                    @Override
                    public void customize(
                            AuthorizeHttpRequestsConfigurer<HttpSecurity>
                                    .AuthorizationManagerRequestMatcherRegistry rules
                    ) {
                        // 내부 오류 응답을 다시 로그인 검사로 막아 403을 401로 바꾸지 않는다.
                        rules.dispatcherTypeMatchers(DispatcherType.ERROR).permitAll();

                        rules.requestMatchers(
                                HttpMethod.POST,
                                "/api/auth/signup",
                                "/api/auth/login"
                        ).permitAll();

                        rules.requestMatchers(
                                HttpMethod.GET,
                                "/api/auth/signup-departments",
                                "/api/auth/csrf",
                                "/api/health",
                                "/api/health/**"
                        ).permitAll();

                        rules.requestMatchers("/api/admin/**").hasRole("ADMIN");
                        rules.requestMatchers(HttpMethod.POST, "/api/documents", "/api/documents/*/index")
                                .hasAnyRole("MANAGER", "ADMIN");
                        rules.requestMatchers(HttpMethod.PUT, "/api/documents/*").hasAnyRole("MANAGER", "ADMIN");
                        rules.requestMatchers(HttpMethod.PATCH, "/api/documents/*/access").hasAnyRole("MANAGER", "ADMIN");
                        rules.requestMatchers(HttpMethod.DELETE, "/api/documents/*").hasAnyRole("MANAGER", "ADMIN");
                        rules.anyRequest().authenticated();
                    }
                }
        );

        http.exceptionHandling(
                new Customizer<ExceptionHandlingConfigurer<HttpSecurity>>() {

                    @Override
                    public void customize(
                            ExceptionHandlingConfigurer<HttpSecurity> settings
                    ) {
                        settings.authenticationEntryPoint(
                                new HttpStatusEntryPoint(
                                        HttpStatus.UNAUTHORIZED
                                )
                        );
                    }
                }
        );

        http.csrf(
                new Customizer<CsrfConfigurer<HttpSecurity>>() {

                    @Override
                    public void customize(
                            CsrfConfigurer<HttpSecurity> settings
                    ) {
                        settings.csrfTokenRepository(csrfTokenRepository);
                    }
                }
        );

        // POST + CSRF 검사를 통과한 요청만 세션과 인증 정보를 지운다.
        http.logout(new Customizer<LogoutConfigurer<HttpSecurity>>() {
            @Override
            public void customize(LogoutConfigurer<HttpSecurity> settings) {
                settings.logoutUrl("/api/auth/logout")
                        .invalidateHttpSession(true)
                        .clearAuthentication(true)
                        .deleteCookies("JSESSIONID")
                        .logoutSuccessHandler(new HttpStatusReturningLogoutSuccessHandler(
                                HttpStatus.NO_CONTENT));
            }
        });

        http.addFilterBefore(new ActiveUserFilter(authService, securityContextRepository),
                AuthorizationFilter.class);
        return http.build();
    }

    @Bean
    public SecurityContextRepository securityContextRepository() {
        return new HttpSessionSecurityContextRepository();
    }

    // 추가: CSRF 토큰을 세션에 보관하는 도구
    @Bean
    public CsrfTokenRepository csrfTokenRepository() {
        return new HttpSessionCsrfTokenRepository();
    }
}
