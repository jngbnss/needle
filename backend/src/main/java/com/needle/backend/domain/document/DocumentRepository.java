package com.needle.backend.domain.document;

import com.needle.backend.domain.document.dto.DocumentListItem;
import com.needle.backend.global.PageResponse;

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

    public java.util.Map<String,Object> purgeStatus(Long id) {
        List<Object[]> rows=em.createNativeQuery("select status,error_code from backend.document_work where document_id=:id and kind='PURGE' order by id desc limit 1",Object[].class).setParameter("id",id).getResultList();
        if(rows.isEmpty()) throw new DocumentException(org.springframework.http.HttpStatus.NOT_FOUND,"JOB_NOT_FOUND","삭제 작업을 찾을 수 없습니다.");
        java.util.Map<String,Object> result=new java.util.LinkedHashMap<>();
        result.put("status",rows.getFirst()[0]);result.put("errorCode",rows.getFirst()[1]);return result;
    }

    public void snapshot(Document d) {
        em.createNativeQuery("insert into backend.document_versions(document_id,document_version,filename,content,visibility,department_id,original_file) values(:id,:v,:f,:c,:s,:dept,:original) on conflict do nothing")
                .setParameter("id",d.getId()).setParameter("v",d.getDocumentVersion()).setParameter("f",d.getFilename())
                .setParameter("c",d.getContent()).setParameter("s",d.getVisibility().name()).setParameter("dept",d.getDepartmentId())
                .setParameter("original",d.getOriginalFile()==null?d.getContent().getBytes(java.nio.charset.StandardCharsets.UTF_8):d.getOriginalFile()).executeUpdate();
    }
    public void enqueue(Document d,String kind) {
        em.createNativeQuery("insert into backend.document_work(document_id,document_version,kind) values(:id,:v,:kind) "
                + "on conflict(document_id,document_version,kind) do update set status='PENDING',attempts=0,available_at=now(),error_code=null "
                + "where document_work.status in ('FAILED','DONE')")
                .setParameter("id",d.getId()).setParameter("v",d.getDocumentVersion()).setParameter("kind",kind).executeUpdate();
    }
    public List<Object[]> versions(Long id,int page,int size) {
        PageResponse.offset(page,size,"");
        return em.createNativeQuery("select document_version,filename,visibility,department_id from backend.document_versions where document_id=:id order by document_version desc",Object[].class)
                .setParameter("id",id).setFirstResult(page*size).setMaxResults(size).getResultList();
    }
    public Object[] version(Long id,int version) {
        List<Object[]> rows=em.createNativeQuery("select document_version,filename,visibility,department_id,content,original_file from backend.document_versions where document_id=:id and document_version=:v",Object[].class)
                .setParameter("id",id).setParameter("v",version).getResultList();
        return rows.isEmpty()?null:rows.getFirst();
    }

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

    public PageResponse<DocumentListItem> page(
            boolean admin, boolean manager, Long departmentId, int page, int size, String q) {
        int offset = PageResponse.offset(page,size,q);
        String where = " from Document d where d.deletedAt is null and (:admin=true or d.visibility=:company or d.departmentId=:dept)"
                + " and lower(d.filename) like :q escape '!'";
        String pattern = PageResponse.pattern(q);
        List<Object[]> rows = em.createQuery("select d.id,d.filename,substring(d.content,1,101),d.documentVersion,d.indexStatus,d.indexErrorCode,d.visibility,d.departmentId" + where
                + " order by d.createdAt desc,d.id desc",Object[].class)
                .setParameter("admin",admin).setParameter("company",DocumentVisibility.COMPANY)
                .setParameter("dept",departmentId==null?-1L:departmentId).setParameter("q",pattern)
                .setFirstResult(offset).setMaxResults(size).getResultList();
        long count = em.createQuery("select count(d)"+where,Long.class).setParameter("admin",admin)
                .setParameter("company",DocumentVisibility.COMPANY).setParameter("dept",departmentId==null?-1L:departmentId)
                .setParameter("q",pattern).getSingleResult();
        List<DocumentListItem> items = new java.util.ArrayList<>();
        for(Object[] row:rows) {
            boolean manage = admin || manager && row[6]==DocumentVisibility.DEPARTMENT && java.util.Objects.equals(row[7],departmentId);
            String preview=(String)row[2];
            if(preview.codePointCount(0,preview.length())>100) preview=preview.substring(0,preview.offsetByCodePoints(0,100));
            items.add(new DocumentListItem((Long)row[0],(String)row[1],preview,(Integer)row[3],
                    (IndexStatus)row[4],(String)row[5],(DocumentVisibility)row[6],(Long)row[7],manage));
        }
        return new PageResponse<>(items,page,size,count);
    }

    public List<DocumentSearchReference> searchPage(boolean admin,Long departmentId,long after) {
        return em.createQuery("select new com.needle.backend.domain.document.dto.DocumentSearchReference(d.id,d.documentVersion) from Document d "
                + "where d.id>:after and d.deletedAt is null and d.indexStatus=:status and (:admin=true or d.visibility=:company or d.departmentId=:dept) order by d.id",DocumentSearchReference.class)
                .setParameter("after",after).setParameter("status",IndexStatus.COMPLETED).setParameter("admin",admin)
                .setParameter("company",DocumentVisibility.COMPANY).setParameter("dept",departmentId==null?-1L:departmentId)
                .setMaxResults(256).getResultList();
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
