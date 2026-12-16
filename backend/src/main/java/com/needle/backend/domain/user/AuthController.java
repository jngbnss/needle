package com.needle.backend.domain.user;

import com.needle.backend.domain.department.SignupDepartmentResponse;
import com.needle.backend.domain.user.dto.*;
import com.needle.backend.global.error.ErrorResponse;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.servlet.http.HttpSession;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContext;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.web.context.SecurityContextRepository;
import org.springframework.security.web.csrf.CsrfToken;
import org.springframework.web.bind.annotation.*;

// 추가: 로그인 성공 시 기존 CSRF 토큰 삭제에 사용
import org.springframework.security.web.csrf.CsrfTokenRepository;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

@RestController
@RequestMapping("/api/auth")
@RequiredArgsConstructor
public class AuthController {

    private final AuthService authService;
    private final SecurityContextRepository securityContextRepository;

    // 추가: SecurityConfig에서 등록한 CSRF 토큰 저장 도구
    private final CsrfTokenRepository csrfTokenRepository;

    @PostMapping("/signup")
    @ResponseStatus(HttpStatus.CREATED)
    public SignupResponse signup(
            @Valid @RequestBody SignupRequest request
    ) {
        return authService.signup(request);
    }

    @GetMapping("/signup-departments")
    public List<SignupDepartmentResponse> findSignupDepartments() {
        return authService.findSignupDepartments();
    }

    // 수정: 로그인 성공 시 기존 CSRF 토큰 삭제
    @PostMapping("/login")
    public ResponseEntity<?> login(
            @Valid @RequestBody LoginRequest request,
            HttpServletRequest httpRequest,
            HttpServletResponse httpResponse
    ) {
        Optional<User> result = authService.authenticate(request);

        if (result.isEmpty()) {
            String requestId = UUID.randomUUID().toString();

            ErrorResponse error = new ErrorResponse(
                    requestId,
                    new ErrorResponse.ErrorDetail(
                            "INVALID_CREDENTIALS",
                            "이메일 또는 비밀번호가 올바르지 않습니다."
                    )
            );

            return ResponseEntity.status(HttpStatus.UNAUTHORIZED)
                    .header("X-Request-ID", requestId)
                    .body(error);
        }

        User user = result.get();

        HttpSession session = httpRequest.getSession(false);

        if (session == null) {
            session = httpRequest.getSession(true);
        } else {
            httpRequest.changeSessionId();
        }

        SessionUser sessionUser = new SessionUser(user.getId());

        session.setAttribute("LOGIN_USER", sessionUser);

        SimpleGrantedAuthority authority = new SimpleGrantedAuthority(
                "ROLE_" + user.getRole().name()
        );

        UsernamePasswordAuthenticationToken authentication =
                UsernamePasswordAuthenticationToken.authenticated(
                        sessionUser,
                        null,
                        List.of(authority)
                );

        SecurityContext context =
                SecurityContextHolder.createEmptyContext();

        context.setAuthentication(authentication);
        SecurityContextHolder.setContext(context);

        securityContextRepository.saveContext(
                context,
                httpRequest,
                httpResponse
        );

        csrfTokenRepository.saveToken(
                null,
                httpRequest,
                httpResponse
        );

        LoginResponse response = new LoginResponse(
                user.getId(),
                user.getName(),
                user.getEmail(),
                user.getRole()
        );

        return ResponseEntity.ok(response);
    }

    // 추가: 세션의 회원 번호로 최신 회원 정보를 조회한다.
    @GetMapping("/me")
    public ResponseEntity<?> me(
            Authentication authentication,
            HttpServletRequest httpRequest,
            HttpServletResponse httpResponse
    ) {
        if (authentication == null
                || !(authentication.getPrincipal() instanceof SessionUser sessionUser)) {
            return unauthenticatedResponse(httpRequest);
        }

        Optional<User> result = authService.findActiveUserById(sessionUser.id());

        if (result.isEmpty()) {
            return unauthenticatedResponse(httpRequest);
        }

        User user = result.get();

        SimpleGrantedAuthority authority = new SimpleGrantedAuthority(
                "ROLE_" + user.getRole().name()
        );
        UsernamePasswordAuthenticationToken updatedAuthentication =
                UsernamePasswordAuthenticationToken.authenticated(
                        sessionUser, null, List.of(authority)
                );
        SecurityContext context = SecurityContextHolder.createEmptyContext();
        context.setAuthentication(updatedAuthentication);
        SecurityContextHolder.setContext(context);
        securityContextRepository.saveContext(context, httpRequest, httpResponse);

        return ResponseEntity.ok(new LoginResponse(
                user.getId(), user.getName(), user.getEmail(), user.getRole()
        ));
    }

    // 추가: 유효하지 않은 로그인 기록을 지우고 401을 반환한다.
    private ResponseEntity<ErrorResponse> unauthenticatedResponse(
            HttpServletRequest httpRequest
    ) {
        HttpSession session = httpRequest.getSession(false);
        if (session != null) {
            session.invalidate();
        }
        SecurityContextHolder.clearContext();

        String requestId = UUID.randomUUID().toString();
        ErrorResponse error = new ErrorResponse(
                requestId,
                new ErrorResponse.ErrorDetail(
                        "UNAUTHENTICATED", "로그인이 필요합니다. 다시 로그인해주세요."
                )
        );
        return ResponseEntity.status(HttpStatus.UNAUTHORIZED)
                .header("X-Request-ID", requestId)
                .body(error);
    }

    @GetMapping("/csrf")
    public CsrfToken csrf(CsrfToken csrfToken) {
        return csrfToken;
    }
}
