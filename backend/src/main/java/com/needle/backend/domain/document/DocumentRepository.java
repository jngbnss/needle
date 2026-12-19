package com.needle.backend.domain.document;

import jakarta.persistence.EntityManager;
import jakarta.persistence.PersistenceContext;
import org.springframework.stereotype.Repository;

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
                "select d from Document d order by d.createdAt desc, d.id desc",
                Document.class
        ).getResultList();
    }

    public Optional<Document> findById(Long id) {
        return Optional.ofNullable(em.find(Document.class, id));
    }
}
