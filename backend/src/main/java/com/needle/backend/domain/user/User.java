package com.needle.backend.domain.user;

import com.needle.backend.domain.department.Department;
import jakarta.persistence.*;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;

@Entity
@Table(name = "users", schema = "backend")
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class User {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(nullable = false, length = 100)
    private String name;

    @Column(nullable = false, unique = true, length = 254) // 왜 254?
    private String email;

    @Column(name = "password_hash", nullable = false, length = 255)
    private String passwordHash; //패스워드 해쉬는 뭐야?

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "department_id")
    private Department department;
    //왜 manyToOne인지 쉽게 설명좀
    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    private Role role;


    public User(String name, String email, String passwordHash, Department department) {
        this.name = name;
        this.email = email;
        this.passwordHash = passwordHash;
        this.department = department;
        this.role = Role.EMPLOYEE;
        this.status = AccountStatus.PENDING;
    }

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    private AccountStatus status;

    public void changeRole(Role role) { this.role = role; }

    public void approve() {
        this.status = AccountStatus.ACTIVE;
    }

    public void approve(Department department) {
        this.department = department;
        this.status = AccountStatus.ACTIVE;
    }

    public static User initialAdmin(String name, String email, String passwordHash) {
        User user = new User(name, email, passwordHash, null);
        user.role = Role.ADMIN;
        user.approve();
        return user;
    }

}
