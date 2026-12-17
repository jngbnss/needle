package com.needle.backend.domain.department;

import jakarta.persistence.EntityManager;
import jakarta.persistence.PersistenceContext;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.Optional;

@Repository
public class DepartmentRepository {
    @PersistenceContext
    private EntityManager em;

    public Optional<Department> findByName(String name) {
        return em.createQuery("select d from Department d where d.name = :name", Department.class)
                .setParameter("name", name).getResultStream().findFirst();
    }
    //이게 왜 필요한거지?

    public void save(Department department){
        em.persist(department); //persist라는 메서드는 뭐야?
    }

    public List<Department>findAll(){
        return em.createQuery(
                "select d from Department d order by d.name, d.id",
                Department.class
                // 클래스에 있는걸 매개변수로 필요로하는 createQuery인가보네
        ).getResultList();
        // 이건 그냥 자바 문법같은데
    }

    public void delete(Department department){
        em.remove(department);
    }

    public Optional<Department> findById(Long id) {
        return Optional.ofNullable(em.find(Department.class, id));
    }
}
