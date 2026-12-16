package com.needle.backend.domain.department;

import jakarta.persistence.*;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;

@Entity
@Table(name = "departments",schema = "backend") //스키마는 뭐지?
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED) //이거는 왜 하는거지?
public class Department {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY) //아이덴티티 전략을 가져가는 이유는?
    private Long id;

    @Column(nullable = false,unique = true,length = 100)
    private String name;

    public Department(String name) {
        this.name = name; //이름만 생성자를 두는 이유는?
    }
}
