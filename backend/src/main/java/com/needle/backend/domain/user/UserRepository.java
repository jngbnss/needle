package com.needle.backend.domain.user;

import com.needle.backend.domain.user.dto.AdminMemberResponse;
import com.needle.backend.global.PageResponse;

import jakarta.persistence.EntityManager;
import jakarta.persistence.PersistenceContext;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.Optional;

@Repository
public class UserRepository {

    @PersistenceContext
    private EntityManager em;

    public List<User> findPending() {
        return em.createQuery("select u from User u where u.status = :status order by u.id", User.class)
                .setParameter("status", AccountStatus.PENDING).getResultList();
    }

    public boolean existsAdmin() {
        return em.createQuery("select count(u) from User u where u.role = :role", Long.class)
                .setParameter("role", Role.ADMIN).getSingleResult() > 0;
    }

    // 같은 DB를 쓰는 서버가 동시에 시작해도 최초 관리자 생성은 한 번씩 처리한다.
    public void lockAdminBootstrap() {
        em.createNativeQuery("select 1 from pg_advisory_xact_lock(74219301)").getSingleResult();
    }

    public Optional<User> findByIdForUpdate(Long id) {
        return Optional.ofNullable(em.find(User.class,id,jakarta.persistence.LockModeType.PESSIMISTIC_WRITE));
    }
    public PageResponse<AdminMemberResponse> members(int page, int size, String q) {
        int offset = PageResponse.offset(page,size,q);
        String pattern = PageResponse.pattern(q);
        String where = " where lower(u.name) like :q escape '!' or lower(u.email) like :q escape '!'";
        List<User> users = em.createQuery("select u from User u left join fetch u.department" + where + " order by u.id", User.class)
                .setParameter("q",pattern).setFirstResult(offset).setMaxResults(size).getResultList();
        long total = em.createQuery("select count(u) from User u"+where,Long.class).setParameter("q",pattern).getSingleResult();
        List<AdminMemberResponse> items = new java.util.ArrayList<>();
        for (User u: users) items.add(AdminMemberResponse.from(u));
        return new PageResponse<>(items,page,size,total);
    }

    public void save(User user) {
        em.persist(user);
    }

    public List<User> findAll() {
        return em.createQuery(
                "select u from User u order by u.id",
                User.class
        ).getResultList();
    }

    public void delete(User user) {
        em.remove(user);
    }


    public boolean existsByEmail(String email) {
        Long count = em.createQuery(
                        "select count(u) from User u where u.email = :email",
                        Long.class
                )
                .setParameter("email", email)
                .getSingleResult();

        return count > 0;
    }

    // 회원 번호로 최신 회원 정보를 조회한다. 삭제된 회원이면 빈 결과를 반환한다.
    public Optional<User> findById(Long id) {
        return Optional.ofNullable(em.find(User.class, id));
    }

    public Optional<User> findByEmail(String email) {
        return em.createQuery(
                        "select u from User u where u.email = :email",
                        User.class
                )
                .setParameter("email", email)
                .getResultStream()
                .findFirst();
    }
}
