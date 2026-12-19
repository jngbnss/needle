package com.needle.backend.domain.document;

import jakarta.persistence.EntityManager;
import jakarta.persistence.PersistenceContext;
import jakarta.persistence.LockModeType;
import com.needle.backend.domain.document.dto.DocumentSearchReference;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.Optional;

@Repository
public class DocumentRepository {

    @PersistenceContext
    private EntityManager em;

    public void save(Document document) {
        em.persist(document);
    }

    public List<Document> findAll() {
        return em.createQuery(
                "select d from Document d where d.deletedAt is null order by d.createdAt desc, d.id desc",
                Document.class
        ).getResultList();
    }

    public Optional<Document> findById(Long id) {
        return Optional.ofNullable(em.find(Document.class, id));
    }

    public Optional<Document> findByIdForUpdate(Long id) {
        return Optional.ofNullable(em.find(Document.class, id, LockModeType.PESSIMISTIC_WRITE));
    }

    public boolean finishIndexing(Long id, int version, String attempt, IndexStatus status, String code) {
        return em.createQuery("update Document d set d.indexStatus = :status, d.indexErrorCode = :code "
                        + "where d.id = :id and d.documentVersion = :version and d.indexAttempt = :attempt "
                        + "and d.indexStatus = :processing and d.deletedAt is null")
                .setParameter("status", status).setParameter("code", code).setParameter("id", id)
                .setParameter("version", version).setParameter("attempt", attempt)
                .setParameter("processing", IndexStatus.PROCESSING).executeUpdate() == 1;
    }

    @Transactional(readOnly = true)
    public List<DocumentSearchReference> findCompletedForSearch() {
        return em.createQuery("select new com.needle.backend.domain.document.dto.DocumentSearchReference("
                        + "d.id, d.documentVersion) from Document d where d.indexStatus = :status and d.deletedAt is null order by d.id",
                        DocumentSearchReference.class)
                .setParameter("status", IndexStatus.COMPLETED).setMaxResults(257).getResultList();
    }

    public List<Document> findVisible(boolean admin, Long departmentId) {
        return em.createQuery("select d from Document d where d.deletedAt is null and "
                        + "(:admin = true or d.visibility = :company or d.departmentId = :department) "
                        + "order by d.createdAt desc, d.id desc", Document.class)
                .setParameter("admin", admin).setParameter("company", DocumentVisibility.COMPANY)
                .setParameter("department", departmentId == null ? -1L : departmentId).getResultList();
    }

    public List<DocumentSearchReference> findVisibleCompleted(boolean admin, Long departmentId) {
        return em.createQuery("select new com.needle.backend.domain.document.dto.DocumentSearchReference(d.id,d.documentVersion) "
                        + "from Document d where d.deletedAt is null and d.indexStatus = :status and "
                        + "(:admin = true or d.visibility = :company or d.departmentId = :department) order by d.id",
                        DocumentSearchReference.class)
                .setParameter("status", IndexStatus.COMPLETED).setParameter("admin", admin)
                .setParameter("company", DocumentVisibility.COMPANY)
                .setParameter("department", departmentId == null ? -1L : departmentId).setMaxResults(257).getResultList();
    }
}
