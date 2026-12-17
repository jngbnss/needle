package com.needle.backend.config;

import com.needle.backend.domain.user.AuthService;
import com.needle.backend.domain.user.User;
import com.needle.backend.domain.user.dto.SessionUser;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.servlet.http.HttpSession;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContext;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.web.context.SecurityContextRepository;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;
import java.util.List;
import java.util.Optional;

// 권한 검사 직전에 DB의 최신 승인 상태와 역할을 확인한다.
public class ActiveUserFilter extends OncePerRequestFilter {
    private final AuthService authService;
    private final SecurityContextRepository contextRepository;

    public ActiveUserFilter(AuthService authService, SecurityContextRepository contextRepository) {
        this.authService = authService;
        this.contextRepository = contextRepository;
    }

    @Override
    protected boolean shouldNotFilter(HttpServletRequest request) {
        String path = request.getServletPath();
        if (path.isEmpty()) {
            path = request.getRequestURI().substring(request.getContextPath().length());
        }
        return !path.startsWith("/api/") || path.startsWith("/api/auth/")
                || path.equals("/api/health") || path.startsWith("/api/health/");
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response,
            FilterChain chain) throws ServletException, IOException {
        Authentication authentication = SecurityContextHolder.getContext().getAuthentication();
        if (authentication != null && authentication.getPrincipal() instanceof SessionUser sessionUser) {
            Optional<User> result = authService.findActiveUserById(sessionUser.id());
            if (result.isEmpty()) {
                HttpSession session = request.getSession(false);
                if (session != null) {
                    session.invalidate();
                }
                SecurityContextHolder.clearContext();
                response.setStatus(HttpServletResponse.SC_UNAUTHORIZED);
                return;
            }
            User user = result.get();
            SecurityContext context = SecurityContextHolder.createEmptyContext();
            context.setAuthentication(UsernamePasswordAuthenticationToken.authenticated(
                    sessionUser, null,
                    List.of(new SimpleGrantedAuthority("ROLE_" + user.getRole().name()))));
            SecurityContextHolder.setContext(context);
            contextRepository.saveContext(context, request, response);
        }
        chain.doFilter(request, response);
    }
}
