package com.needle.backend.domain.user;

import com.needle.backend.domain.user.dto.SignupRequest;
import jakarta.validation.Validator;
import lombok.RequiredArgsConstructor;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
@RequiredArgsConstructor
public class InitialAdminService {
    private final UserRepository userRepository;
    private final PasswordEncoder passwordEncoder;
    private final Validator validator;

    @Transactional
    public void createIfAbsent(String name, String email, String password) {
        userRepository.lockAdminBootstrap();
        if (userRepository.existsAdmin()) {
            return;
        }
        // 기존 회원가입과 같은 검증을 사용하되 최초 관리자는 부서 없이 생성한다.
        SignupRequest input = new SignupRequest(name, email, password, null);
        if (!validator.validate(input).isEmpty()) {
            throw new IllegalStateException("최초 관리자 설정을 확인해주세요. 이름·이메일·8~64자 비밀번호가 필요합니다.");
        }
        if (userRepository.existsByEmail(input.email())) {
            throw new IllegalStateException("최초 관리자 이메일이 이미 사용 중입니다. 기존 회원을 자동 승격하지 않습니다.");
        }
        userRepository.save(User.initialAdmin(input.name(), input.email(),
                passwordEncoder.encode(input.password())));
    }
}
